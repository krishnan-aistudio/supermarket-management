package com.supermarket.platform.catalogue.application;

import com.supermarket.platform.audit.application.AuditService;
import com.supermarket.platform.catalogue.domain.Category;
import com.supermarket.platform.catalogue.domain.CategoryRepository;
import com.supermarket.platform.common.error.ApiException;
import com.supermarket.platform.media.ImageStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private static final int IMAGE_EDGE = 800;

    private final CategoryRepository categories;
    private final ImageStore images;
    private final AuditService audit;

    CategoryService(CategoryRepository categories, ImageStore images, AuditService audit) {
        this.categories = categories;
        this.images = images;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Category> all() {
        return categories.findAllByOrderBySortOrderAscNameAsc();
    }

    @Transactional
    public Category create(String name, UUID parentId, int sortOrder) {
        checkParent(null, parentId);
        Category category = new Category(Slugs.unique(name, categories::existsBySlug));
        category.update(name, parentId, sortOrder, true);
        categories.save(category);
        audit.success("CATEGORY_CREATED", "CATEGORY", category.getId(), Map.of("name", name));
        return category;
    }

    @Transactional
    public Category update(UUID id, String name, UUID parentId, int sortOrder, boolean active) {
        Category category = get(id);
        checkParent(id, parentId);
        category.update(name, parentId, sortOrder, active);
        audit.success("CATEGORY_UPDATED", "CATEGORY", id, Map.of("name", name, "active", active));
        return category;
    }

    @Transactional
    public Category setImage(UUID id, byte[] upload) {
        Category category = get(id);
        String previous = category.getImageKey();
        category.setImageKey(images.save("categories", upload, IMAGE_EDGE));
        if (previous != null) {
            images.delete(previous);
        }
        return category;
    }

    private Category get(UUID id) {
        return categories.findById(id).orElseThrow(() -> ApiException.notFound("Category not found."));
    }

    /** Two levels are enough for a supermarket, and keep every category listing to one simple query. */
    private void checkParent(UUID id, UUID parentId) {
        if (parentId == null) {
            return;
        }
        Category parent = categories.findById(parentId)
                .orElseThrow(() -> ApiException.badRequest("UNKNOWN_CATEGORY", "The parent category does not exist."));
        if (parentId.equals(id) || parent.getParentId() != null || (id != null && categories.existsByParentId(id))) {
            throw ApiException.badRequest("CATEGORY_TOO_DEEP", "Categories can be nested only one level deep.");
        }
    }
}
