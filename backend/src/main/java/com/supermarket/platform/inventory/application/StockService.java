package com.supermarket.platform.inventory.application;

import com.supermarket.platform.catalogue.domain.ProductVariant;
import com.supermarket.platform.catalogue.domain.ProductVariantRepository;
import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.inventory.domain.InventoryItem;
import com.supermarket.platform.inventory.domain.InventoryRepository;
import com.supermarket.platform.inventory.domain.StockBatch;
import com.supermarket.platform.inventory.domain.StockBatchRepository;
import com.supermarket.platform.inventory.domain.StockMovement;
import com.supermarket.platform.inventory.domain.StockMovement.Reference;
import com.supermarket.platform.inventory.domain.StockMovement.Type;
import com.supermarket.platform.inventory.domain.StockMovementRepository;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only place that changes stock. Each change locks the stock row, so changes to one item happen one after another, and
 * writes a line to the ledger in the same transaction.
 */
@Service
public class StockService {

    /** Goods coming in. Only {@code quantity} is always needed; products that expire need a batch number and expiry date too. */
    public record Receipt(BigDecimal quantity, String batchNumber, LocalDate manufacturedOn, LocalDate expiresOn,
                          BigDecimal unitCost, UUID purchaseOrderItemId) {
    }

    private final InventoryRepository inventory;
    private final StockBatchRepository batches;
    private final StockMovementRepository movements;
    private final ProductVariantRepository variants;
    private final StoreService stores;
    private final BusinessDay businessDay;

    StockService(InventoryRepository inventory, StockBatchRepository batches, StockMovementRepository movements,
                 ProductVariantRepository variants, StoreService stores, BusinessDay businessDay) {
        this.inventory = inventory;
        this.batches = batches;
        this.movements = movements;
        this.variants = variants;
        this.stores = stores;
        this.businessDay = businessDay;
    }

    @Transactional
    public void receive(UUID variantId, Receipt receipt, Type type, Reference reference, String reason) {
        ProductVariant variant = variant(variantId);
        checkQuantity(variant, receipt.quantity());
        checkDates(variant, receipt);
        InventoryItem item = lock(variantId);
        StockBatch batch = receipt.batchNumber() == null ? null : batchFor(item, receipt);
        if (batch != null) {
            batch.add(receipt.quantity());
            batches.saveAndFlush(batch);
        }
        move(item, batch, type, receipt.quantity(), reference, reason);
    }

    /** Takes from {@code batchId} if given, and otherwise from whatever expires first. */
    @Transactional
    public void remove(UUID variantId, BigDecimal quantity, UUID batchId, Type type, Reference reference, String reason) {
        checkQuantity(variant(variantId), quantity);
        InventoryItem item = lock(variantId);
        if (item.getAvailableQuantity().compareTo(quantity) < 0) {
            throw ApiException.conflict("INSUFFICIENT_STOCK",
                    "Only " + plain(item.getAvailableQuantity()) + " can be taken out. The rest is sold or not there.");
        }
        take(item, quantity, batchId, type, reference, reason);
    }

    /** Promises stock to an order. It stays on the shelf, but nobody else can buy it. */
    @Transactional
    public void reserve(UUID variantId, BigDecimal quantity, Reference reference) {
        ProductVariant variant = variant(variantId);
        checkQuantity(variant, quantity);
        InventoryItem item = lock(variantId);
        BigDecimal available = item.getAvailableQuantity();
        if (available.compareTo(quantity) < 0) {
            String name = variant.getProduct().getDetails().name();
            throw ApiException.conflict("INSUFFICIENT_STOCK", available.signum() > 0
                    ? "Only " + plain(available) + " of " + name + " left." : name + " has just sold out.");
        }
        changeReserved(item, Type.RESERVE, quantity, reference);
    }

    /** Ends a promise made by {@link #reserve}. */
    @Transactional
    public void release(UUID variantId, BigDecimal quantity, Reference reference) {
        changeReserved(lock(variantId), Type.RELEASE, quantity.negate(), reference);
    }

    /** Takes {@code sold} off the shelf for an order that had {@code reserved} promised to it. */
    @Transactional
    public void sellReserved(UUID variantId, BigDecimal reserved, BigDecimal sold, Reference reference) {
        if (sold.signum() > 0) {
            checkQuantity(variant(variantId), sold);
        }
        InventoryItem item = lock(variantId);
        changeReserved(item, Type.RELEASE, reserved.negate(), reference);
        if (sold.signum() > 0) {
            take(item, sold, null, Type.ONLINE_SALE, reference, null);
        }
    }

    /** Puts everything sold under {@code reference} back where it came from, batch by batch. Call it once per sale. */
    @Transactional
    public void returnSold(Reference reference, String reason) {
        for (StockMovement sale : movements.findByReferenceTypeAndReferenceIdAndTransactionTypeOrderByInventoryId(
                reference.type(), reference.id(), Type.ONLINE_SALE)) {
            InventoryItem item = inventory.lockById(sale.getInventoryId()).orElseThrow();
            BigDecimal quantity = sale.getOnHandDelta().negate();
            StockBatch batch = sale.getBatchId() == null ? null : batches.findById(sale.getBatchId()).orElseThrow();
            if (batch != null) {
                batch.giveBack(quantity);
            }
            move(item, batch, Type.RETURN_IN, quantity, reference, reason);
        }
    }

    /** Sets the stock to what someone counted on the shelf. */
    @Transactional
    public void recordCount(UUID variantId, BigDecimal counted, String reason) {
        ProductVariant variant = variant(variantId);
        if (counted.signum() != 0) {
            checkQuantity(variant, counted);
        }
        InventoryItem item = lock(variantId);
        BigDecimal difference = counted.subtract(item.getOnHandQuantity());
        if (counted.compareTo(item.getReservedQuantity()) < 0) {
            throw ApiException.conflict("BELOW_RESERVED",
                    plain(item.getReservedQuantity()) + " are promised to orders. Cancel or change those orders first.");
        }
        if (difference.signum() > 0) {
            if (variant.getProduct().getDetails().trackExpiry()) {
                throw ApiException.conflict("BATCH_REQUIRED",
                        "This product has expiry dates. Add the extra stock as a stock-in with its batch and date.");
            }
            move(item, null, Type.ADJUSTMENT, difference, null, reason);
        } else if (difference.signum() < 0) {
            take(item, difference.negate(), null, Type.ADJUSTMENT, null, reason);
        }
    }

    @Transactional
    public void setReorderLevel(UUID variantId, BigDecimal level) {
        variant(variantId);
        lock(variantId).setReorderLevel(level);
    }

    /** Batches past their date that still have stock, as pairs of batch id and stock id. */
    @Transactional(readOnly = true)
    List<Object[]> expiredBatches() {
        return batches.findExpired(businessDay.today());
    }

    /** Safe to run on several copies of the API at once: the second finds nothing left to write off. */
    @Transactional
    boolean writeOffExpired(UUID batchId, UUID inventoryId) {
        InventoryItem item = inventory.lockById(inventoryId).orElseThrow();
        StockBatch batch = batches.findById(batchId).orElseThrow();
        // Whatever orders already hold stays until packing staff replace or cancel it.
        BigDecimal quantity = batch.getRemainingQuantity().min(item.getAvailableQuantity());
        if (quantity.signum() <= 0) {
            return false;
        }
        batch.take(quantity);
        move(item, batch, Type.EXPIRED, quantity.negate(), null, "Expired on " + batch.getExpiresOn());
        return true;
    }

    private void take(InventoryItem item, BigDecimal quantity, UUID batchId, Type type, Reference reference, String reason) {
        List<StockBatch> remaining = batches.findRemaining(item.getId());
        if (batchId != null) {
            StockBatch chosen = remaining.stream().filter(b -> b.getId().equals(batchId)).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("UNKNOWN_BATCH", "This batch has no stock left."));
            if (chosen.getRemainingQuantity().compareTo(quantity) < 0) {
                throw ApiException.conflict("INSUFFICIENT_STOCK",
                        "This batch has only " + plain(chosen.getRemainingQuantity()) + " left.");
            }
            remaining = List.of(chosen);
        }
        BigDecimal left = quantity;
        for (StockBatch batch : remaining) {
            if (left.signum() == 0) {
                break;
            }
            BigDecimal part = left.min(batch.getRemainingQuantity());
            batch.take(part);
            move(item, batch, type, part.negate(), reference, reason);
            left = left.subtract(part);
        }
        if (left.signum() > 0) {
            move(item, null, type, left.negate(), reference, reason);
        }
    }

    private void move(InventoryItem item, StockBatch batch, Type type, BigDecimal delta, Reference reference, String reason) {
        item.changeOnHand(delta);
        movements.save(new StockMovement(item, batch, type, delta, BigDecimal.ZERO, reference, reason));
    }

    private void changeReserved(InventoryItem item, Type type, BigDecimal delta, Reference reference) {
        item.changeReserved(delta);
        movements.save(new StockMovement(item, null, type, BigDecimal.ZERO, delta, reference, null));
    }

    private InventoryItem lock(UUID variantId) {
        UUID storeId = stores.current().getId();
        return inventory.lock(storeId, variantId).orElseGet(() -> {
            inventory.createIfMissing(storeId, variantId);
            return inventory.lock(storeId, variantId).orElseThrow();
        });
    }

    private StockBatch batchFor(InventoryItem item, Receipt receipt) {
        StockBatch existing = batches.findByInventoryIdAndBatchNumber(item.getId(), receipt.batchNumber()).orElse(null);
        if (existing == null) {
            return new StockBatch(item.getId(), receipt.purchaseOrderItemId(), receipt.batchNumber(), receipt.manufacturedOn(),
                    receipt.expiresOn(), receipt.unitCost());
        }
        if (!Objects.equals(existing.getExpiresOn(), receipt.expiresOn())) {
            throw ApiException.conflict("BATCH_MISMATCH",
                    "Batch " + receipt.batchNumber() + " is already recorded with expiry date " + existing.getExpiresOn() + ".");
        }
        return existing;
    }

    private void checkDates(ProductVariant variant, Receipt receipt) {
        if (variant.getProduct().getDetails().trackExpiry() && (receipt.expiresOn() == null || receipt.batchNumber() == null)) {
            throw ApiException.badRequest("EXPIRY_REQUIRED",
                    variant.getProduct().getDetails().name() + " needs a batch number and an expiry date.");
        }
        if (receipt.batchNumber() == null && (receipt.expiresOn() != null || receipt.manufacturedOn() != null)) {
            throw ApiException.badRequest("BATCH_NUMBER_REQUIRED", "Enter a batch number along with its dates.");
        }
        if (receipt.expiresOn() != null && receipt.expiresOn().isBefore(businessDay.today())) {
            throw ApiException.badRequest("ALREADY_EXPIRED", "These goods have already expired.");
        }
        if (receipt.expiresOn() != null && receipt.manufacturedOn() != null && receipt.expiresOn().isBefore(receipt.manufacturedOn())) {
            throw ApiException.badRequest("INVALID_DATES", "The expiry date is before the manufacturing date.");
        }
    }

    private ProductVariant variant(UUID id) {
        return variants.findWithProductById(id).orElseThrow(() -> ApiException.notFound("Product size not found."));
    }

    private static void checkQuantity(ProductVariant variant, BigDecimal quantity) {
        if (!variant.accepts(quantity)) {
            throw ApiException.badRequest("WHOLE_NUMBER_REQUIRED",
                    variant.getProduct().getDetails().name() + " is counted in whole units.");
        }
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
