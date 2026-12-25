package com.supermarket.platform.dispatch.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DeliveryPartnerRepository extends JpaRepository<DeliveryPartner, UUID> {

    /** Only the id, so that the partner can be locked before they are read. */
    @Query("select p.id from DeliveryPartner p where p.userId = :userId and p.status = 'ACTIVE'")
    Optional<UUID> findActiveId(UUID userId);

    /** Whoever changes what a partner delivers holds this, after the lock on the order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from DeliveryPartner p where p.id = :id")
    Optional<DeliveryPartner> lock(UUID id);

    boolean existsByUserId(UUID userId);

    @Query(value = "select nextval('delivery_partner_code_seq')", nativeQuery = true)
    long nextCode();
}
