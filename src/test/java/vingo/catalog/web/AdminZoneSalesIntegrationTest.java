package vingo.catalog.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vingo.search.SearchService;
import vingo.shared.security.Role;
import vingo.support.CatalogFixture.EventSpec;
import vingo.support.CatalogFixture.Window;
import vingo.support.IntegrationTest;

class AdminZoneSalesIntegrationTest extends IntegrationTest {

    private static final String SALES_PATH = "/api/v1/admin/events/{id}/zones/sales";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private SearchService searchService;

    private String adminToken;

    @BeforeEach
    void prepare() {
        clock.set(Instant.parse("2026-11-12T09:00:00Z"));
        adminToken = tokenFor(Role.ADMIN);
    }

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @Test
    void updateZoneSales_togglesUnpricedZonesInDraft_andIsolatesSharedLayoutAcrossEvents() {
        var template = catalog.event(EventSpec.defaults().withCity("HN").withStatus("DRAFT"));

        UUID eventA = createDraftWithLayout("Concert A", template.layoutId());
        UUID eventB = createDraftWithLayout("Concert B", template.layoutId());

        // Tắt bán một khu chưa gán hạng vé ở sự kiện A: lưu được với ticket_type_id = NULL.
        patchSales(eventA, List.of(template.seatedZoneId()), false)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.disabled_zone_ids.length()").isEqualTo(1)
                .jsonPath("$.disabled_zone_ids[0]").isEqualTo(template.seatedZoneId().toString())
                .jsonPath("$.zone_prices.length()").isEqualTo(0)
                .jsonPath("$.sku_count").isEqualTo(0);

        // Sự kiện B dùng chung layout không bị ảnh hưởng.
        getAdminEvent(eventB)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.disabled_zone_ids.length()").isEqualTo(0);

        // Bật bán lại khu chưa có giá ở sự kiện A: xóa dòng tạm và danh sách tắt bán rỗng.
        patchSales(eventA, List.of(template.seatedZoneId()), true)
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.disabled_zone_ids.length()").isEqualTo(0)
                .jsonPath("$.zone_prices.length()").isEqualTo(0);

        assertThat(eventZoneCount(eventA)).isZero();
    }

    @Test
    void updateZoneSales_batchTogglesSeatedAndStandingZones_preservesSkusInventoryAndSavedPrice_andPutZonePricesRetainsOmittedDisabledZone() {
        var event = catalog.event(EventSpec.defaults().withCity("HN").withStatus("DRAFT"));
        var showtime = catalog.showtime(event, Window.notOpenYet());

        // Gán giá kèm display_name cho cả khu ngồi và khu đứng.
        putZonePrices(event.id(), List.of(
                Map.of(
                        "zone_id", event.seatedZoneId(),
                        "price_tier_id", event.vipPriceTierId(),
                        "display_name", "Khán đài VIP"
                ),
                Map.of(
                        "zone_id", event.standingZoneId(),
                        "price_tier_id", event.gaPriceTierId(),
                        "display_name", "Sân đứng Fanzone"
                )
        )).expectStatus().isOk();

        List<UUID> skusBefore = skuIds(event.id());
        long seatInventoryBefore = seatInventoryCount(showtime.id());
        int standingCapBefore = standingCapacity(showtime.id(), event.standingZoneId());
        assertThat(skusBefore).hasSize(11);
        assertThat(seatInventoryBefore).isEqualTo(10);
        assertThat(standingCapBefore).isEqualTo(5);

        // Tắt bán theo lô cả khu ngồi và khu đứng: giữ nguyên SKU và tồn kho.
        JsonNode afterDisable = json(patchSales(event.id(),
                List.of(event.seatedZoneId(), event.standingZoneId()), false)
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());

        assertThat(uuidList(afterDisable.path("disabled_zone_ids")))
                .containsExactlyInAnyOrder(event.seatedZoneId(), event.standingZoneId());
        assertThat(skuIds(event.id())).containsExactlyElementsOf(skusBefore);
        assertThat(seatInventoryCount(showtime.id())).isEqualTo(seatInventoryBefore);
        assertThat(standingCapacity(showtime.id(), event.standingZoneId())).isEqualTo(standingCapBefore);

        // Bật bán lại khu ngồi: tự động dùng lại cấu hình hạng giá và display_name đã lưu.
        JsonNode afterReenableSeated = json(patchSales(event.id(), List.of(event.seatedZoneId()), true)
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());

        assertThat(uuidList(afterReenableSeated.path("disabled_zone_ids")))
                .containsExactly(event.standingZoneId());
        assertThat(skuIds(event.id())).containsExactlyElementsOf(skusBefore);

        // Lưu lại danh sách giá mới mà bỏ qua khu đứng đang tắt bán:
        // khu đứng vẫn giữ trạng thái tắt bán, hạng giá, display_name và SKU đã lưu.
        putZonePrices(event.id(), List.of(
                Map.of(
                        "zone_id", event.seatedZoneId(),
                        "price_tier_id", event.vipPriceTierId(),
                        "display_name", "Khán đài VIP Mới"
                )
        )).expectStatus().isOk();

        JsonNode detailAfterPut = json(getAdminEvent(event.id())
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        assertThat(uuidList(detailAfterPut.path("disabled_zone_ids")))
                .containsExactly(event.standingZoneId());
        assertThat(detailAfterPut.path("zone_prices")).hasSize(2);
        assertThat(skuIds(event.id())).containsExactlyElementsOf(skusBefore);

        // Bật bán lại khu đứng sau khi đã lưu danh sách giá mới: dùng lại ngay hạng GA và Sân đứng Fanzone.
        JsonNode finalDetail = json(patchSales(event.id(), List.of(event.standingZoneId()), true)
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        assertThat(uuidList(finalDetail.path("disabled_zone_ids"))).isEmpty();
        assertThat(finalDetail.path("zone_prices").toString()).contains("Sân đứng Fanzone");
    }

    @Test
    void updateZoneSales_rejectsInvalidBatchDuplicateForeignZoneMissingLayoutAuthAndNonDraftEvents() {
        var draft = catalog.event(EventSpec.defaults().withCity("HN").withStatus("DRAFT"));
        var other = catalog.event(EventSpec.defaults().withCity("DN").withStatus("DRAFT"));

        // Thiếu quyền: 401 và 403.
        client.patch().uri(SALES_PATH, draft.id())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("zone_ids", List.of(draft.seatedZoneId()), "sales_enabled", false))
                .exchange()
                .expectStatus().isUnauthorized();

        client.patch().uri(SALES_PATH, draft.id())
                .headers(h -> h.setBearerAuth(tokenFor(Role.BUYER)))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("zone_ids", List.of(draft.seatedZoneId()), "sales_enabled", false))
                .exchange()
                .expectStatus().isForbidden();

        // Sự kiện không tồn tại: 404.
        patchSales(UUID.randomUUID(), List.of(draft.seatedZoneId()), false)
                .expectStatus().isNotFound()
                .expectBody().jsonPath("$.code").isEqualTo("NOT_FOUND");

        // Sự kiện chưa chọn layout: 400.
        UUID noLayoutDraft = jdbc.sql("""
                INSERT INTO event (title, category, status)
                VALUES ('No layout', 'CONCERT', 'DRAFT') RETURNING id
                """).query(UUID.class).single();
        patchSales(noLayoutDraft, List.of(draft.seatedZoneId()), false)
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.code").isEqualTo("VALIDATION_ERROR");

        // Danh sách trùng khu: từ chối toàn bộ lô, không ghi dòng nào.
        patchSales(draft.id(), List.of(draft.seatedZoneId(), draft.seatedZoneId()), false)
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.code").isEqualTo("VALIDATION_ERROR");
        assertThat(disabledZoneIdsInDb(draft.id())).isEmpty();

        // Gửi khu ngoài layout cùng một khu hợp lệ: từ chối cả lô, không ghi một phần.
        patchSales(draft.id(), List.of(draft.seatedZoneId(), other.seatedZoneId()), false)
                .expectStatus().isBadRequest()
                .expectBody().jsonPath("$.code").isEqualTo("VALIDATION_ERROR");
        assertThat(disabledZoneIdsInDb(draft.id())).isEmpty();

        // Sự kiện PUBLISHED hoặc CANCELLED: 409 EVENT_LOCKED.
        for (String lockedStatus : List.of("PUBLISHED", "CANCELLED")) {
            var locked = catalog.event(EventSpec.defaults().withCity("HN").withStatus(lockedStatus));
            patchSales(locked.id(), List.of(locked.seatedZoneId()), false)
                    .expectStatus().isEqualTo(409)
                    .expectBody().jsonPath("$.code").isEqualTo("EVENT_LOCKED");
        }
    }

    @Test
    void publishAndPublicChannels_enforceZoneSalesRules_excludeDisabledZones_andBlockHolds() {
        String uniqueTitle = "ZoneSalesE2E-" + UUID.randomUUID();
        var event = catalog.event(EventSpec.defaults()
                .withTitle(uniqueTitle)
                .withCity("HN")
                .withStatus("DRAFT"));
        var showtime = catalog.showtime(event, Window.notOpenYet());

        // Thêm một khu ngồi thứ hai giá rẻ (100.000đ) để kiểm tra tắt khu ngồi lẫn khu đứng.
        UUID cheapSeatedZoneId = jdbc.sql("""
                INSERT INTO zone (seat_map_id, code, name, kind, capacity)
                VALUES (:layout, 'C', 'Khu C', 'SEATED', NULL) RETURNING id
                """).param("layout", event.layoutId()).query(UUID.class).single();
        UUID cheapSeat1 = jdbc.sql("""
                INSERT INTO seat (zone_id, seat_map_id, zone_kind, row_label, number)
                VALUES (:zone, :layout, 'SEATED', 'C', 1) RETURNING id
                """).param("zone", cheapSeatedZoneId).param("layout", event.layoutId()).query(UUID.class).single();
        UUID cheapSeat2 = jdbc.sql("""
                INSERT INTO seat (zone_id, seat_map_id, zone_kind, row_label, number)
                VALUES (:zone, :layout, 'SEATED', 'C', 2) RETURNING id
                """).param("zone", cheapSeatedZoneId).param("layout", event.layoutId()).query(UUID.class).single();
        jdbc.sql("""
                INSERT INTO seat_inventory (showtime_id, seat_map_id, seat_id, zone_id, status)
                VALUES (:st, :layout, :s1, :zone, 'AVAILABLE'),
                       (:st, :layout, :s2, :zone, 'AVAILABLE')
                """)
                .param("st", showtime.id())
                .param("layout", event.layoutId())
                .param("s1", cheapSeat1)
                .param("s2", cheapSeat2)
                .param("zone", cheapSeatedZoneId)
                .update();

        putPriceTiers(event.id(), List.of(
                Map.of("id", event.vipPriceTierId(), "name", "VIP", "price", 500_000),
                Map.of("id", event.gaPriceTierId(), "name", "GA", "price", 200_000),
                Map.of("name", "Eco", "price", 100_000)
        )).expectStatus().isOk();
        UUID ecoTierId = jdbc.sql("SELECT id FROM ticket_type WHERE event_id = :e AND name = 'Eco'")
                .param("e", event.id()).query(UUID.class).single();

        // 1. Tắt toàn bộ cả 3 khu → công bố bị từ chối với 422 EVENT_INCOMPLETE.
        patchSales(event.id(), List.of(event.seatedZoneId(), event.standingZoneId(), cheapSeatedZoneId), false)
                .expectStatus().isOk();
        publish(event.id())
                .expectStatus().isEqualTo(422)
                .expectBody().jsonPath("$.code").isEqualTo("EVENT_INCOMPLETE");

        // 2. Bật khu C nhưng chưa gán giá cho khu C → công bố vẫn bị từ chối với 422 EVENT_INCOMPLETE.
        patchSales(event.id(), List.of(cheapSeatedZoneId), true).expectStatus().isOk();
        publish(event.id())
                .expectStatus().isEqualTo(422)
                .expectBody().jsonPath("$.code").isEqualTo("EVENT_INCOMPLETE");

        // 3. Gán giá cho khu C (100k), rồi tắt khu C và khu đứng GA (200k), chỉ bật khu VIP (500k) → công bố thành công!
        //    Đồng thời kiểm thử công bố khi có khu tắt chưa gán giá trên một sự kiện khác.
        var unpricedOffEvent = catalog.event(EventSpec.defaults().withCity("HN").withStatus("DRAFT"));
        catalog.showtime(unpricedOffEvent, Window.notOpenYet());
        jdbc.sql("DELETE FROM event_zone WHERE event_id = :e AND zone_id = :z")
                .param("e", unpricedOffEvent.id()).param("z", unpricedOffEvent.standingZoneId()).update();
        patchSales(unpricedOffEvent.id(), List.of(unpricedOffEvent.standingZoneId()), false).expectStatus().isOk();
        publish(unpricedOffEvent.id()).expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("PUBLISHED");

        putZonePrices(event.id(), List.of(
                Map.of("zone_id", event.seatedZoneId(), "price_tier_id", event.vipPriceTierId()),
                Map.of("zone_id", event.standingZoneId(), "price_tier_id", event.gaPriceTierId()),
                Map.of("zone_id", cheapSeatedZoneId, "price_tier_id", ecoTierId)
        )).expectStatus().isOk();
        patchSales(event.id(), List.of(event.seatedZoneId()), true).expectStatus().isOk();
        patchSales(event.id(), List.of(event.standingZoneId(), cheapSeatedZoneId), false).expectStatus().isOk();

        publish(event.id()).expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("PUBLISHED");

        // Chuyển đồng hồ sang thời điểm mở bán (Window.notOpenYet mở sau 1 ngày).
        clock.set(Instant.parse("2026-11-13T10:00:00Z"));

        // 4. Tìm kiếm công khai: price_from = 500.000 (bỏ qua khu tắt 100k và 200k).
        JsonNode searchBody = json(client.get()
                .uri(uri -> uri.path("/api/v1/events").queryParam("q", uniqueTitle).build())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        String eventId = event.id().toString();
        assertThat(searchBody.path("data"))
                .filteredOn(hit -> eventId.equals(hit.path("id").asText()))
                .singleElement()
                .satisfies(hit -> assertThat(hit.path("price_from").asLong()).isEqualTo(500_000L));

        JsonNode filteredOut = json(client.get()
                .uri(uri -> uri.path("/api/v1/events")
                        .queryParam("q", uniqueTitle)
                        .queryParam("price_max", 300_000)
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        // Tìm gần đúng có thể trả sự kiện khác; bộ lọc phải loại đúng sự kiện đang kiểm tra.
        assertThat(filteredOut.path("data")).noneMatch(hit -> eventId.equals(hit.path("id").asText()));

        // 5. Tình trạng chỗ (availability): chỉ trả khu VIP đang bật bán.
        JsonNode availability = json(client.get()
                .uri("/api/v1/showtimes/{id}/availability", showtime.id())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        assertThat(availability.path("zones")).hasSize(1);
        assertThat(availability.path("zones").get(0).path("zone_id").asString())
                .isEqualTo(event.seatedZoneId().toString());

        // 6. Sơ đồ ghế (seatmap): ẩn khu đã tắt; lọc trực tiếp theo zone_id đã tắt trả 404.
        JsonNode seatmap = json(client.get()
                .uri("/api/v1/showtimes/{id}/seatmap", showtime.id())
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).returnResult().getResponseBody());
        assertThat(seatmap.path("zones")).hasSize(1);
        assertThat(seatmap.path("zones").get(0).path("zone_id").asString())
                .isEqualTo(event.seatedZoneId().toString());

        client.get()
                .uri(uri -> uri.path("/api/v1/showtimes/{id}/seatmap")
                        .queryParam("zone_id", cheapSeatedZoneId)
                        .build(showtime.id()))
                .exchange()
                .expectStatus().isNotFound();

        // 7. Gợi ý ghế (seat-suggestions HTTP và SearchService nội bộ): loại khu đã tắt.
        client.get()
                .uri(uri -> uri.path("/api/v1/showtimes/{id}/seat-suggestions")
                        .queryParam("zone_id", cheapSeatedZoneId)
                        .queryParam("quantity", 2)
                        .build(showtime.id()))
                .exchange()
                .expectStatus().isNotFound();
        assertThat(searchService.suggestSeats(showtime.id(), cheapSeatedZoneId, 2)).isEmpty();

        // 8. Chặn giữ chỗ bằng ID cũ cho cả khu ngồi đã tắt và khu đứng đã tắt (409 SHOWTIME_NOT_ON_SALE).
        String buyerToken = tokenFor(Role.BUYER);
        client.post().uri("/api/v1/showtimes/{id}/holds", showtime.id())
                .headers(h -> {
                    h.setBearerAuth(buyerToken);
                    h.add("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("seat_ids", List.of(cheapSeat1)))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("SHOWTIME_NOT_ON_SALE");

        client.post().uri("/api/v1/showtimes/{id}/holds", showtime.id())
                .headers(h -> {
                    h.setBearerAuth(buyerToken);
                    h.add("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("zone_id", event.standingZoneId(), "quantity", 1))
                .exchange()
                .expectStatus().isEqualTo(409)
                .expectBody().jsonPath("$.code").isEqualTo("SHOWTIME_NOT_ON_SALE");

        // Khu đang bật bán vẫn giữ ghế bình thường và đơn nhận price_from = 500.000.
        JsonNode order = json(client.post().uri("/api/v1/showtimes/{id}/holds", showtime.id())
                .headers(h -> {
                    h.setBearerAuth(buyerToken);
                    h.add("Idempotency-Key", UUID.randomUUID().toString());
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("seat_ids", List.of(event.seat(1))))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(String.class).returnResult().getResponseBody());
        assertThat(order.path("event").path("price_from").asLong()).isEqualTo(500_000L);
    }

    private UUID createDraftWithLayout(String title, UUID layoutId) {
        String created = client.post().uri("/api/v1/admin/events")
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("title", title, "category", "CONCERT"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(String.class).returnResult().getResponseBody();
        UUID eventId = UUID.fromString(json(created).path("id").asString());

        client.patch().uri("/api/v1/admin/events/{id}", eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("seat_layout_id", layoutId))
                .exchange()
                .expectStatus().isOk();
        return eventId;
    }

    private RestTestClient.ResponseSpec patchSales(UUID eventId, List<UUID> zoneIds, boolean salesEnabled) {
        return client.patch().uri(SALES_PATH, eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("zone_ids", zoneIds, "sales_enabled", salesEnabled))
                .exchange();
    }

    private RestTestClient.ResponseSpec getAdminEvent(UUID eventId) {
        return client.get().uri("/api/v1/admin/events/{id}", eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .exchange();
    }

    private RestTestClient.ResponseSpec putPriceTiers(UUID eventId, Object body) {
        return client.put().uri("/api/v1/admin/events/{id}/price-tiers", eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange();
    }

    private RestTestClient.ResponseSpec putZonePrices(UUID eventId, Object body) {
        return client.put().uri("/api/v1/admin/events/{id}/zone-prices", eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange();
    }

    private RestTestClient.ResponseSpec publish(UUID eventId) {
        return client.post().uri("/api/v1/admin/events/{id}/publish", eventId)
                .headers(h -> h.setBearerAuth(adminToken))
                .exchange();
    }

    private static JsonNode json(String raw) {
        return JSON.readTree(raw);
    }

    private static List<UUID> uuidList(JsonNode arrayNode) {
        java.util.ArrayList<UUID> result = new java.util.ArrayList<>();
        for (JsonNode item : arrayNode) {
            result.add(UUID.fromString(item.asString()));
        }
        return List.copyOf(result);
    }

    private List<UUID> skuIds(UUID eventId) {
        return jdbc.sql("SELECT id FROM sku WHERE event_id = :e ORDER BY id")
                .param("e", eventId).query(UUID.class).list();
    }

    private List<UUID> disabledZoneIdsInDb(UUID eventId) {
        return jdbc.sql("SELECT zone_id FROM event_zone WHERE event_id = :e AND sales_enabled = false ORDER BY zone_id")
                .param("e", eventId).query(UUID.class).list();
    }

    private int eventZoneCount(UUID eventId) {
        return jdbc.sql("SELECT count(*) FROM event_zone WHERE event_id = :e")
                .param("e", eventId).query(Integer.class).single();
    }

    private long seatInventoryCount(UUID showtimeId) {
        return jdbc.sql("SELECT count(*) FROM seat_inventory WHERE showtime_id = :s")
                .param("s", showtimeId).query(Long.class).single();
    }

    private int standingCapacity(UUID showtimeId, UUID zoneId) {
        return jdbc.sql("SELECT capacity FROM standing_inventory WHERE showtime_id = :s AND zone_id = :z")
                .param("s", showtimeId).param("z", zoneId).query(Integer.class).single();
    }
}
