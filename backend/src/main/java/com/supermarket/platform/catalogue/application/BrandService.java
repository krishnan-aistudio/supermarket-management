package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.domain.Brand;
import com.supermarket.platform.catalogue.domain.BrandRepository;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.media.ImageStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BrandService {

    private static final int LOGO_EDGE = 600;

    private final BrandRepository brands;
    private final ImageStore images;
    private final AuditService audit;

    BrandService(BrandRepository brands, ImageStore images, AuditService audit) {
        this.brands = brands;
        this.images = images;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Brand> all() {
        return brands.findAllByOrderByNameAsc();
    }

    @Transactional
    public Brand create(String name) {
        checkNameIsFree(name, null);
        Brand brand = brands.save(new Brand(name, Slugs.unique(name, brands::existsBySlug)));
        audit.success("BRAND_CREATED", "BRAND", brand.getId(), Map.of("name", name));
        return brand;
    }

    @Transactional
    public Brand update(UUID id, String name, boolean active) {
        checkNameIsFree(name, id);
        Brand brand = get(id);
        brand.update(name, active);
        audit.success("BRAND_UPDATED", "BRAND", id, Map.of("name", name, "active", active));
        return brand;
    }

    @Transactional
    public Brand setLogo(UUID id, byte[] upload) {
        Brand brand = get(id);
        String previous = brand.getLogoKey();
        brand.setLogoKey(images.save("brands", upload, LOGO_EDGE));
        if (previous != null) {
            images.delete(previous);
        }
        return brand;
    }

    private Brand get(UUID id) {
        return brands.findById(id).orElseThrow(() -> ApiException.notFound("Brand not found."));
    }

    private void checkNameIsFree(String name, UUID ownId) {
        brands.findByNameIgnoreCase(name).filter(other -> !other.getId().equals(ownId)).ifPresent(other -> {
            throw ApiException.conflict("BRAND_EXISTS", "There is already a brand called " + other.getName() + ".");
        });
    }
}
