package com.supermarket.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.http.HttpMethod;

class FulfilmentIT extends OrderFixture {

    @Test
    void takesAnOrderToTheDoor() throws Exception {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String id = order(asha, "COD", rice, 2).text("/id");
        assertThat(get("/orders/" + id + "/invoice", asha.token()).code()).isEqualTo("NO_INVOICE_YET");
        assertThat(pack(id).code()).isEqualTo("WRONG_ORDER_STATUS");
        deliver(id);

        Reply done = refresh(asha, id);
        assertThat(done.text("/status")).isEqualTo("DELIVERED");
        assertThat(done.text("/paymentStatus")).isEqualTo("PAID");
        assertThat(values(done, "/timeline", "status")).containsExactly("ORDER_PLACED", "ORDER_CONFIRMED", "PICKING_IN_PROGRESS", "PACKED",
                "READY_FOR_DISPATCH", "OUT_FOR_DELIVERY", "DELIVERED");
        assertThat(done.body().get("canReportIssue").asBoolean()).isTrue();
        assertThat(onHand(rice)).isEqualTo(7);
        assertThat(reserved(rice)).isZero();

        assertThat(done.text("/invoiceNumber")).matches("INV\\d{4}-\\d{6}");
        Reply invoice = get("/orders/" + id + "/invoice", asha.token());
        assertThat(invoice.raw().getContentType()).isEqualTo("application/pdf");
        assertThat(invoice.raw().getHeader("Content-Disposition")).contains(done.text("/invoiceNumber"));
        try (var reader = new PdfReader(invoice.raw().getContentAsByteArray())) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains(done.text("/invoiceNumber"), done.text("/orderNumber"), "₹430.00", "CGST", "9968").doesNotContain("IGST");
        }
    }

    @Test
    void invoicesFollowEachOtherAndNeverChange() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String first = order(asha, "COD", rice, 1).text("/id");
        String second = order(asha, "COD", rice, 1).text("/id");
        deliver(first);
        deliver(second);
        String a = refresh(asha, first).text("/invoiceNumber");
        String b = refresh(asha, second).text("/invoiceNumber");
        assertThat(Integer.parseInt(b.substring(8))).isEqualTo(Integer.parseInt(a.substring(8)) + 1);
        assertThat(jdbc.queryForMap("select taxable_amount + cgst_amount + sgst_amount + igst_amount + cess_amount as sum, total_amount as total, cgst_amount as c, "
                + "sgst_amount as s from invoices where invoice_number = ?", a)).satisfies(row -> {
                    assertThat(row.get("sum")).isEqualTo(row.get("total"));
                    assertThat(row.get("c")).isEqualTo(row.get("s"));
                });
    }

    @Test
    void ordersToAnotherStateCarryIgst() {
        String pincode = newPincode();
        zone(pincode, 5);
        String token = customerToken();
        Shopper ravi = new Shopper(token, post("/customers/me/addresses", token, addressIn(pincode, "Tamil Nadu")).text("/id"));
        String id = order(ravi, "COD", goods(210, 9), 1).text("/id");
        deliver(id);
        assertThat(jdbc.queryForMap("select place_of_supply, cgst_amount, igst_amount from invoices where order_id = ?::uuid", id).toString())
                .contains("place_of_supply=33", "cgst_amount=0.00").doesNotContain("igst_amount=0.00");
        assertThat(get("/admin/orders/" + id + "/invoice", admin).status()).isEqualTo(200);
    }

    @Test
    void customersDoNotPayForWhatWasMissing() {
        Shopper asha = shopperInNewZone();
        String rice = goods(100, 9);
        String tea = goods(50, 9);
        String code = coupon(Map.of("discountType", "FLAT", "discountValue", 25));
        addToCart(asha, rice, 2);
        addToCart(asha, tea, 1);
        useCoupon(asha, code);
        Reply order = place(asha, "UPI");
        String id = order.text("/id");
        assertThat(order.number("/total")).isEqualTo(255);
        pay(asha, id);
        staff(id, "confirm");
        staff(id, "start-picking");
        // Orders list their products by name, and these have random ones.
        int first = order.text("/items/0/variantId").equals(rice) ? 0 : 1;
        String riceItem = order.text("/items/" + first + "/id");
        String teaItem = order.text("/items/" + (1 - first) + "/id");
        assertThat(pack(id, riceItem, 3).code()).isEqualTo("TOO_MANY_PICKED");
        assertThat(pack(id, asha.addressId(), 1).code()).isEqualTo("UNKNOWN_ITEM");
        assertThat(pack(id, riceItem, 0, teaItem, 0).code()).isEqualTo("NOTHING_PICKED");
        Reply packed = pack(id, riceItem, 1, teaItem, 0);
        assertThat(packed.status()).isEqualTo(200);

        Reply now = refresh(asha, id);
        // One pack of rice at 100, less its share of the coupon, and delivery.
        assertThat(now.number("/total")).isEqualTo(120);
        assertThat(now.number("/refunds/0/amount")).isEqualTo(135);
        assertThat(onHand(rice)).isEqualTo(8);
        assertThat(reserved(rice)).isZero();
        assertThat(onHand(tea)).isEqualTo(9);
        assertThat(reserved(tea)).isZero();
    }

    @Test
    void lessCashIsCollectedForAShortOrder() {
        Shopper asha = shopperInNewZone();
        Reply order = order(asha, "COD", goods(100, 9), 3);
        String id = order.text("/id");
        staff(id, "confirm");
        staff(id, "start-picking");
        pack(id, order.text("/items/0/id"), 2);
        assertThat(jdbc.queryForObject("select amount from payments where order_id = ?::uuid", Double.class, id)).isEqualTo(230);
    }

    @Test
    void cancellingAPackedOrderPutsTheGoodsBack() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String id = order(asha, "COD", rice, 2).text("/id");
        staff(id, "confirm");
        staff(id, "start-picking");
        pack(id);
        assertThat(onHand(rice)).isEqualTo(7);
        assertThat(post("/admin/orders/" + id + "/cancel", admin, Map.of("reason", "Customer called")).text("/order/status")).isEqualTo("CANCELLED");
        assertThat(onHand(rice)).isEqualTo(9);
        assertThat(reserved(rice)).isZero();
    }

    @Test
    void aReturnedOrderIsRestockedWhenFit() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        String id = order(asha, "COD", rice, 2).text("/id");
        staff(id, "confirm");
        staff(id, "start-picking");
        pack(id);
        staff(id, "ready");
        deliveryStatus(id, "OUT_FOR_DELIVERY");
        assertThat(post("/admin/orders/" + id + "/cancel", admin, Map.of("reason", "Late")).code()).isEqualTo("WRONG_ORDER_STATUS");
        deliveryStatus(id, "DELIVERY_FAILED");
        Reply returned = post("/admin/orders/" + id + "/delivery-status", admin, Map.of("status", "RETURNED", "note", "Nobody home", "restock", true));
        assertThat(returned.text("/order/status")).isEqualTo("RETURNED");
        assertThat(onHand(rice)).isEqualTo(9);
        assertThat(get("/admin/orders/" + id, admin).number("/refundable")).isZero();
    }

    @Test
    void handlesReportsOfDamagedProducts() {
        Shopper asha = shopperInNewZone();
        Reply order = order(asha, "UPI", goods(100, 9), 3);
        String id = order.text("/id");
        String item = order.text("/items/0/id");
        pay(asha, id);
        assertThat(report(asha, id, item, 1).code()).isEqualTo("REPORT_CLOSED");
        deliver(id);

        Reply reported = report(asha, id, item, 2);
        assertThat(reported.status()).as(reported.body().toString()).isEqualTo(201);
        assertThat(reported.text("/issues/0/status")).isEqualTo("OPEN");
        assertThat(reported.body().at("/issues/0").hasNonNull("photo")).isTrue();
        assertThat(report(asha, id, item, 2).code()).isEqualTo("ALREADY_REPORTED");
        String second = report(asha, id, item, 1).text("/issues/1/id");
        String first = reported.text("/issues/0/id");

        assertThat(get("/admin/order-issues?status=OPEN", admin).body().toString()).contains(first, second);
        assertThat(post("/admin/order-issues/" + first + "/approve", admin, Map.of()).number("/worth")).isEqualTo(200);
        assertThat(post("/admin/order-issues/" + first + "/reject", admin, Map.of("resolution", "x")).code()).isEqualTo("ALREADY_RESOLVED");
        assertThat(post("/admin/order-issues/" + second + "/reject", admin, Map.of("resolution", "The photo shows a whole pack")).status()).isEqualTo(200);
        refunds.processDue();
        Reply after = refresh(asha, id);
        assertThat(after.number("/refunds/0/amount")).isEqualTo(200);
        assertThat(after.text("/issues/1/resolution")).contains("whole pack");
        assertThat(after.text("/paymentStatus")).isEqualTo("PARTIALLY_REFUNDED");
    }

    private Reply report(Shopper shopper, String orderId, String itemId, int quantity) {
        return upload(HttpMethod.POST, "/orders/" + orderId + "/issues", shopper.token(), picture(), "report",
                Map.of("problems", List.of(Map.of("itemId", itemId, "type", "DAMAGED", "quantity", quantity, "description", "Torn"))));
    }

    private static byte[] picture() {
        try {
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void cashRefundsAreMarkedByHand() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "COD", goods(200, 9), 1).text("/id");
        deliver(id);
        String refund = post("/admin/orders/" + id + "/refunds", admin, Map.of("amount", 50, "reason", "Broken seal")).text("/refund/id");
        refunds.processDue();
        assertThat(refresh(asha, id).text("/refunds/0/status")).isEqualTo("REQUESTED");
        assertThat(post("/admin/refunds/" + refund + "/paid", admin, Map.of("reference", "Cash at the door")).text("/refund/status")).isEqualTo("COMPLETED");
        assertThat(refresh(asha, id).text("/paymentStatus")).isEqualTo("PARTIALLY_REFUNDED");
    }

    @Test
    void staffFindOrders() {
        Shopper asha = shopperInNewZone();
        String rice = goods(200, 9);
        Reply cash = order(asha, "COD", rice, 1);
        String id = cash.text("/id");
        String upi = order(asha, "UPI", rice, 1).text("/id");
        String number = cash.text("/orderNumber");
        assertThat(found("search=" + number.toLowerCase())).containsExactly(id);
        assertThat(found("status=ORDER_PLACED,ORDER_CONFIRMED&paymentMethod=COD&size=100")).contains(id).doesNotContain(upi);
        assertThat(found("status=DELIVERED&search=" + number)).isEmpty();
        assertThat(found("paymentStatus=PENDING&size=100")).contains(id, upi);
        assertThat(found("to=2020-01-01")).isEmpty();
        assertThat(found("search=%25")).isEmpty();

        Reply detail = get("/admin/orders/" + id, admin);
        assertThat(detail.text("/customerPhone")).startsWith("+9198");
        assertThat(detail.body().get("nextStatuses").toString()).isEqualTo("[\"ORDER_CONFIRMED\",\"CANCELLED\"]");
    }

    private List<String> found(String query) {
        return get("/admin/orders?" + query, admin).body().get("items").valueStream().map(row -> row.at("/order/id").asString()).toList();
    }

    @Test
    void packersPackButDoNotManage() {
        Shopper asha = shopperInNewZone();
        String id = order(asha, "COD", goods(200, 9), 1).text("/id");
        String packer = signInStaff("PACKING_STAFF").text("/accessToken");
        assertThat(post("/admin/orders/" + id + "/confirm", packer, null).status()).isEqualTo(403);
        staff(id, "confirm");
        Reply started = post("/admin/orders/" + id + "/start-picking", packer, null);
        assertThat(started.text("/packedBy")).isEqualTo("Test PACKING_STAFF");
        assertThat(post("/admin/orders/" + id + "/delivery-status", packer, Map.of("status", "DELIVERED")).status()).isEqualTo(403);
    }
}
