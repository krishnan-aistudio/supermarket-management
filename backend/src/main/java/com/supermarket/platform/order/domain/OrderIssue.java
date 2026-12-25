package com.supermarket.platform.order.domain;

import com.supermarket.platform.common.persistence.AuditedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;

/** Something wrong with a delivered product. */
@Entity
@Table(name = "order_issues")
public class OrderIssue extends AuditedEntity {

    public enum Type { MISSING, DAMAGED, EXPIRED, WRONG_ITEM }

    public enum Status { OPEN, APPROVED, REJECTED }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_item_id", updatable = false)
    private OrderItem item;
    @Enumerated(EnumType.STRING)
    @Column(name = "issue_type", updatable = false)
    private Type type;
    @Column(updatable = false)
    private BigDecimal quantity;
    @Column(updatable = false)
    private String description;
    @Column(updatable = false)
    private String photoKey;
    @Enumerated(EnumType.STRING)
    private Status status = Status.OPEN;
    private String resolution;

    protected OrderIssue() {
    }

    public OrderIssue(OrderItem item, Type type, BigDecimal quantity, String description, String photoKey) {
        this.item = item;
        this.type = type;
        this.quantity = quantity;
        this.description = description;
        this.photoKey = photoKey;
    }

    public void resolve(Status status, String resolution) {
        this.status = status;
        this.resolution = resolution;
    }

    public UUID getId() {
        return id;
    }

    public OrderItem getItem() {
        return item;
    }

    public Type getType() {
        return type;
    }

    public BigDecimal getQuantity() {
        return quantity;
    }

    public String getDescription() {
        return description;
    }

    public String getPhotoKey() {
        return photoKey;
    }

    public Status getStatus() {
        return status;
    }

    public String getResolution() {
        return resolution;
    }
}
