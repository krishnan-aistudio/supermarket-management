package com.supermarket.platform.store.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.store.domain.Store;
import com.supermarket.platform.store.domain.StoreRepository;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The supermarket itself. There is one, known by a fixed code. */
@Service
public class StoreService {

    static final String MAIN = "MAIN";

    private final StoreRepository stores;
    private final AuditService audit;

    StoreService(StoreRepository stores, AuditService audit) {
        this.stores = stores;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Optional<Store> find() {
        return stores.findByCode(MAIN);
    }

    @Transactional(readOnly = true)
    public Store current() {
        return find().orElseThrow(() -> ApiException.conflict("STORE_NOT_CONFIGURED",
                "Enter the store's details first, with PUT /api/v1/admin/store."));
    }

    @Transactional
    public Store save(Store.Details details) {
        Store store = stores.findByCode(MAIN).orElseGet(() -> stores.save(new Store(MAIN, details)));
        store.setDetails(details);
        audit.success("STORE_UPDATED", "STORE", store.getId(), Map.of("name", details.name()));
        return store;
    }
}
