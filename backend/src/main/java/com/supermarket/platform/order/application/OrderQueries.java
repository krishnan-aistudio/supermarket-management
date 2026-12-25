package com.supermarket.platform.order.application;

import com.supermarket.platform.cart.application.CartViews.TaxView;
import com.supermarket.platform.cart.application.Pricing;
import com.supermarket.platform.cart.application.Pricing.Tax;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.customer.application.CustomerService;
import com.supermarket.platform.customer.domain.CustomerProfile;
import com.supermarket.platform.delivery.application.SlotService;
import com.supermarket.platform.delivery.domain.DeliveryType;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.media.ImageStore.ImageUrls;
import com.supermarket.platform.order.application.OrderViews.DeliveryAddress;
import com.supermarket.platform.order.application.OrderViews.DeliveryTime;
import com.supermarket.platform.order.application.OrderViews.IssueView;
import com.supermarket.platform.order.application.OrderViews.ItemPreview;
import com.supermarket.platform.order.application.OrderViews.OrderDetail;
import com.supermarket.platform.order.application.OrderViews.OrderLine;
import com.supermarket.platform.order.application.OrderViews.OrderSummary;
import com.supermarket.platform.order.application.OrderViews.RefundView;
import com.supermarket.platform.order.application.OrderViews.StaffIssue;
import com.supermarket.platform.order.application.OrderViews.StaffOrderDetail;
import com.supermarket.platform.order.application.OrderViews.StaffOrderSummary;
import com.supermarket.platform.order.application.OrderViews.TimelineEntry;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrder.PaymentStatus;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderIssue;
import com.supermarket.platform.order.domain.OrderIssueRepository;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.RefundService;
import com.supermarket.platform.payment.domain.Payment;
import com.supermarket.platform.payment.domain.Refund;
import com.supermarket.platform.user.application.AccountService;
import com.supermarket.platform.user.domain.User;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the order screens show. */
@Service
@Transactional(readOnly = true)
public class OrderQueries {

    /** Null fields do not filter. {@code text} matches an order number, or a customer's name or phone. */
    public record Filter(Collection<OrderStatus> statuses, PaymentStatus paymentStatus, Payment.Method paymentMethod, LocalDate from, LocalDate to,
                         String text) {
    }

    private static final int PREVIEW = 4;
    private static final String SUMMARY = """
            select o.id, o.order_number, o.created_at, o.status, o.payment_method, o.payment_status, o.grand_total,
                   (select count(*) from order_items i where i.order_id = o.id) as item_count,
                   coalesce(u.full_name, o.recipient_name) as customer_name, u.phone as customer_phone, o.pincode, o.delivery_type,
                   o.delivery_date, s.starts_at, s.ends_at
            from customer_orders o join users u on u.id = o.user_id left join delivery_slots s on s.id = o.delivery_slot_id
            """;

    private final CustomerOrderRepository orders;
    private final OrderIssueRepository issues;
    private final IssueService issueService;
    private final InvoiceService invoices;
    private final RefundService refunds;
    private final SlotService slots;
    private final CustomerService customers;
    private final AccountService accounts;
    private final ImageStore images;
    private final JdbcClient jdbc;
    private final ZoneId zone;

    OrderQueries(CustomerOrderRepository orders, OrderIssueRepository issues, IssueService issueService, InvoiceService invoices,
                 RefundService refunds, SlotService slots, CustomerService customers, AccountService accounts, ImageStore images,
                 JdbcClient jdbc, @Value("${app.time-zone}") ZoneId zone) {
        this.orders = orders;
        this.issues = issues;
        this.issueService = issueService;
        this.invoices = invoices;
        this.refunds = refunds;
        this.slots = slots;
        this.customers = customers;
        this.accounts = accounts;
        this.images = images;
        this.jdbc = jdbc;
        this.zone = zone;
    }

    /** Newest first. */
    public Page<OrderSummary> mine(UUID userId, Pageable pageable) {
        Page<StaffOrderSummary> page = page("where o.user_id = :user", Map.of("user", userId), pageable);
        return page.map(StaffOrderSummary::order);
    }

    public OrderDetail mine(UUID userId, UUID orderId) {
        return detail(orders.findByIdAndUserId(orderId, userId).orElseThrow(OrderQueries::notFound));
    }

    public InvoiceService.Document myInvoice(UUID userId, UUID orderId) {
        return invoices.print(orders.findByIdAndUserId(orderId, userId).orElseThrow(OrderQueries::notFound));
    }

    public InvoiceService.Document invoice(UUID orderId) {
        return invoices.print(orders.findById(orderId).orElseThrow(OrderQueries::notFound));
    }

    /** Newest first. */
    public Page<StaffOrderSummary> search(Filter filter, Pageable pageable) {
        var where = new StringBuilder("where true");
        Map<String, Object> params = new HashMap<>();
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            where.append(" and o.status in (:statuses)");
            params.put("statuses", filter.statuses().stream().map(Enum::name).toList());
        }
        if (filter.paymentStatus() != null) {
            where.append(" and o.payment_status = :paymentStatus");
            params.put("paymentStatus", filter.paymentStatus().name());
        }
        if (filter.paymentMethod() != null) {
            where.append(" and o.payment_method = :paymentMethod");
            params.put("paymentMethod", filter.paymentMethod().name());
        }
        if (filter.from() != null) {
            where.append(" and o.created_at >= :from");
            params.put("from", filter.from().atStartOfDay(zone).toOffsetDateTime());
        }
        if (filter.to() != null) {
            where.append(" and o.created_at < :to");
            params.put("to", filter.to().plusDays(1).atStartOfDay(zone).toOffsetDateTime());
        }
        if (filter.text() != null && !filter.text().isBlank()) {
            where.append(" and (lower(o.order_number) like :text escape '\\' or lower(u.full_name) like :text escape '\\' or u.phone like :text escape '\\')");
            params.put("text", "%" + filter.text().trim().toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%");
        }
        return page(where.toString(), params, pageable);
    }

    public StaffOrderDetail forStaff(UUID orderId) {
        CustomerOrder order = orders.findById(orderId).orElseThrow(OrderQueries::notFound);
        User customer = accounts.get(order.getUserId());
        CustomerProfile profile = customers.profile(order.getUserId());
        String packer = order.getPackedBy() == null ? null : accounts.get(order.getPackedBy()).getFullName();
        return new StaffOrderDetail(detail(order), customer.getFullName(), customer.getPhone(), profile.getSubstitutionPolicy(),
                List.copyOf(profile.getAllergies()), packer, order.getStatus().next(), refunds.refundable(orderId));
    }

    public Page<StaffIssue> issues(OrderIssue.Status status, Pageable pageable) {
        return issueService.search(status, pageable).map(this::staffIssue);
    }

    public StaffIssue issue(UUID issueId) {
        return staffIssue(issues.findById(issueId).orElseThrow(OrderQueries::notFound));
    }

    public static RefundView view(Refund refund) {
        return new RefundView(refund.getId(), refund.getAmount(), refund.getReason(), refund.getStatus(), refund.getCreatedAt(),
                refund.getProcessedAt());
    }

    private StaffIssue staffIssue(OrderIssue issue) {
        CustomerOrder order = issue.getItem().getOrder();
        return new StaffIssue(view(issue), order.getId(), order.getOrderNumber(), IssueService.worth(issue));
    }

    private OrderDetail detail(CustomerOrder order) {
        UUID id = order.getId();
        CustomerOrder.Address a = order.getAddress();
        CustomerOrder.Delivery d = order.getDelivery();
        var slot = d.slotId() == null ? null : slots.slot(d.slotId());
        return new OrderDetail(id, order.getOrderNumber(), order.getCreatedAt(), order.getStatus(), order.getPaymentMethod(), order.getPaymentStatus(),
                order.isAwaitingPayment() ? order.getPaymentDueAt() : null,
                new DeliveryTime(d.type(), d.date(), slot == null ? null : slot.startsAt(), slot == null ? null : slot.endsAt()),
                new DeliveryAddress(a.recipientName(), a.recipientPhone(), a.line1(), a.line2(), a.landmark(), a.city(), a.state(), a.pincode(),
                        a.latitude(), a.longitude(), a.deliveryInstructions()),
                lines(order), order.getItemsTotal(), order.getDiscountTotal(), couponCode(order), d.fee(), taxes(order), order.getTaxTotal(),
                order.getGrandTotal(), timeline(id), refunds.of(id).stream().map(OrderQueries::view).toList(),
                issues.findByItemOrderIdOrderByCreatedAt(id).stream().map(this::view).toList(),
                invoices.find(id).map(InvoiceService.Invoice::number).orElse(null), order.getCancellationReason(),
                order.getStatus().isCancellableByCustomer(), issueService.isOpenFor(order));
    }

    private List<OrderLine> lines(CustomerOrder order) {
        record Shown(String slug, String image) {
        }
        Map<UUID, Shown> shown = new HashMap<>();
        jdbc.sql("""
                select v.id, case when p.status = 'ACTIVE' then p.slug end as slug,
                       (select object_key from product_images i where i.product_id = p.id
                        order by i.variant_id is not distinct from v.id desc, i.sort_order, i.id limit 1) as image
                from product_variants v join products p on p.id = v.product_id where v.id in (:ids)""")
                .param("ids", order.getItems().stream().map(OrderItem::getVariantId).toList())
                .query(rs -> {
                    shown.put(rs.getObject("id", UUID.class), new Shown(rs.getString("slug"), rs.getString("image")));
                });
        return order.getItems().stream().map(item -> {
            Shown product = shown.get(item.getVariantId());
            return new OrderLine(item.getId(), item.getVariantId(), product.slug(), item.getProductName(), item.getVariantName(), item.getSku(),
                    images.urls(product.image()), item.getQuantity(), item.getPickedQuantity(), item.getMrp(), item.getUnitPrice(),
                    item.getDiscount(), item.getLineTotal());
        }).toList();
    }

    private static List<TaxView> taxes(CustomerOrder order) {
        Map<BigDecimal, TaxView> byRate = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            if (item.getLineTotal().signum() > 0) {
                add(byRate, item.getGstRate(), new Tax(item.getLineTotal().subtract(item.getTaxAmount()).subtract(item.getCessAmount()),
                        item.getTaxAmount(), item.getCessAmount()));
            }
        }
        if (order.getDelivery().fee().signum() > 0) {
            add(byRate, order.getDelivery().gstRate(), Pricing.taxInside(order.getDelivery().fee(), order.getDelivery().gstRate(), BigDecimal.ZERO));
        }
        return List.copyOf(byRate.values());
    }

    private static void add(Map<BigDecimal, TaxView> byRate, BigDecimal rate, Tax tax) {
        byRate.merge(rate, new TaxView(rate, tax.taxable(), tax.tax(), tax.cess()),
                (x, y) -> new TaxView(rate, x.taxable().add(y.taxable()), x.tax().add(y.tax()), x.cess().add(y.cess())));
    }

    private String couponCode(CustomerOrder order) {
        return order.getCouponId() == null ? null
                : jdbc.sql("select code from coupons where id = :id").param("id", order.getCouponId()).query(String.class).single();
    }

    private List<TimelineEntry> timeline(UUID orderId) {
        return jdbc.sql("select to_status, created_at, note from order_status_history where order_id = :order order by id").param("order", orderId)
                .query((rs, n) -> new TimelineEntry(OrderStatus.valueOf(rs.getString("to_status")), rs.getTimestamp("created_at").toInstant(),
                        rs.getString("note"))).list();
    }

    private IssueView view(OrderIssue issue) {
        return new IssueView(issue.getId(), issue.getItem().getId(), issue.getItem().getProductName(), issue.getType(), issue.getQuantity(),
                issue.getDescription(), images.urls(issue.getPhotoKey()), issue.getStatus(), issue.getResolution(), issue.getCreatedAt());
    }

    private Page<StaffOrderSummary> page(String where, Map<String, Object> filter, Pageable pageable) {
        long total = jdbc.sql("select count(*) from customer_orders o join users u on u.id = o.user_id " + where).params(filter)
                .query(Long.class).single();
        Map<String, Object> params = new HashMap<>(filter);
        params.put("limit", pageable.getPageSize());
        params.put("offset", pageable.getOffset());
        List<StaffOrderSummary> rows = jdbc.sql(SUMMARY + where + " order by o.created_at desc, o.id limit :limit offset :offset").params(params)
                .query((rs, n) -> summary(rs)).list();
        Map<UUID, List<ItemPreview>> previews = previews(rows.stream().map(row -> row.order().id()).toList());
        rows.forEach(row -> row.order().preview().addAll(previews.getOrDefault(row.order().id(), List.of())));
        return new PageImpl<>(rows, pageable, total);
    }

    private Map<UUID, List<ItemPreview>> previews(List<UUID> orderIds) {
        Map<UUID, List<ItemPreview>> found = new HashMap<>();
        if (!orderIds.isEmpty()) {
            jdbc.sql("""
                    select * from (
                        select i.order_id, i.product_name, row_number() over (partition by i.order_id order by i.line_total desc, i.id) as place,
                               (select object_key from product_images pi where pi.product_id = v.product_id
                                order by pi.variant_id is not distinct from v.id desc, pi.sort_order, pi.id limit 1) as image
                        from order_items i join product_variants v on v.id = i.variant_id where i.order_id in (:ids)) ranked
                    where place <= :limit order by order_id, place""").param("ids", orderIds).param("limit", PREVIEW)
                    .query(rs -> {
                        ImageUrls image = images.urls(rs.getString("image"));
                        found.computeIfAbsent(rs.getObject("order_id", UUID.class), id -> new ArrayList<>())
                                .add(new ItemPreview(rs.getString("product_name"), image));
                    });
        }
        return found;
    }

    private static StaffOrderSummary summary(ResultSet rs) throws SQLException {
        var status = OrderStatus.valueOf(rs.getString("status"));
        var method = Payment.Method.valueOf(rs.getString("payment_method"));
        var payment = PaymentStatus.valueOf(rs.getString("payment_status"));
        boolean awaiting = payment == PaymentStatus.PENDING && method.isOnline() && status != OrderStatus.CANCELLED;
        return new StaffOrderSummary(
                new OrderSummary(rs.getObject("id", UUID.class), rs.getString("order_number"), rs.getTimestamp("created_at").toInstant(), status,
                        method, payment, awaiting, rs.getBigDecimal("grand_total"), rs.getInt("item_count"), new ArrayList<>()),
                rs.getString("customer_name"), rs.getString("customer_phone"), rs.getString("pincode"),
                new DeliveryTime(DeliveryType.valueOf(rs.getString("delivery_type")), rs.getObject("delivery_date", LocalDate.class),
                        rs.getObject("starts_at", LocalTime.class), rs.getObject("ends_at", LocalTime.class)));
    }

    private static ApiException notFound() {
        return ApiException.notFound("Order not found.");
    }
}
