package com.supermarket.platform.inventory.application;

import com.supermarket.platform.common.config.BusinessDay;
import com.supermarket.platform.inventory.domain.StockMovement;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the stock screens show. Plain SQL, because each row draws on several tables. */
@Service
@Transactional(readOnly = true)
public class StockQueries {

    public record StockLevel(UUID variantId, UUID productId, String productName, String variantName, String sku,
                             @Nullable String barcode, BigDecimal onHand, BigDecimal reserved, BigDecimal available,
                             BigDecimal reorderLevel, boolean low, @Nullable LocalDate nextExpiry) {
    }

    public record BatchLevel(UUID batchId, UUID variantId, String productName, String variantName, String sku, String batchNumber,
                             @Nullable LocalDate manufacturedOn, @Nullable LocalDate expiresOn, BigDecimal received,
                             BigDecimal remaining, @Nullable BigDecimal unitCost) {
    }

    @Schema(name = "StockMovement")
    public record Movement(long id, StockMovement.Type type, @Nullable String batchNumber, BigDecimal onHandChange,
                           BigDecimal reservedChange, BigDecimal onHandAfter, BigDecimal reservedAfter,
                           @Nullable String referenceType, @Nullable UUID referenceId, @Nullable String reason,
                           Instant createdAt, @Nullable String createdBy) {
    }

    /** Sizes that were never stocked have no inventory row yet, and must still show up, as zero. */
    private static final String LEVELS = """
            from product_variants v
            join products p on p.id = v.product_id
            left join inventory i on i.variant_id = v.id
            where %s""";
    private static final String LEVEL_COLUMNS = """
            select v.id as variant_id, p.id as product_id, p.name as product_name, v.name as variant_name, v.sku, v.barcode,
                   coalesce(i.on_hand_quantity, 0) as on_hand, coalesce(i.reserved_quantity, 0) as reserved,
                   coalesce(i.on_hand_quantity - i.reserved_quantity, 0) as available, coalesce(i.reorder_level, 0) as reorder_level,
                   coalesce(i.on_hand_quantity - i.reserved_quantity <= i.reorder_level, true) as low,
                   (select min(b.expires_on) from inventory_batches b
                    where b.inventory_id = i.id and b.remaining_quantity > 0) as next_expiry
            """;

    private final JdbcClient jdbc;
    private final BusinessDay businessDay;

    StockQueries(JdbcClient jdbc, BusinessDay businessDay) {
        this.jdbc = jdbc;
        this.businessDay = businessDay;
    }

    /** With {@code lowOnly}, lists what is on sale and at or below its reorder level, emptiest first. */
    public Page<StockLevel> levels(String search, boolean lowOnly, Pageable pageable) {
        String text = search == null ? "" : search.trim();
        String where = """
                (:text = '' or lower(p.name) like :pattern escape '\\' or v.sku = :text or v.barcode = :text)
                """ + (lowOnly ? """
                and v.active and p.status = 'ACTIVE' and coalesce(i.on_hand_quantity - i.reserved_quantity <= i.reorder_level, true)
                """ : "");
        String pattern = "%" + text.toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
        String from = LEVELS.formatted(where);
        long total = jdbc.sql("select count(*) " + from).param("text", text).param("pattern", pattern)
                .query(Long.class).single();
        List<StockLevel> rows = jdbc.sql(LEVEL_COLUMNS + from
                        + (lowOnly ? " order by available, p.name, v.id" : " order by p.name, v.unit_quantity, v.id")
                        + " limit :limit offset :offset")
                .param("text", text).param("pattern", pattern)
                .param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query(StockLevel.class).list();
        return new PageImpl<>(rows, pageable, total);
    }

    public Optional<StockLevel> level(UUID variantId) {
        return jdbc.sql(LEVEL_COLUMNS + LEVELS.formatted("v.id = :id")).param("id", variantId).query(StockLevel.class).optional();
    }

    public List<BatchLevel> batches(UUID variantId) {
        return batchQuery("i.variant_id = :value and b.remaining_quantity > 0", variantId);
    }

    /** Stock that expires within {@code days}, or already has. */
    public List<BatchLevel> expiringWithin(int days) {
        return batchQuery("b.remaining_quantity > 0 and b.expires_on <= :value", businessDay.today().plusDays(days));
    }

    private List<BatchLevel> batchQuery(String where, Object value) {
        return jdbc.sql("""
                select b.id as batch_id, v.id as variant_id, p.name as product_name, v.name as variant_name, v.sku, b.batch_number,
                       b.manufactured_on, b.expires_on, b.received_quantity as received, b.remaining_quantity as remaining, b.unit_cost
                from inventory_batches b
                join inventory i on i.id = b.inventory_id
                join product_variants v on v.id = i.variant_id
                join products p on p.id = v.product_id
                where %s
                order by b.expires_on nulls last, p.name, b.id
                limit 500""".formatted(where)).param("value", value).query(BatchLevel.class).list();
    }

    /** Newest first. */
    public Page<Movement> movements(UUID variantId, Pageable pageable) {
        long total = jdbc.sql("""
                select count(*) from inventory_transactions t join inventory i on i.id = t.inventory_id
                where i.variant_id = :variantId""").param("variantId", variantId).query(Long.class).single();
        List<Movement> rows = jdbc.sql("""
                select t.id, t.transaction_type as type, b.batch_number, t.on_hand_delta as on_hand_change,
                       t.reserved_delta as reserved_change, t.on_hand_after, t.reserved_after, t.reference_type, t.reference_id,
                       t.reason, t.created_at, u.full_name as created_by
                from inventory_transactions t
                join inventory i on i.id = t.inventory_id
                left join inventory_batches b on b.id = t.batch_id
                left join users u on u.id = t.created_by
                where i.variant_id = :variantId
                order by t.id desc limit :limit offset :offset""")
                .param("variantId", variantId).param("limit", pageable.getPageSize()).param("offset", pageable.getOffset())
                .query((rs, n) -> new Movement(rs.getLong("id"), StockMovement.Type.valueOf(rs.getString("type")),
                        rs.getString("batch_number"), rs.getBigDecimal("on_hand_change"), rs.getBigDecimal("reserved_change"),
                        rs.getBigDecimal("on_hand_after"), rs.getBigDecimal("reserved_after"), rs.getString("reference_type"),
                        rs.getObject("reference_id", UUID.class), rs.getString("reason"),
                        rs.getTimestamp("created_at").toInstant(), rs.getString("created_by"))).list();
        return new PageImpl<>(rows, pageable, total);
    }
}
