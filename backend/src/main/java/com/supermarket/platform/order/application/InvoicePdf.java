package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.Pricing;
import com.supermarket.platform.cart.application.Pricing.Tax;
import com.supermarket.platform.order.application.InvoiceService.Invoice;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.payment.domain.Payment;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Lays an invoice out on A4. */
@Component
class InvoicePdf {

    private static final Color INK = new Color(0x2a, 0x12, 0x20);
    private static final Color QUIET = new Color(0x6d, 0x5a, 0x66);
    private static final Color LINE = new Color(0xe6, 0xdd, 0xe3);
    private static final Color SHADE = new Color(0xf6, 0xf2, 0xf5);
    /** The service code for delivering goods locally. */
    private static final String DELIVERY_CODE = "9968";

    private final BaseFont regular = font("anek_latin_regular.ttf");
    private final BaseFont bold = font("anek_latin_bold.ttf");
    private final DateTimeFormatter date;

    InvoicePdf(@Value("${app.time-zone}") ZoneId zone) {
        this.date = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH).withZone(zone);
    }

    byte[] render(CustomerOrder order, Invoice invoice) {
        var bytes = new ByteArrayOutputStream();
        var document = new Document(PageSize.A4, 40, 40, 40, 40);
        PdfWriter.getInstance(document, bytes);
        boolean registered = invoice.seller().gstin() != null;
        document.addTitle("Invoice " + invoice.number());
        document.addAuthor(invoice.seller().name());
        document.open();
        document.add(heading(invoice, registered));
        document.add(parties(order, invoice));
        document.add(items(order));
        document.add(totals(order, invoice));
        document.add(taxes(order, invoice));
        var closing = new Paragraph("Prices include GST. This invoice was made by a computer and needs no signature.", text(8.5f, QUIET));
        closing.setSpacingBefore(18);
        document.add(closing);
        document.close();
        return bytes.toByteArray();
    }

    private PdfPTable heading(Invoice invoice, boolean registered) {
        PdfPTable table = table(3, 2);
        var seller = new Paragraph(invoice.seller().name() + "\n", strong(17, INK));
        seller.add(new Phrase(invoice.seller().address(), text(9.5f, QUIET)));
        if (registered) {
            seller.add(new Phrase("\nGSTIN " + invoice.seller().gstin(), text(9.5f, INK)));
        }
        if (invoice.seller().fssaiNumber() != null) {
            seller.add(new Phrase("\nFSSAI " + invoice.seller().fssaiNumber(), text(9.5f, INK)));
        }
        if (invoice.seller().phone() != null) {
            seller.add(new Phrase("\n" + invoice.seller().phone(), text(9.5f, QUIET)));
        }
        table.addCell(plain(seller, Element.ALIGN_LEFT));
        var title = new Paragraph((registered ? "Tax invoice" : "Invoice") + "\n", strong(17, INK));
        title.add(new Phrase(invoice.number() + "\n" + date.format(invoice.issuedAt()), text(9.5f, INK)));
        table.addCell(plain(title, Element.ALIGN_RIGHT));
        return table;
    }

    private PdfPTable parties(CustomerOrder order, Invoice invoice) {
        PdfPTable table = table(3, 2);
        table.setSpacingBefore(20);
        CustomerOrder.Address a = order.getAddress();
        var buyer = new Paragraph("Delivered to\n", text(9, QUIET));
        buyer.add(new Phrase(a.recipientName() + "\n", strong(10.5f, INK)));
        buyer.add(new Phrase(a.line1() + (a.line2() == null ? "" : ", " + a.line2()) + "\n" + a.city() + ", " + a.state() + " " + a.pincode()
                + "\n" + a.recipientPhone(), text(9.5f, INK)));
        table.addCell(plain(buyer, Element.ALIGN_LEFT));
        var facts = new Paragraph("Order\n", text(9, QUIET));
        facts.add(new Phrase(order.getOrderNumber() + "\n", strong(10.5f, INK)));
        facts.add(new Phrase("Placed on " + date.format(order.getCreatedAt()) + "\nPlace of supply: " + a.state() + " (" + invoice.placeOfSupply()
                + ")\n" + (order.getPaymentMethod() == Payment.Method.COD ? "Cash on delivery" : "Paid online"), text(9.5f, INK)));
        table.addCell(plain(facts, Element.ALIGN_RIGHT));
        return table;
    }

    private PdfPTable items(CustomerOrder order) {
        PdfPTable table = table(5.2f, 1.2f, 1.1f, 1.5f, 1.5f, 1.6f, 1.1f, 1.7f);
        table.setSpacingBefore(20);
        table.setHeaderRows(1);
        for (String title : List.of("Item", "HSN", "Qty", "Price", "Discount", "Taxable", "GST", "Amount")) {
            PdfPCell cell = cell(new Phrase(title, strong(9, INK)), title.equals("Item") || title.equals("HSN") ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            cell.setBackgroundColor(SHADE);
            table.addCell(cell);
        }
        for (OrderItem item : order.getItems()) {
            if (item.getSuppliedQuantity().signum() == 0) {
                continue;
            }
            row(table, item.getProductName() + ", " + item.getVariantName(), item.getHsnCode(),
                    item.getSuppliedQuantity().stripTrailingZeros().toPlainString(), item.getUnitPrice(), item.getDiscount(),
                    item.getLineTotal().subtract(item.getTaxAmount()).subtract(item.getCessAmount()), item.getGstRate(), item.getLineTotal());
        }
        BigDecimal fee = order.getDelivery().fee();
        if (fee.signum() > 0) {
            Tax tax = Pricing.taxInside(fee, order.getDelivery().gstRate(), BigDecimal.ZERO);
            row(table, "Delivery", DELIVERY_CODE, "1", fee, Pricing.ZERO, tax.taxable(), order.getDelivery().gstRate(), fee);
        }
        return table;
    }

    private void row(PdfPTable table, String name, String code, String quantity, BigDecimal price, BigDecimal discount, BigDecimal taxable,
                     BigDecimal rate, BigDecimal amount) {
        table.addCell(cell(new Phrase(name, text(9.5f, INK)), Element.ALIGN_LEFT));
        table.addCell(cell(new Phrase(code == null ? "" : code, text(9.5f, INK)), Element.ALIGN_LEFT));
        for (String value : List.of(quantity, price.toPlainString(), discount.signum() == 0 ? "" : discount.toPlainString(),
                taxable.toPlainString(), percent(rate), amount.toPlainString())) {
            table.addCell(cell(new Phrase(value, text(9.5f, INK)), Element.ALIGN_RIGHT));
        }
    }

    private PdfPTable totals(CustomerOrder order, Invoice invoice) {
        PdfPTable table = table(3, 1.2f);
        table.setWidthPercentage(48);
        table.setHorizontalAlignment(Element.ALIGN_RIGHT);
        table.setSpacingBefore(12);
        table.setKeepTogether(true);
        total(table, "Products", order.getItemsTotal());
        if (order.getDiscountTotal().signum() > 0) {
            total(table, "Discount", order.getDiscountTotal().negate());
        }
        total(table, "Delivery", order.getDelivery().fee());
        PdfPCell label = cell(new Phrase("Total", strong(12, INK)), Element.ALIGN_LEFT);
        PdfPCell value = cell(new Phrase("₹" + invoice.total().toPlainString(), strong(12, INK)), Element.ALIGN_RIGHT);
        label.setBackgroundColor(SHADE);
        value.setBackgroundColor(SHADE);
        table.addCell(label);
        table.addCell(value);
        return table;
    }

    private void total(PdfPTable table, String label, BigDecimal value) {
        PdfPCell name = cell(new Phrase(label, text(9.5f, INK)), Element.ALIGN_LEFT);
        PdfPCell amount = cell(new Phrase(value.toPlainString(), text(9.5f, INK)), Element.ALIGN_RIGHT);
        name.setBorder(PdfPCell.NO_BORDER);
        amount.setBorder(PdfPCell.NO_BORDER);
        table.addCell(name);
        table.addCell(amount);
    }

    /** What GST rules want to see: the tax for each rate, and who gets it. */
    private PdfPTable taxes(CustomerOrder order, Invoice invoice) {
        Map<BigDecimal, Tax> byRate = new TreeMap<>();
        order.getItems().stream().filter(item -> item.getSuppliedQuantity().signum() > 0).forEach(item -> byRate.merge(item.getGstRate(),
                new Tax(item.getLineTotal().subtract(item.getTaxAmount()).subtract(item.getCessAmount()), item.getTaxAmount(), item.getCessAmount()),
                InvoicePdf::add));
        if (order.getDelivery().fee().signum() > 0) {
            byRate.merge(order.getDelivery().gstRate(),
                    Pricing.taxInside(order.getDelivery().fee(), order.getDelivery().gstRate(), BigDecimal.ZERO), InvoicePdf::add);
        }
        boolean sameState = invoice.placeOfSupply().equals(invoice.seller().stateCode());
        PdfPTable table = table(1, 1.4f, 1.4f, 1.4f, 1.2f);
        table.setSpacingBefore(20);
        table.setKeepTogether(true);
        for (String title : List.of("GST rate", "Taxable", sameState ? "CGST" : "IGST", sameState ? "SGST" : "", "Cess")) {
            PdfPCell cell = cell(new Phrase(title, strong(9, INK)), title.equals("GST rate") ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT);
            cell.setBackgroundColor(SHADE);
            table.addCell(cell);
        }
        byRate.forEach((rate, tax) -> {
            BigDecimal half = tax.tax().divide(BigDecimal.TWO);
            taxRow(table, percent(rate), tax.taxable(), sameState ? half : tax.tax(), sameState ? half : null, tax.cess());
        });
        taxRow(table, "Total", invoice.taxable(), sameState ? invoice.cgst() : invoice.igst(), sameState ? invoice.sgst() : null, invoice.cess());
        return table;
    }

    private void taxRow(PdfPTable table, String label, BigDecimal... values) {
        table.addCell(cell(new Phrase(label, text(9.5f, INK)), Element.ALIGN_LEFT));
        for (BigDecimal value : values) {
            table.addCell(cell(new Phrase(value == null ? "" : value.setScale(2).toPlainString(), text(9.5f, INK)), Element.ALIGN_RIGHT));
        }
    }

    private static Tax add(Tax a, Tax b) {
        return new Tax(a.taxable().add(b.taxable()), a.tax().add(b.tax()), a.cess().add(b.cess()));
    }

    private static String percent(BigDecimal rate) {
        return rate.stripTrailingZeros().toPlainString() + "%";
    }

    private static PdfPTable table(float... widths) {
        var table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        return table;
    }

    private static PdfPCell plain(Phrase content, int alignment) {
        PdfPCell cell = cell(content, alignment);
        cell.setBorder(PdfPCell.NO_BORDER);
        cell.setPaddingLeft(0);
        cell.setPaddingRight(0);
        return cell;
    }

    private static PdfPCell cell(Phrase content, int alignment) {
        var cell = new PdfPCell(content);
        cell.setHorizontalAlignment(alignment);
        cell.setBorder(PdfPCell.BOTTOM);
        cell.setBorderColor(LINE);
        cell.setPadding(5);
        cell.setLeading(0, 1.35f);
        return cell;
    }

    private Font text(float size, Color colour) {
        return new Font(regular, size, Font.NORMAL, colour);
    }

    private Font strong(float size, Color colour) {
        return new Font(bold, size, Font.NORMAL, colour);
    }

    private static BaseFont font(String file) {
        try {
            byte[] content = new ClassPathResource("fonts/" + file).getContentAsByteArray();
            return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, content, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
