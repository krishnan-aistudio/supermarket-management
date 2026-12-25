package com.supermarket.platform.inventory.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.catalogue.domain.ProductVariantRepository;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.inventory.application.StockService.Receipt;
import com.supermarket.platform.inventory.domain.PurchaseOrder;
import com.supermarket.platform.inventory.domain.PurchaseOrder.Status;
import com.supermarket.platform.inventory.domain.PurchaseOrderItem;
import com.supermarket.platform.inventory.domain.PurchaseOrderRepository;
import com.supermarket.platform.inventory.domain.StockMovement;
import com.supermarket.platform.inventory.domain.StockMovement.Reference;
import com.supermarket.platform.inventory.domain.Supplier;
import com.supermarket.platform.inventory.domain.SupplierRepository;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Suppliers and purchase orders. Receiving an order is what brings its goods into stock. */
@Service
public class PurchasingService {

    /** @param gstRate leave null to use the product's own rate */
    public record Line(UUID variantId, BigDecimal quantity, BigDecimal unitCost, BigDecimal gstRate) {
    }

    public record Delivery(UUID variantId, BigDecimal quantity, String batchNumber, LocalDate manufacturedOn, LocalDate expiresOn) {
    }

    private final SupplierRepository suppliers;
    private final PurchaseOrderRepository orders;
    private final ProductVariantRepository variants;
    private final StockService stock;
    private final StoreService stores;
    private final AuditService audit;
    private final BusinessDay businessDay;
    private final Clock clock;

    PurchasingService(SupplierRepository suppliers, PurchaseOrderRepository orders, ProductVariantRepository variants,
                      StockService stock, StoreService stores, AuditService audit, BusinessDay businessDay, Clock clock) {
        this.suppliers = suppliers;
        this.orders = orders;
        this.variants = variants;
        this.stock = stock;
        this.stores = stores;
        this.audit = audit;
        this.businessDay = businessDay;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Supplier> suppliers() {
        return suppliers.findAllByOrderByDetailsNameAsc();
    }

    @Transactional
    public Supplier createSupplier(Supplier.Details details) {
        checkGstinIsFree(details.gstin(), null);
        Supplier supplier = suppliers.save(new Supplier(details));
        audit.success("SUPPLIER_CREATED", "SUPPLIER", supplier.getId(), Map.of("name", details.name()));
        return supplier;
    }

    @Transactional
    public Supplier updateSupplier(UUID id, Supplier.Details details, boolean active) {
        checkGstinIsFree(details.gstin(), id);
        Supplier supplier = suppliers.findById(id).orElseThrow(() -> ApiException.notFound("Supplier not found."));
        supplier.update(details, active);
        audit.success("SUPPLIER_UPDATED", "SUPPLIER", id, Map.of("name", details.name(), "active", active));
        return supplier;
    }

    @Transactional(readOnly = true)
    public Page<PurchaseOrder> search(Status status, UUID supplierId, Pageable pageable) {
        return orders.search(status, supplierId, pageable);
    }

    @Transactional(readOnly = true)
    public PurchaseOrder get(UUID id) {
        return load(orders.findById(id).orElseThrow(PurchasingService::orderNotFound));
    }

    @Transactional
    public PurchaseOrder create(UUID supplierId, LocalDate expectedOn, String notes, List<Line> lines) {
        String number = "PO-%d-%05d".formatted(businessDay.today().getYear(), orders.nextNumber());
        PurchaseOrder order = new PurchaseOrder(number, stores.current().getId());
        order.update(activeSupplier(supplierId), expectedOn, notes);
        setLines(order, lines);
        orders.saveAndFlush(order);
        audit.success("PURCHASE_ORDER_CREATED", "PURCHASE_ORDER", order.getId(), Map.of("number", number));
        return load(order);
    }

    @Transactional
    public PurchaseOrder updateDraft(UUID id, UUID supplierId, LocalDate expectedOn, String notes, List<Line> lines) {
        PurchaseOrder order = lock(id, Set.of(Status.DRAFT), "Only a draft can be changed.");
        order.update(activeSupplier(supplierId), expectedOn, notes);
        order.getItems().clear();
        orders.flush(); // The old lines must go first: a product may appear only once per order.
        setLines(order, lines);
        orders.flush();
        return load(order);
    }

    @Transactional
    public PurchaseOrder place(UUID id) {
        PurchaseOrder order = lock(id, Set.of(Status.DRAFT), "Only a draft can be placed.");
        order.place(businessDay.today());
        audit.success("PURCHASE_ORDER_PLACED", "PURCHASE_ORDER", id, Map.of("total", order.getGrandTotal()));
        return load(order);
    }

    @Transactional
    public PurchaseOrder cancel(UUID id) {
        PurchaseOrder order = lock(id, Set.of(Status.DRAFT, Status.ORDERED), "Goods have already arrived, or it is already cancelled.");
        order.cancel();
        audit.success("PURCHASE_ORDER_CANCELLED", "PURCHASE_ORDER", id, Map.of());
        return load(order);
    }

    /** One product may arrive in several batches, each on its own line. */
    @Transactional
    public PurchaseOrder receive(UUID id, String invoiceNumber, List<Delivery> deliveries) {
        PurchaseOrder order = lock(id, Set.of(Status.ORDERED, Status.PARTIALLY_RECEIVED), "This order is not waiting for goods.");
        if (invoiceNumber != null && orders.existsBySupplierIdAndSupplierInvoiceNumberAndIdNot(
                order.getSupplier().getId(), invoiceNumber, id)) {
            throw ApiException.conflict("INVOICE_ALREADY_ENTERED", "Invoice " + invoiceNumber + " belongs to another order.");
        }
        // Everyone locks stock in the same order, so two deliveries can never wait for each other.
        for (Delivery delivery : deliveries.stream().sorted(Comparator.comparing(Delivery::variantId)).toList()) {
            PurchaseOrderItem item = order.getItems().stream()
                    .filter(i -> i.getVariant().getId().equals(delivery.variantId())).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("NOT_ORDERED", "One of these products is not on the order."));
            if (item.outstanding().compareTo(delivery.quantity()) < 0) {
                throw ApiException.conflict("MORE_THAN_ORDERED", "Only " + item.outstanding().stripTrailingZeros().toPlainString()
                        + " of " + item.getVariant().getDetails().sku() + " are still expected.");
            }
            item.receive(delivery.quantity());
            stock.receive(delivery.variantId(), new Receipt(delivery.quantity(), delivery.batchNumber(), delivery.manufacturedOn(),
                    delivery.expiresOn(), item.getUnitCost(), item.getId()), StockMovement.Type.PURCHASE_IN,
                    new Reference("PURCHASE_ORDER", id), order.getPoNumber());
        }
        order.recordReceipt(invoiceNumber, clock.instant());
        audit.success("PURCHASE_ORDER_RECEIVED", "PURCHASE_ORDER", id,
                Map.of("lines", deliveries.size(), "status", order.getStatus().name()));
        return load(order);
    }

    /** For a short delivery, when the rest is not coming. */
    @Transactional
    public PurchaseOrder close(UUID id) {
        PurchaseOrder order = lock(id, Set.of(Status.PARTIALLY_RECEIVED), "Only a partly received order can be closed.");
        order.close(clock.instant());
        audit.success("PURCHASE_ORDER_CLOSED", "PURCHASE_ORDER", id, Map.of());
        return load(order);
    }

    private void setLines(PurchaseOrder order, List<Line> lines) {
        Set<UUID> seen = new HashSet<>();
        for (Line line : lines) {
            ProductVariant variant = variants.findWithProductById(line.variantId())
                    .orElseThrow(() -> ApiException.badRequest("UNKNOWN_VARIANT", "One of these products does not exist."));
            if (!seen.add(line.variantId())) {
                throw ApiException.badRequest("DUPLICATE_LINE", variant.getDetails().sku() + " is on the order twice.");
            }
            if (!variant.accepts(line.quantity())) {
                throw ApiException.badRequest("WHOLE_NUMBER_REQUIRED", variant.getDetails().sku() + " is ordered in whole units.");
            }
            order.getItems().add(new PurchaseOrderItem(order, variant, line.quantity(), line.unitCost(),
                    line.gstRate() == null ? variant.getProduct().getDetails().gstRate() : line.gstRate()));
        }
        order.recalculate();
    }

    private PurchaseOrder lock(UUID id, Set<Status> allowed, String message) {
        PurchaseOrder order = orders.lock(id).orElseThrow(PurchasingService::orderNotFound);
        if (!allowed.contains(order.getStatus())) {
            throw ApiException.conflict("WRONG_STATUS", message);
        }
        return order;
    }

    private Supplier activeSupplier(UUID id) {
        return suppliers.findById(id).filter(Supplier::isActive)
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_SUPPLIER", "This supplier does not exist or is inactive."));
    }

    private void checkGstinIsFree(String gstin, UUID ownId) {
        if (gstin != null) {
            suppliers.findByDetailsGstin(gstin).filter(other -> !other.getId().equals(ownId)).ifPresent(other -> {
                throw ApiException.conflict("SUPPLIER_EXISTS", other.getDetails().name() + " already has this GSTIN.");
            });
        }
    }

    private static ApiException orderNotFound() {
        return ApiException.notFound("Purchase order not found.");
    }

    private static PurchaseOrder load(PurchaseOrder order) {
        Hibernate.initialize(order.getSupplier());
        order.getItems().forEach(item -> {
            Hibernate.initialize(item.getVariant());
            Hibernate.initialize(item.getVariant().getProduct());
        });
        return order;
    }
}
