package com.supermarket.platform.dispatch.domain;

import com.supermarket.platform.dispatch.domain.DeliveryAssignment.Status;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DeliveryAssignmentRepository extends JpaRepository<DeliveryAssignment, UUID> {

    @Query("select a from DeliveryAssignment a where a.orderId = :orderId and a.status in ('OFFERED', 'ACCEPTED')")
    Optional<DeliveryAssignment> findLive(UUID orderId);

    /** Only the id, so that the order can be locked before the assignment is read. */
    @Query("select a.orderId from DeliveryAssignment a where a.id = :id and a.partnerId = :partnerId")
    Optional<UUID> findOrderId(UUID id, UUID partnerId);

    List<DeliveryAssignment> findByPartnerIdAndStatusInOrderByOfferedAt(UUID partnerId, Collection<Status> statuses);

    @Query("select a.orderId from DeliveryAssignment a where a.status = 'OFFERED' and a.offerExpiresAt <= :now")
    List<UUID> findOrdersWithExpiredOffer(Instant now);

    @Query("""
            select a from DeliveryAssignment a where (:status is null or a.status = :status)
              and (:partnerId is null or a.partnerId = :partnerId) and (:orderId is null or a.orderId = :orderId)
            order by a.offeredAt desc, a.id""")
    Page<DeliveryAssignment> search(Status status, UUID partnerId, UUID orderId, Pageable pageable);
}
