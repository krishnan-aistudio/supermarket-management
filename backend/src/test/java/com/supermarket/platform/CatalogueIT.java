package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

class CatalogueIT extends CatalogueFixture {

    @Test
    void aNewProductIsHiddenUntilItIsPublished() {
        String name = "Toor dal " + tag();
        Reply created = post("/admin/products", admin, Map.of("product", product(name, "rice-and-grains"),
                "variants", List.of(size("1 kg", "SKU-" + tag(), 180, 165), size("5 kg", "SKU-" + tag(), 850, 800))));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.text("/status")).isEqualTo("DRAFT");
        assertThat(created.body().at("/variants/0/isDefault").asBoolean()).isTrue();
        assertThat(created.body().at("/variants/1/isDefault").asBoolean()).isFalse();
        assertThat(get("/products/" + created.text("/slug"), null).status()).isEqualTo(404);

        put("/admin/products/" + created.text("/id") + "/status", admin, Map.of("status", "ACTIVE"));
        assertThat(get("/products/" + created.text("/slug"), null).text("/name")).isEqualTo(name);
        assertThat(get("/products/" + created.text("/id"), null).text("/name")).isEqualTo(name);
    }

    @Test
    void onlyPeopleWhoManageTheCatalogueCanChangeIt() {
        for (String role : List.of("CASHIER", "PACKING_STAFF", "INVENTORY_STAFF")) {
            assertThat(get("/admin/products", signInStaff(role).text("/accessToken")).status()).isEqualTo(403);
        }
        assertThat(get("/admin/products", customerToken()).status()).isEqualTo(403);
        assertThat(get("/admin/products", null).status()).isEqualTo(401);
        assertThat(get("/admin/products", signInStaff("STORE_MANAGER").text("/accessToken")).status()).isEqualTo(200);
    }

    @Test
    void aPriceAboveMrpAndADuplicateSkuAreRefused() {
        Made made = onSale(product("Salt " + tag(), "rice-and-grains"), 20);
        Reply above = post("/admin/products/" + made.id() + "/variants", admin, size("Big", "SKU-" + tag(), 50, 51));
        assertThat(above.status()).isEqualTo(400);
        assertThat(above.text("/errors/0/message")).contains("MRP");

        Reply duplicate = post("/admin/products/" + made.id() + "/variants", admin, size("Big", made.skus().getFirst(), 50, 50));
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.code()).isEqualTo("SKU_IN_USE");
    }

    @Test
    void theDefaultSizeCanMoveAndAPriceChangeIsAudited() {
        Made made = onSale(product("Oil " + tag(), "rice-and-grains"), 90, 80);
        Map<String, Object> second = size("Size 2", made.skus().get(1), 100, 70);
        second.put("makeDefault", true);
        Reply changed = put("/admin/variants/" + made.variantIds().get(1), admin, second);
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.body().at("/variants/0/isDefault").asBoolean()).isFalse();
        assertThat(changed.body().at("/variants/1/isDefault").asBoolean()).isTrue();

        String details = jdbc.queryForObject("select details::text from audit_logs where action = 'PRICE_CHANGED' and entity_id = ?",
                String.class, made.id());
        assertThat(json.readTree(details).get("newPrice").asDouble()).isEqualTo(70);
    }

    @Test
    void deactivatingTheDefaultSizePromotesAnotherButTheLastOneStays() {
        Made made = onSale(product("Ghee " + tag(), "dairy-products"), 90, 80);
        Reply first = put("/admin/variants/" + made.variantIds().get(0) + "/active", admin, Map.of("active", false));
        assertThat(first.body().at("/variants/1/isDefault").asBoolean()).isTrue();
        Reply last = put("/admin/variants/" + made.variantIds().get(1) + "/active", admin, Map.of("active", false));
        assertThat(last.status()).isEqualTo(409);
        assertThat(last.code()).isEqualTo("NO_ACTIVE_VARIANT");
        assertThat(values(get("/products/" + made.slug(), null), "/variants", "id")).containsExactly(made.variantIds().get(1));
    }

    @Test
    void aProductWithStockHistoryCannotBeDeleted() {
        Made fresh = onSale(product("Jam " + tag(), "bakery"), 90);
        assertThat(delete("/admin/products/" + fresh.id(), admin).status()).isEqualTo(204);

        Made stocked = onSale(product("Jam " + tag(), "bakery"), 90);
        stockIn(stocked.variant(), 1);
        Reply refused = delete("/admin/products/" + stocked.id(), admin);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.code()).isEqualTo("PRODUCT_IN_USE");
        assertThat(get("/admin/products/" + stocked.id(), admin).status()).isEqualTo(200);
    }

    @Test
    void picturesAreResizedOrderedAndServed() throws Exception {
        Made made = onSale(product("Honey " + tag(), "rice-and-grains"), 90);
        String images = "/admin/products/" + made.id() + "/images";
        assertThat(upload(HttpMethod.POST, images, admin, picture(2000, 1000), null, null).status()).isEqualTo(201);
        Reply two = upload(HttpMethod.POST, images, admin, picture(100, 100), null, null);
        List<String> ids = values(two, "/images", "id");
        String url = two.text("/images/0/url");

        Path stored = Path.of("target/test-media", url.replace("/media/", ""));
        BufferedImage large = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(stored)));
        assertThat(large.getWidth()).isEqualTo(1000);
        assertThat(large.getHeight()).isEqualTo(500);

        Reply reordered = put(images + "/order", admin, Map.of("imageIds", List.of(ids.get(1), ids.get(0))));
        assertThat(values(reordered, "/images", "id")).containsExactly(ids.get(1), ids.get(0));
        assertThat(get("/products/" + made.slug(), null).body().get("images")).hasSize(2);

        assertThat(delete(images + "/" + ids.get(0), admin).body().get("images")).hasSize(1);
        assertThat(stored).doesNotExist();
    }

    @Test
    void aFileThatIsNotAPictureIsRefused() {
        Made made = onSale(product("Vinegar " + tag(), "rice-and-grains"), 90);
        Reply refused = upload(HttpMethod.POST, "/admin/products/" + made.id() + "/images", admin,
                "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8), null, null);
        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.code()).isEqualTo("INVALID_IMAGE");
    }

    @Test
    void importsACsvFileAndUpdatesItTheSecondTime() {
        String t = tag();
        String header = "Product Name,Category,Brand,GST rate,Size,SKU,Unit,Unit quantity,MRP,Selling price\n";
        String file = header + "Atta %1$s,Rice and grains,Brand %1$s,5,1 kg,A1-%1$s,KG,1,60,55\n".formatted(t)
                + "Atta %1$s,,Brand %1$s,,5 kg,A5-%1$s,KG,5,280,250\n".formatted(t);
        Reply trial = importFile(file, true);
        assertThat(trial.body().get("saved").asBoolean()).isFalse();
        assertThat(trial.number("/productsCreated")).isEqualTo(1);
        assertThat(get("/admin/products?search=A1-" + t, admin).number("/totalItems")).isZero();

        Reply saved = importFile(file, false);
        assertThat(saved.body().get("errors")).isEmpty();
        assertThat(saved.number("/variantsCreated")).isEqualTo(2);
        Reply again = importFile(file.replace("60,55", "60,49"), false);
        assertThat(again.number("/productsCreated")).isZero();
        assertThat(again.number("/variantsUpdated")).isEqualTo(2);

        Reply found = get("/admin/products?search=A5-" + t, admin);
        assertThat(found.number("/totalItems")).isEqualTo(1);
        assertThat(found.body().at("/items/0/variants")).hasSize(2);
        assertThat(found.number("/items/0/variants/0/sellingPrice")).isEqualTo(49);
        assertThat(found.text("/items/0/brand/name")).isEqualTo("Brand " + t);
    }

    @Test
    void anImportWithMistakesListsThemAllAndSavesNothing() {
        String t = tag();
        Reply reply = importFile("product_name,category,gst_rate,size,sku,unit,unit_quantity,mrp,selling_price\n"
                + "Good %1$s,Snacks,5,1,G-%1$s,PIECE,1,10,10\n".formatted(t)
                + "Bad %1$s,Nowhere,five,1,B-%1$s,BOX,1,10,12\n".formatted(t)
                + "Twin %1$s,Snacks,5,1,G-%1$s,PIECE,1,10,10\n".formatted(t), false);
        assertThat(reply.body().get("saved").asBoolean()).isFalse();
        assertThat(values(reply, "/errors", "column")).containsExactlyInAnyOrder("category", "gst_rate", "unit", "selling_price", "sku");
        assertThat(reply.number("/errors/0/row")).isEqualTo(3);
        assertThat(get("/admin/products?search=G-" + t, admin).number("/totalItems")).isZero();
    }

    @Test
    void importsExcelWithBarcodesTypedAsNumbers() throws Exception {
        long barcode = 2_100_000_000_000L + System.nanoTime() % 1_000_000_000L;
        var bytes = new ByteArrayOutputStream();
        try (var workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet();
            String[] columns = {"product_name", "category", "gst_rate", "size", "sku", "barcode", "unit", "unit_quantity", "mrp"};
            var header = sheet.createRow(0);
            for (int i = 0; i < columns.length; i++) {
                header.createCell(i).setCellValue(columns[i]);
            }
            var row = sheet.createRow(1);
            String[] text = {"Soap " + tag(), "personal-care", null, "75 g", "X-" + tag(), null, "GRAM"};
            for (int i = 0; i < text.length; i++) {
                if (text[i] != null) {
                    row.createCell(i).setCellValue(text[i]);
                }
            }
            row.createCell(2).setCellValue(18);
            row.createCell(5).setCellValue(barcode);
            row.createCell(7).setCellValue(75);
            row.createCell(8).setCellValue(42.5);
            workbook.write(bytes);
        }
        Reply saved = upload(HttpMethod.POST, "/admin/products/import", admin, bytes.toByteArray(), null, null);
        assertThat(saved.body().get("errors")).isEmpty();
        Reply scanned = get("/admin/products/by-barcode/" + barcode, signInStaff("CASHIER").text("/accessToken"));
        assertThat(scanned.number("/variants/0/mrp")).isEqualTo(42.5);
    }

    @Test
    void categoriesNestOneLevelAndHidingOneHidesItsProducts() {
        String t = tag();
        Reply parent = post("/admin/categories", admin, Map.of("name", "Pets " + t));
        Reply child = post("/admin/categories", admin, Map.of("name", "Cats " + t, "parentId", parent.text("/id")));
        Reply grandchild = post("/admin/categories", admin, Map.of("name", "Kittens " + t, "parentId", child.text("/id")));
        assertThat(grandchild.code()).isEqualTo("CATEGORY_TOO_DEEP");

        Made made = onSale(product("Cat food " + t, child.text("/slug")), 90);
        assertThat(get("/products?category=" + parent.text("/slug"), null).number("/totalItems")).isEqualTo(1);
        put("/admin/categories/" + parent.text("/id"), admin, Map.of("name", "Pets " + t, "active", false));
        assertThat(get("/products/" + made.slug(), null).status()).isEqualTo(404);
        assertThat(get("/categories", null).body().toString()).doesNotContain(t);
    }

    @Test
    void bannersShowOnlyWhileTheyRun() {
        String t = tag();
        Map<String, Object> live = Map.of("title", "Live " + t, "linkType", "CATEGORY", "linkValue", "fruits", "sortOrder", 0,
                "startsAt", "2020-01-01T00:00:00Z", "endsAt", "2099-01-01T00:00:00Z", "active", true);
        Map<String, Object> over = new java.util.HashMap<>(live);
        over.put("title", "Over " + t);
        over.put("endsAt", "2021-01-01T00:00:00Z");
        Reply created = upload(HttpMethod.POST, "/admin/banners", admin, picture(1600, 640), "banner", live);
        assertThat(created.status()).isEqualTo(201);
        upload(HttpMethod.POST, "/admin/banners", admin, picture(1600, 640), "banner", over);
        assertThat(values(get("/home", null), "/banners", "title")).contains("Live " + t).doesNotContain("Over " + t);
        assertThat(delete("/admin/banners/" + created.text("/id"), admin).status()).isEqualTo(204);

        Map<String, Object> script = new java.util.HashMap<>(live);
        script.putAll(Map.of("linkType", "URL", "linkValue", "javascript:alert(1)"));
        assertThat(upload(HttpMethod.POST, "/admin/banners", admin, picture(10, 10), "banner", script).status()).isEqualTo(400);
    }

    private Reply importFile(String csv, boolean trial) {
        return upload(HttpMethod.POST, "/admin/products/import?dryRun=" + trial, admin, csv.getBytes(StandardCharsets.UTF_8), null, null);
    }

    static byte[] picture(int width, int height) {
        try {
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var g = image.createGraphics();
            g.setColor(Color.ORANGE);
            g.fillRect(0, 0, width, height);
            g.dispose();
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "png", bytes);
            return bytes.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
