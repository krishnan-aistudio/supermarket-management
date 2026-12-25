package com.supermarket.platform.delivery.application;

import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.delivery.domain.DeliverySlot;
import com.supermarket.platform.delivery.domain.DeliverySlotRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Offers and books the times orders are delivered at. */
@Service
public class SlotService {

    /** @param full true when the slot has all the orders it can take */
    public record SlotView(UUID id, LocalTime startsAt, LocalTime endsAt, boolean full) {
    }

    public record DaySlots(LocalDate date, List<SlotView> slots) {
    }

    private final DeliverySlotRepository slots;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final int daysAhead;

    SlotService(DeliverySlotRepository slots, JdbcClient jdbc, Clock clock, @Value("${app.time-zone}") ZoneId zone,
                @Value("${app.checkout.slot-days}") int daysAhead) {
        this.slots = slots;
        this.jdbc = jdbc;
        this.clock = clock.withZone(zone);
        this.daysAhead = daysAhead;
    }

    /** What can still be chosen, from today on. Full slots are listed as full; days with no slots are left out. */
    @Transactional(readOnly = true)
    public List<DaySlots> upcoming(UUID zoneId) {
        ZonedDateTime now = ZonedDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        List<DeliverySlot> weekly = slots.findByZoneIdOrderByDayOfWeekAscStartsAtAsc(zoneId).stream().filter(DeliverySlot::isActive).toList();
        Map<String, Integer> booked = jdbc.sql("""
                select b.slot_id, b.delivery_date, b.booked_orders from delivery_slot_bookings b
                join delivery_slots s on s.id = b.slot_id
                where s.zone_id = :zone and b.delivery_date >= :today""")
                .param("zone", zoneId).param("today", today)
                .query((rs, n) -> Map.entry(rs.getString("slot_id") + rs.getObject("delivery_date", LocalDate.class), rs.getInt("booked_orders")))
                .list().stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        List<DaySlots> days = new ArrayList<>();
        for (int i = 0; i < daysAhead; i++) {
            LocalDate date = today.plusDays(i);
            List<SlotView> open = weekly.stream()
                    .filter(slot -> slot.getDay() == date.getDayOfWeek() && isOpen(slot, date, now))
                    .map(slot -> new SlotView(slot.getId(), slot.getStartsAt(), slot.getEndsAt(),
                            booked.getOrDefault(slot.getId().toString() + date, 0) >= slot.getMaxOrders()))
                    .toList();
            if (!open.isEmpty()) {
                days.add(new DaySlots(date, open));
            }
        }
        return days;
    }

    /** Takes one place in a slot, in the caller's transaction. */
    @Transactional
    public void book(UUID zoneId, UUID slotId, LocalDate date) {
        ZonedDateTime now = ZonedDateTime.now(clock);
        DeliverySlot slot = slots.findByIdAndZoneId(slotId, zoneId).filter(DeliverySlot::isActive).orElse(null);
        if (slot == null || slot.getDay() != date.getDayOfWeek() || !isOpen(slot, date, now)
                || !date.isBefore(now.toLocalDate().plusDays(daysAhead))) {
            throw ApiException.conflict("SLOT_CLOSED", "This delivery time can no longer be chosen. Pick another one.");
        }
        int booked = jdbc.sql("""
                insert into delivery_slot_bookings as b (slot_id, delivery_date, max_orders, booked_orders) values (:slot, :date, :max, 1)
                on conflict (slot_id, delivery_date) do update set booked_orders = b.booked_orders + 1, max_orders = excluded.max_orders
                where b.booked_orders < excluded.max_orders""")
                .param("slot", slotId).param("date", date).param("max", slot.getMaxOrders()).update();
        if (booked == 0) {
            throw ApiException.conflict("SLOT_FULL", "This delivery time has just filled up. Pick another one.");
        }
    }

    /** Gives the place back when an order is cancelled. */
    @Transactional
    public void release(UUID slotId, LocalDate date) {
        jdbc.sql("""
                update delivery_slot_bookings set booked_orders = booked_orders - 1
                where slot_id = :slot and delivery_date = :date and booked_orders > 0""")
                .param("slot", slotId).param("date", date).update();
    }

    @Transactional(readOnly = true)
    public SlotView slot(UUID slotId) {
        DeliverySlot slot = slots.findById(slotId).orElseThrow();
        return new SlotView(slotId, slot.getStartsAt(), slot.getEndsAt(), false);
    }

    private static boolean isOpen(DeliverySlot slot, LocalDate date, ZonedDateTime now) {
        return now.isBefore(date.atTime(slot.getStartsAt()).atZone(now.getZone()).minusMinutes(slot.getCutoffMinutes()));
    }
}
