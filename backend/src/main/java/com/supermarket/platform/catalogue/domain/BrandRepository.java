package com.supermarket.platform.catalogue.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandRepository extends JpaRepository<Brand, UUID> {

    List<Brand> findAllByOrderByNameAsc();

    Optional<Brand> findByNameIgnoreCase(String name);

    boolean existsBySlug(String slug);
}
