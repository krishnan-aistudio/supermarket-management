package com.supermarket.platform.payment.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByOrderId(UUID orderId);

    Optional<Payment> findByProviderOrderId(String providerOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.orderId = :orderId")
    Optional<Payment> lockByOrderId(UUID orderId);

    /** Given up on, but the customer may still have paid at the last moment. */
    @Query("select p.orderId from Payment p where p.status = 'CANCELLED' and p.providerOrderId is not null and p.updatedAt > :since")
    List<UUID> findCancelledSince(Instant since);
}
