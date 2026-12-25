package com.supermarket.platform.delivery.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryZoneRepository extends JpaRepository<DeliveryZone, UUID> {

    @EntityGraph(attributePaths = "pincodes")
    List<DeliveryZone> findByStoreIdOrderByDetailsName(UUID storeId);
}
