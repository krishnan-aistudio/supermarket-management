package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.domain.Banner;
import com.supermarket.platform.catalogue.domain.BannerRepository;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.media.ImageStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BannerService {

    private static final int IMAGE_EDGE = 1600;

    private final BannerRepository banners;
    private final ImageStore images;
    private final AuditService audit;

    BannerService(BannerRepository banners, ImageStore images, AuditService audit) {
        this.banners = banners;
        this.images = images;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Banner> all() {
        return banners.findAllByOrderByDetailsSortOrderAscCreatedAtDesc();
    }

    @Transactional
    public Banner create(Banner.Details details, byte[] picture) {
        Banner banner = banners.save(new Banner(images.save("banners", picture, IMAGE_EDGE), details));
        audit.success("BANNER_CREATED", "BANNER", banner.getId(), Map.of("title", details.title()));
        return banner;
    }

    @Transactional
    public Banner update(UUID id, Banner.Details details) {
        Banner banner = get(id);
        banner.setDetails(details);
        audit.success("BANNER_UPDATED", "BANNER", id, Map.of("title", details.title(), "active", details.active()));
        return banner;
    }

    @Transactional
    public Banner setImage(UUID id, byte[] picture) {
        Banner banner = get(id);
        images.delete(banner.getImageKey());
        banner.setImageKey(images.save("banners", picture, IMAGE_EDGE));
        return banner;
    }

    @Transactional
    public void delete(UUID id) {
        Banner banner = get(id);
        banners.delete(banner);
        images.delete(banner.getImageKey());
        audit.success("BANNER_DELETED", "BANNER", id, Map.of("title", banner.getDetails().title()));
    }

    private Banner get(UUID id) {
        return banners.findById(id).orElseThrow(() -> ApiException.notFound("Banner not found."));
    }
}
