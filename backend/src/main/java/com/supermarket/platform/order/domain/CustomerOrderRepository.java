package com.supermarket.platform.order.domain;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, UUID> {

    Optional<CustomerOrder> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    /** The user id is part of the lookup, so one customer can never reach another's order. */
    Optional<CustomerOrder> findByIdAndUserId(UUID id, UUID userId);

    /** Whoever changes an order holds this first, before its payment, coupon, slot or stock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> lock(UUID id);

    @Query("""
            select o.id from CustomerOrder o where o.paymentStatus = 'PENDING' and o.paymentDueAt is not null
              and o.status = 'ORDER_PLACED' and o.createdAt < :placedBefore order by o.paymentDueAt""")
    List<UUID> findAwaitingPayment(Instant placedBefore, Pageable limit);
}
