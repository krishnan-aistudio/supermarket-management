package com.supermarket.platform.delivery.domain;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliverySlotRepository extends JpaRepository<DeliverySlot, UUID> {

    List<DeliverySlot> findByZoneIdOrderByDayOfWeekAscStartsAtAsc(UUID zoneId);

    Optional<DeliverySlot> findByIdAndZoneId(UUID id, UUID zoneId);

    boolean existsByZoneIdAndDayOfWeekAndStartsAt(UUID zoneId, short dayOfWeek, LocalTime startsAt);
}
