package com.supermarket.platform.inventory.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    List<Supplier> findAllByOrderByDetailsNameAsc();

    Optional<Supplier> findByDetailsGstin(String gstin);
}
