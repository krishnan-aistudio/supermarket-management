package com.supermarket.platform.catalogue.api;

import com.supermarket.platform.catalogue.api.CatalogueDtos.ActiveRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.CreateProductRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.ImageOrderRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.ProductAdminResponse;
import com.supermarket.platform.catalogue.api.CatalogueDtos.ProductRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.StatusRequest;
import com.supermarket.platform.catalogue.api.CatalogueDtos.VariantRequest;
import com.supermarket.platform.catalogue.application.ProductImportService;
import com.supermarket.platform.catalogue.application.ProductService;
import com.supermarket.platform.catalogue.domain.Product;
import com.supermarket.platform.common.web.PageResponse;
import com.supermarket.platform.media.ImageStore;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "Admin: products")
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAuthority('catalogue:manage')")
class ProductAdminController {

    private final ProductService products;
    private final ProductImportService importer;
    private final ImageStore images;

    ProductAdminController(ProductService products, ProductImportService importer, ImageStore images) {
        this.products = products;
        this.importer = importer;
        this.images = images;
    }

    @Operation(summary = "List products", description = "Newest first. `search` matches part of a name, or a whole SKU or barcode.")
    @GetMapping("/products")
    PageResponse<ProductAdminResponse> list(
            @RequestParam(required = false) UUID categoryId, @RequestParam(required = false) UUID brandId,
            @RequestParam(required = false) Product.Status status, @RequestParam(required = false) String search,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        var newestFirst = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by("createdAt").descending().and(Sort.by("id")));
        return PageResponse.of(products.search(new ProductService.Filter(categoryId, brandId, status, search), newestFirst),
                product -> ProductAdminResponse.of(product, images));
    }

    @GetMapping("/products/{id}")
    ProductAdminResponse get(@PathVariable UUID id) {
        return respond(products.get(id));
    }

    @Operation(summary = "Find a product by a scanned barcode")
    @PreAuthorize("hasAnyAuthority('catalogue:manage', 'inventory:view')")
    @GetMapping("/products/by-barcode/{barcode}")
    ProductAdminResponse getByBarcode(@PathVariable String barcode) {
        return respond(products.getByBarcode(barcode));
    }

    @Operation(summary = "Create a product with its sizes", description = "It starts as a draft, which customers cannot see.")
    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    ProductAdminResponse create(@Valid @RequestBody CreateProductRequest request) {
        return respond(products.create(request.product().categoryId(), request.product().brandId(), request.product().toDetails(),
                request.variants().stream().map(VariantRequest::toDetails).toList()));
    }

    @PutMapping("/products/{id}")
    ProductAdminResponse update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
        return respond(products.update(id, request.categoryId(), request.brandId(), request.toDetails()));
    }

    @Operation(summary = "Publish, hide or return a product to draft")
    @PutMapping("/products/{id}/status")
    ProductAdminResponse setStatus(@PathVariable UUID id, @Valid @RequestBody StatusRequest request) {
        return respond(products.setStatus(id, request.status()));
    }

    @Operation(summary = "Delete a product", description = "Only one that was never stocked or sold. Otherwise deactivate it.")
    @DeleteMapping("/products/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable UUID id) {
        products.delete(id);
    }

    @Operation(summary = "Add a size to a product")
    @PostMapping("/products/{id}/variants")
    @ResponseStatus(HttpStatus.CREATED)
    ProductAdminResponse addVariant(@PathVariable UUID id, @Valid @RequestBody VariantRequest request) {
        return respond(products.addVariant(id, request.toDetails(), request.makeDefault()));
    }

    @Operation(summary = "Change a size, including its MRP and selling price", description = "Price changes are audited.")
    @PutMapping("/variants/{id}")
    ProductAdminResponse updateVariant(@PathVariable UUID id, @Valid @RequestBody VariantRequest request) {
        return respond(products.updateVariant(id, request.toDetails(), request.makeDefault()));
    }

    @PutMapping("/variants/{id}/active")
    ProductAdminResponse setVariantActive(@PathVariable UUID id, @Valid @RequestBody ActiveRequest request) {
        return respond(products.setVariantActive(id, request.active()));
    }

    @Operation(summary = "Add a picture", description = "JPEG or PNG, up to 8 MB. The first picture is the main one.")
    @PostMapping(path = "/products/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    ProductAdminResponse addImage(@PathVariable UUID id, @RequestPart MultipartFile file,
                                  @RequestParam(required = false) UUID variantId,
                                  @RequestParam(required = false) String altText) throws IOException {
        return respond(products.addImage(id, variantId, altText, file.getBytes()));
    }

    @Operation(summary = "Put the pictures in order")
    @PutMapping("/products/{id}/images/order")
    ProductAdminResponse orderImages(@PathVariable UUID id, @Valid @RequestBody ImageOrderRequest request) {
        return respond(products.orderImages(id, request.imageIds()));
    }

    @DeleteMapping("/products/{id}/images/{imageId}")
    ProductAdminResponse deleteImage(@PathVariable UUID id, @PathVariable UUID imageId) {
        return respond(products.deleteImage(id, imageId));
    }

    @Operation(summary = "Import products from Excel or CSV", description = """
            One row per size. A known SKU is updated and a new one is created. Nothing is saved if any row has an error. \
            Send `dryRun=true` to check a file first.""")
    @PostMapping(path = "/products/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ProductImportService.Result importProducts(@RequestPart MultipartFile file, @RequestParam(defaultValue = "false") boolean dryRun)
            throws IOException {
        return importer.importProducts(file.getBytes(), dryRun);
    }

    @Operation(summary = "An empty import file with an example row")
    @GetMapping(path = "/products/import/template", produces = "text/csv")
    ResponseEntity<byte[]> importTemplate() {
        String example = "Toor dal,Rice and grains,Example brand,Split pigeon peas,0713,5,0,no,VEG,1 kg,TOOR-1KG,8901234567890,KG,1,no,1000,"
                + "180,165,10,ACTIVE";
        String csv = String.join(",", ProductImportService.COLUMNS) + "\r\n" + example + "\r\n";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("product-import.csv").build().toString())
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    private ProductAdminResponse respond(Product product) {
        return ProductAdminResponse.of(product, images);
    }
}
