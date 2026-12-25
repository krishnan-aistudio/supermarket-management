package com.supermarket.platform.dispatch.domain;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DispatchSettingsRepository extends JpaRepository<DispatchSettings, UUID> {
}
