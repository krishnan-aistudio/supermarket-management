package com.supermarket.platform.inventory.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    List<StockMovement> findByReferenceTypeAndReferenceIdAndTransactionTypeOrderByInventoryId(
            String referenceType, UUID referenceId, StockMovement.Type type);
}
