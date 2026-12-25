package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.Pricing;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.common.web.CurrentUser;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.store.application.StoreService;
import com.supermarket.platform.store.domain.Store;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Numbers invoices and prints them. An invoice is issued once, when the goods leave the store, and never changes. */
@Service
public class InvoiceService {

    /** The store as it was that day. */
    record Seller(String name, String gstin, String fssaiNumber, String phone, String address, String stateCode) {
    }

    record Invoice(String number, Instant issuedAt, String placeOfSupply, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst,
                   BigDecimal igst, BigDecimal cess, BigDecimal total, Seller seller) {
    }

    /** What to call the file, and what is in it. */
    public record Document(String fileName, byte[] pdf) {
    }

    private final JdbcClient jdbc;
    private final StoreService stores;
    private final BusinessDay businessDay;
    private final ObjectMapper json;
    private final InvoicePdf pdf;

    InvoiceService(JdbcClient jdbc, StoreService stores, BusinessDay businessDay, ObjectMapper json, InvoicePdf pdf) {
        this.jdbc = jdbc;
        this.stores = stores;
        this.businessDay = businessDay;
        this.json = json;
        this.pdf = pdf;
    }

    /** Does nothing when the order has its invoice already, as after a second attempt to deliver. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void issue(CustomerOrder order) {
        if (find(order.getId()).isPresent()) {
            return;
        }
        Store.Details store = stores.current().getDetails();
        String supply = GstStates.codeOf(order.getAddress().state()).orElse(store.stateCode());
        BigDecimal tax = Pricing.taxInside(order.getDelivery().fee(), order.getDelivery().gstRate(), BigDecimal.ZERO).tax();
        BigDecimal cess = Pricing.ZERO;
        for (OrderItem item : order.getItems()) {
            tax = tax.add(item.getTaxAmount());
            cess = cess.add(item.getCessAmount());
        }
        // Within a state the tax is shared by the state and the centre. Between states it all goes to the centre.
        boolean sameState = supply.equals(store.stateCode());
        BigDecimal half = tax.divide(BigDecimal.TWO);
        var seller = new Seller(store.name(), store.gstin(), store.fssaiNumber(), store.phone(),
                String.join(", ", Stream.of(store.addressLine1(), store.addressLine2(), store.city() + " " + store.pincode())
                        .filter(Objects::nonNull).toList()), store.stateCode());
        jdbc.sql("""
                insert into invoices (invoice_number, store_id, order_id, buyer_name, place_of_supply, taxable_amount, cgst_amount,
                    sgst_amount, igst_amount, cess_amount, total_amount, seller, created_by)
                values (:number, :store, :order, :buyer, :supply, :taxable, :half, :half, :igst, :cess, :total, cast(:seller as jsonb), :by)""")
                .param("number", nextNumber(order.getStoreId())).param("store", order.getStoreId()).param("order", order.getId())
                .param("buyer", order.getAddress().recipientName()).param("supply", supply)
                .param("taxable", order.getGrandTotal().subtract(tax).subtract(cess)).param("half", sameState ? half : Pricing.ZERO)
                .param("igst", sameState ? Pricing.ZERO : tax).param("cess", cess).param("total", order.getGrandTotal())
                .param("seller", json.writeValueAsString(seller)).param("by", CurrentUser.idIfPresent().orElse(null)).update();
    }

    Optional<Invoice> find(UUID orderId) {
        return jdbc.sql("select * from invoices where order_id = :order").param("order", orderId)
                .query((rs, n) -> new Invoice(rs.getString("invoice_number"), rs.getTimestamp("issued_at").toInstant(),
                        rs.getString("place_of_supply"), rs.getBigDecimal("taxable_amount"), rs.getBigDecimal("cgst_amount"),
                        rs.getBigDecimal("sgst_amount"), rs.getBigDecimal("igst_amount"), rs.getBigDecimal("cess_amount"),
                        rs.getBigDecimal("total_amount"), json.readValue(rs.getString("seller"), Seller.class))).optional();
    }

    Document print(CustomerOrder order) {
        Invoice invoice = find(order.getId()).orElseThrow(() -> ApiException.conflict("NO_INVOICE_YET",
                "The invoice is ready once the order leaves the store."));
        return new Document("invoice-" + invoice.number() + ".pdf", pdf.render(order, invoice));
    }

    /** The row stays locked until the transaction ends, so numbers follow each other without a gap even after a rollback. */
    private String nextNumber(UUID storeId) {
        LocalDate today = businessDay.today();
        int from = today.getMonthValue() < Month.APRIL.getValue() ? today.getYear() - 1 : today.getYear();
        String year = "%d-%02d".formatted(from, (from + 1) % 100);
        int number = jdbc.sql("""
                insert into invoice_sequences as s (store_id, financial_year, last_number) values (:store, :year, 1)
                on conflict (store_id, financial_year) do update set last_number = s.last_number + 1 returning last_number""")
                .param("store", storeId).param("year", year).query(Integer.class).single();
        // At most 16 characters, as GST rules demand.
        return "INV%02d%02d-%06d".formatted(from % 100, (from + 1) % 100, number);
    }
}
