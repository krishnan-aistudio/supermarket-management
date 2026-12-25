package com.supermarket.platform.customer.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, UUID> {

    List<CustomerAddress> findByUserIdOrderByDefaultAddressDescCreatedAtDesc(UUID userId);

    /** The user id is part of every lookup, so one customer can never reach another's address. */
    Optional<CustomerAddress> findByIdAndUserId(UUID id, UUID userId);

    Optional<CustomerAddress> findFirstByUserIdOrderByCreatedAtDesc(UUID userId);

    long countByUserId(UUID userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CustomerAddress a set a.defaultAddress = false where a.userId = :userId and a.defaultAddress = true")
    void clearDefault(UUID userId);
}
