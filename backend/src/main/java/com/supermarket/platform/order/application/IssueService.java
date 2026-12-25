package com.supermarket.platform.order.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.media.ImageStore;
import com.supermarket.platform.order.domain.CustomerOrder;
import com.supermarket.platform.order.domain.CustomerOrderRepository;
import com.supermarket.platform.order.domain.OrderIssue;
import com.supermarket.platform.order.domain.OrderIssueRepository;
import com.supermarket.platform.order.domain.OrderItem;
import com.supermarket.platform.order.domain.OrderStatus;
import com.supermarket.platform.payment.application.RefundService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Missing and damaged products: customers report them, and staff refund them. */
@Service
public class IssueService {

    public record Problem(UUID itemId, OrderIssue.Type type, BigDecimal quantity, String description) {
    }

    private static final int PHOTO_EDGE = 1600;

    private final CustomerOrderRepository orders;
    private final OrderIssueRepository issues;
    private final OrderChanges changes;
    private final RefundService refunds;
    private final ImageStore images;
    private final AuditService audit;
    private final Clock clock;
    private final Duration window;

    IssueService(CustomerOrderRepository orders, OrderIssueRepository issues, OrderChanges changes, RefundService refunds, ImageStore images,
                 AuditService audit, Clock clock, @Value("${app.checkout.issue-window}") Duration window) {
        this.orders = orders;
        this.issues = issues;
        this.changes = changes;
        this.refunds = refunds;
        this.images = images;
        this.audit = audit;
        this.clock = clock;
        this.window = window;
    }

    /** @param photo one picture for all of them, or null */
    @Transactional
    public void report(UUID userId, UUID orderId, List<Problem> problems, byte[] photo) {
        orders.findByIdAndUserId(orderId, userId).orElseThrow(() -> ApiException.notFound("Order not found."));
        CustomerOrder order = changes.lock(orderId);
        if (!isOpenFor(order)) {
            throw ApiException.conflict("REPORT_CLOSED", "Problems can be reported within " + window.toHours() + " hours of delivery.");
        }
        List<OrderIssue> known = new ArrayList<>(issues.findByItemOrderIdOrderByCreatedAt(orderId));
        String photoKey = photo == null ? null : images.save("order-issues", photo, PHOTO_EDGE);
        for (Problem problem : problems) {
            OrderItem item = order.getItems().stream().filter(i -> i.getId().equals(problem.itemId())).findFirst()
                    .orElseThrow(() -> ApiException.badRequest("UNKNOWN_ITEM", "One of these items is not in the order."));
            BigDecimal reported = known.stream().filter(i -> i.getItem().getId().equals(item.getId()) && i.getStatus() != OrderIssue.Status.REJECTED)
                    .map(OrderIssue::getQuantity).reduce(problem.quantity(), BigDecimal::add);
            if (reported.compareTo(item.getSuppliedQuantity()) > 0) {
                throw ApiException.conflict("ALREADY_REPORTED", "That is more " + item.getProductName() + " than you received, counting what you reported before.");
            }
            known.add(issues.save(new OrderIssue(item, problem.type(), problem.quantity(), problem.description(), photoKey)));
        }
    }

    boolean isOpenFor(CustomerOrder order) {
        return order.getStatus() == OrderStatus.DELIVERED && clock.instant().isBefore(order.getDeliveredAt().plus(window));
    }

    @Transactional(readOnly = true)
    public Page<OrderIssue> search(OrderIssue.Status status, Pageable pageable) {
        return issues.search(status, pageable);
    }

    /** @param amount what to give back. Null means what the customer paid for these products */
    @Transactional
    public OrderIssue approve(UUID issueId, BigDecimal amount, String resolution) {
        OrderIssue issue = open(issueId);
        BigDecimal refund = amount != null ? amount : worth(issue);
        UUID orderId = issue.getItem().getOrder().getId();
        if (refund.signum() > 0) {
            refunds.request(orderId, refund, issue.getItem().getProductName() + ": " + issue.getType().name().toLowerCase().replace('_', ' '), issueId);
        }
        return resolve(issue, OrderIssue.Status.APPROVED, resolution);
    }

    @Transactional
    public OrderIssue reject(UUID issueId, String resolution) {
        return resolve(open(issueId), OrderIssue.Status.REJECTED, resolution);
    }

    static BigDecimal worth(OrderIssue issue) {
        OrderItem item = issue.getItem();
        return item.getLineTotal().multiply(issue.getQuantity()).divide(item.getSuppliedQuantity(), 2, RoundingMode.HALF_UP);
    }

    private OrderIssue open(UUID issueId) {
        OrderIssue issue = issues.findById(issueId).orElseThrow(() -> ApiException.notFound("Report not found."));
        changes.lock(issue.getItem().getOrder().getId());
        if (issue.getStatus() != OrderIssue.Status.OPEN) {
            throw ApiException.conflict("ALREADY_RESOLVED", "This report has been dealt with already.");
        }
        return issue;
    }

    private OrderIssue resolve(OrderIssue issue, OrderIssue.Status status, String resolution) {
        issue.resolve(status, resolution);
        audit.success("ORDER_ISSUE_" + status, "ORDER", issue.getItem().getOrder().getId(), Map.of("issueId", issue.getId()));
        return issue;
    }
}
