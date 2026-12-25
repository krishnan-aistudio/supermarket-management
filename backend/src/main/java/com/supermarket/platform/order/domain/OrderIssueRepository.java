package com.supermarket.platform.order.domain;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderIssueRepository extends JpaRepository<OrderIssue, UUID> {

    @EntityGraph(attributePaths = "item")
    List<OrderIssue> findByItemOrderIdOrderByCreatedAt(UUID orderId);

    @EntityGraph(attributePaths = {"item", "item.order"})
    @Query("select i from OrderIssue i where :status is null or i.status = :status")
    Page<OrderIssue> search(OrderIssue.Status status, Pageable pageable);
}
