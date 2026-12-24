package com.supermarket.platform.inventory.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface InventoryRepository extends JpaRepository<InventoryItem, UUID> {

    @Modifying(flushAutomatically = true)
    @Query(value = "insert into inventory (store_id, variant_id) values (:storeId, :variantId) on conflict do nothing", nativeQuery = true)
    void createIfMissing(UUID storeId, UUID variantId);

    /** Everyone who changes this stock waits here, so the numbers read next stay true until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InventoryItem i where i.storeId = :storeId and i.variantId = :variantId")
    Optional<InventoryItem> lock(UUID storeId, UUID variantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InventoryItem i where i.id = :id")
    Optional<InventoryItem> lockById(UUID id);
}
