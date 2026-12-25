package com.supermarket.platform.auth.domain;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {

    @Query("""
            select count(s) > 0 from AuthSession s join User u on u.id = s.userId
            where s.id = :id and s.revokedAt is null and s.expiresAt > :now and u.status = 'ACTIVE'
            """)
    boolean isUsable(UUID id, Instant now);

    @Modifying(flushAutomatically = true)
    @Query("update AuthSession s set s.revokedAt = :now, s.revokedReason = :reason where s.id = :id and s.revokedAt is null")
    int revoke(UUID id, String reason, Instant now);

    @Modifying(flushAutomatically = true)
    @Query("""
            update AuthSession s set s.revokedAt = :now, s.revokedReason = :reason
            where s.userId = :userId and s.revokedAt is null and (:except is null or s.id <> :except)
            """)
    int revokeAll(UUID userId, UUID except, String reason, Instant now);

    @Modifying
    @Query("delete from AuthSession s where s.expiresAt < :before")
    int deleteExpiredBefore(Instant before);
}
