package com.supermarket.platform.audit.application;

import com.supermarket.platform.audit.domain.AuditLog;
import com.supermarket.platform.audit.domain.AuditLog.Outcome;
import com.supermarket.platform.audit.domain.AuditLogRepository;
import com.supermarket.platform.common.web.ClientInfo;
import com.supermarket.platform.common.web.CurrentUser;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the audit trail. A record joins the caller's transaction, so a change and its audit row commit or roll back together.
 * Never put a password, code, token or full phone number in {@code details}.
 */
@Service
public class AuditService {

    public record Query(UUID actorId, String action, String entityId, Instant from, Instant to) {
    }

    private final AuditLogRepository logs;
    private final Clock clock;

    AuditService(AuditLogRepository logs, Clock clock) {
        this.logs = logs;
        this.clock = clock;
    }

    /** Something the signed-in user did. */
    @Transactional
    public void success(String action, String entityType, Object entityId, Map<String, Object> details) {
        write(CurrentUser.idIfPresent().orElse(null), action, Outcome.SUCCESS, entityType, entityId, details);
    }

    /** Something a user did to their own account, including before they hold a token. */
    @Transactional
    public void userSuccess(UUID userId, String action) {
        write(userId, action, Outcome.SUCCESS, "USER", userId, Map.of());
    }

    @Transactional
    public void userFailure(UUID userId, String action, String reason) {
        write(userId, action, Outcome.FAILURE, "USER", userId, Map.of("reason", reason));
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> search(Query query, Pageable pageable) {
        return logs.findAll((root, criteria, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (query.actorId() != null) {
                where.add(cb.equal(root.get("actorUserId"), query.actorId()));
            }
            if (query.action() != null) {
                where.add(cb.equal(root.get("action"), query.action()));
            }
            if (query.entityId() != null) {
                where.add(cb.equal(root.get("entityId"), query.entityId()));
            }
            if (query.from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), query.from()));
            }
            if (query.to() != null) {
                where.add(cb.lessThan(root.get("occurredAt"), query.to()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        }, pageable);
    }

    private void write(UUID actor, String action, Outcome outcome, String entityType, Object entityId, Map<String, Object> details) {
        ClientInfo client = ClientInfo.current();
        logs.save(new AuditLog(clock.instant(), actor, action, outcome, entityType,
                entityId == null ? null : entityId.toString(),
                client.ipAddress(), client.userAgent(), client.requestId(), details));
    }
}
