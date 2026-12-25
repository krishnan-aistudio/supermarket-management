package com.supermarket.platform.payment.domain;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    @EntityGraph(attributePaths = "payment")
    List<Refund> findByPaymentOrderIdOrderByCreatedAt(UUID orderId);

    @EntityGraph(attributePaths = "payment")
    @Query("select r from Refund r where :status is null or r.status = :status")
    Page<Refund> search(Refund.Status status, Pageable pageable);

    @EntityGraph(attributePaths = "payment")
    Optional<Refund> findWithPaymentById(UUID id);

    Optional<Refund> findByProviderRefundId(String providerRefundId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> lock(UUID id);

    /** Everything returned or about to be. Failed and rejected refunds gave nothing back. */
    @Query("select coalesce(sum(r.amount), 0) from Refund r where r.payment.id = :paymentId and r.status not in ('FAILED', 'REJECTED')")
    BigDecimal promised(UUID paymentId);

    @Query("select coalesce(sum(r.amount), 0) from Refund r where r.payment.id = :paymentId and r.status = 'COMPLETED'")
    BigDecimal completed(UUID paymentId);

    /** Refunds the gateway has yet to hear of, and those it has not confirmed for a while. */
    @Query("""
            select r.id from Refund r where r.payment.provider is not null
              and (r.status = 'REQUESTED' or (r.status = 'PROCESSING' and r.updatedAt < :checkedBefore)) order by r.createdAt""")
    List<UUID> findDue(Instant checkedBefore, Pageable limit);

    @Modifying
    @Query("update Refund r set r.updatedAt = :at where r.id = :id")
    void markChecked(UUID id, Instant at);
}
