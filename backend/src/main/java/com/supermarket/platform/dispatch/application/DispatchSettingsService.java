package com.supermarket.platform.dispatch.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.dispatch.domain.DispatchSettings;
import com.supermarket.platform.dispatch.domain.DispatchSettingsRepository;
import com.supermarket.platform.store.application.StoreService;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchSettingsService {

    private final DispatchSettingsRepository settings;
    private final StoreService stores;
    private final AuditService audit;

    DispatchSettingsService(DispatchSettingsRepository settings, StoreService stores, AuditService audit) {
        this.settings = settings;
        this.stores = stores;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public DispatchSettings current() {
        UUID store = stores.current().getId();
        return settings.findById(store).orElseGet(() -> new DispatchSettings(store));
    }

    /** New earnings count for new offers. What was offered before stays as promised. */
    @Transactional
    public DispatchSettings save(boolean automatic, int offerSeconds, BigDecimal baseEarning, BigDecimal earningPerKm) {
        DispatchSettings current = current();
        current.update(automatic, offerSeconds, baseEarning, earningPerKm);
        audit.success("DISPATCH_SETTINGS_CHANGED", "STORE", stores.current().getId(), Map.of("automatic", automatic,
                "offerSeconds", offerSeconds, "baseEarning", String.valueOf(baseEarning), "earningPerKm", String.valueOf(earningPerKm)));
        return settings.save(current);
    }
}
