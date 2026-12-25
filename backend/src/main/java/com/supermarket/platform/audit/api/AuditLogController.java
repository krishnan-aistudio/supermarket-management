package com.supermarket.platform.audit.api;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.audit.domain.AuditLog;
import com.supermarket.platform.common.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin: audit trail")
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@PreAuthorize("hasAuthority('audit:view')")
class AuditLogController {

    record AuditLogResponse(long id, Instant occurredAt, @Nullable UUID actorUserId, String action, AuditLog.Outcome outcome,
                            @Nullable String entityType, @Nullable String entityId, @Nullable String ipAddress, @Nullable String requestId,
                            Map<String, Object> details) {
        static AuditLogResponse of(AuditLog log) {
            return new AuditLogResponse(log.getId(), log.getOccurredAt(), log.getActorUserId(), log.getAction(),
                    log.getOutcome(), log.getEntityType(), log.getEntityId(), log.getIpAddress(), log.getRequestId(),
                    log.getDetails());
        }
    }

    private final AuditService audit;

    AuditLogController(AuditService audit) {
        this.audit = audit;
    }

    @GetMapping
    PageResponse<AuditLogResponse> search(
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @ParameterObject @PageableDefault(size = 50) Pageable pageable) {
        Pageable newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("id").descending());
        return PageResponse.of(audit.search(new AuditService.Query(actorId, action, entityId, from, to), newestFirst),
                AuditLogResponse::of);
    }
}
