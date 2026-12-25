package com.supermarket.platform.inventory.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StockBatchRepository extends JpaRepository<StockBatch, UUID> {

    Optional<StockBatch> findByInventoryIdAndBatchNumber(UUID inventoryId, String batchNumber);

    /** First to expire comes first. */
    @Query("""
            select b from StockBatch b where b.inventoryId = :inventoryId and b.remainingQuantity > 0
            order by b.expiresOn asc nulls last, b.createdAt asc, b.id""")
    List<StockBatch> findRemaining(UUID inventoryId);

    /** Only ids: the caller must lock the stock before it reads the batch itself. */
    @Query("select b.id, b.inventoryId from StockBatch b where b.remainingQuantity > 0 and b.expiresOn < :today order by b.inventoryId")
    List<Object[]> findExpired(LocalDate today);
}
