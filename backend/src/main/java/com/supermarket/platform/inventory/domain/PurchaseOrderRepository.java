package com.supermarket.platform.inventory.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, UUID> {

    @EntityGraph(attributePaths = "supplier")
    @Query("""
            select o from PurchaseOrder o
            where (:status is null or o.status = :status) and (:supplierId is null or o.supplier.id = :supplierId)""")
    Page<PurchaseOrder> search(PurchaseOrder.Status status, UUID supplierId, Pageable pageable);

    /** Two people entering the same delivery take turns, so it cannot be received twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<PurchaseOrder> lock(UUID id);

    boolean existsBySupplierIdAndSupplierInvoiceNumberAndIdNot(UUID supplierId, String invoiceNumber, UUID id);

    @Query(value = "select nextval('purchase_order_number_seq')", nativeQuery = true)
    long nextNumber();
}
