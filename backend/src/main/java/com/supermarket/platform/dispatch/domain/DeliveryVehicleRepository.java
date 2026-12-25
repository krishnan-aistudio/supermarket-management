package com.supermarket.platform.dispatch.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryVehicleRepository extends JpaRepository<DeliveryVehicle, UUID> {

    Optional<DeliveryVehicle> findByPartnerIdAndActiveTrue(UUID partnerId);

    Optional<DeliveryVehicle> findByRegistrationNumber(String registrationNumber);
}
