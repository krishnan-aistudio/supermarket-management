package com.supermarket.platform.catalogue.domain;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    boolean existsBySlug(String slug);

    @EntityGraph(attributePaths = "brand")
    @Query("select p from Product p where lower(p.details.name) in :names")
    List<Product> findByLowerNameIn(Collection<String> names);

    /** {@code pattern} is a lower-case LIKE pattern with '\' as its escape character; {@code code} is a whole SKU or barcode. */
    @EntityGraph(attributePaths = {"category", "brand"})
    @Query("""
            select p from Product p
            where (:categoryId is null or p.category.id = :categoryId or p.category.parentId = :categoryId)
              and (:brandId is null or p.brand.id = :brandId)
              and (:status is null or p.status = :status)
              and (:pattern is null or lower(p.details.name) like :pattern escape '\\'
                   or exists (select 1 from ProductVariant v where v.product = p
                              and (v.details.sku = :code or v.details.barcode = :code)))
            """)
    Page<Product> search(UUID categoryId, UUID brandId, Product.Status status, String pattern, String code, Pageable pageable);
}
