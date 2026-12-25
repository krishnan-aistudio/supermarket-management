package com.supermarket.platform.catalogue.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {

    @EntityGraph(attributePaths = "product")
    Optional<ProductVariant> findWithProductById(UUID id);

    @EntityGraph(attributePaths = "product")
    Optional<ProductVariant> findWithProductByDetailsBarcode(String barcode);

    @EntityGraph(attributePaths = "product")
    List<ProductVariant> findByDetailsSkuIn(Collection<String> skus);

    boolean existsByDetailsSku(String sku);

    boolean existsByDetailsBarcode(String barcode);
}
