package com.supermarket.platform.auth.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/** One signed-in device. DynamicUpdate keeps a refresh from writing back a stale revokedAt over a logout. */
@Entity
@Table(name = "auth_sessions")
@DynamicUpdate
public class AuthSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID userId;
    private Instant createdAt;
    private Instant expiresAt;
    private Instant revokedAt;
    private String revokedReason;
    private String ipAddress;
    private String userAgent;

    protected AuthSession() {
    }

    public AuthSession(UUID userId, Instant createdAt, Instant expiresAt, String ipAddress, String userAgent) {
        this.userId = userId;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void extendTo(Instant newExpiry) {
        this.expiresAt = newExpiry;
    }

    public boolean isLive(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }
}
