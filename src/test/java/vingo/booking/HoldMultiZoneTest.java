package vingo.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static vingo.support.CatalogFixture.GA_PRICE;
import static vingo.support.CatalogFixture.VIP_PRICE;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import vingo.support.CatalogFixture.EventSpec;
import vingo.support.CatalogFixture.Showtime;
import vingo.support.CatalogFixture.Window;

/** Một đơn gồm nhiều khu: ghế của nhiều khu ngồi, nhiều khu đứng, hoặc trộn ngồi với đứng (tất cả hoặc không gì). */
class HoldMultiZoneTest extends BookingTestSupport {

    private Showtime showtime;
    private UUID buyer;
    private String token;

    @BeforeEach
    void createBuyerAndShowtime() {
        showtime = catalog.showtime(catalog.eventWithTwoSeatedZones(), Window.onSale());
        buyer = catalog.buyer();
        token = buyerToken(buyer);
    }

    private String mixed(UUID[] seatIds, UUID zoneId, int quantity) {
        String seatList = java.util.Arrays.stream(seatIds).map(id -> "\"" + id + "\"")
                .collect(java.util.stream.Collectors.joining(","));
        return "{\"seat_ids\":[%s],\"standing\":[{\"zone_id\":\"%s\",\"quantity\":%d}]}"
                .formatted(seatList, zoneId, quantity);
    }

    private int orderSeatCount(UUID orderId) {
        return jdbc.sql("SELECT count(*) FROM order_seat WHERE order_id = :id")
                .param("id", orderId).query(Integer.class).single();
    }

    private int standingHeld(UUID zoneId) {
        return jdbc.sql("SELECT held FROM standing_inventory WHERE showtime_id = :showtime AND zone_id = :zone")
                .param("showtime", showtime.id()).param("zone", zoneId).query(Integer.class).single();
    }

    @Test
    void holdSeats_holdsSeatsOfTwoSeatedZones_inOneOrder() {
        var event = showtime.event();
        // seat(1) thuộc khu A, seat(5) thuộc khu B.
        String json = holdOk(token, showtime.id(), seats(event.seat(1), event.seat(5)));
        UUID id = orderId(json);

        assertThat(number(json, "$.total_amount")).isEqualTo(2 * VIP_PRICE);
        assertThat(orderSeatCount(id)).isEqualTo(2);
        assertThat(seatState(showtime.id(), event.seat(1)).orderId()).isEqualTo(id);
        assertThat(seatState(showtime.id(), event.seat(5)).orderId()).isEqualTo(id);
    }

    @Test
    void holdSeats_holdsSeatsAndStandingTogether_inOneOrder() {
        var event = showtime.event();
        String json = holdOk(token, showtime.id(), mixed(new UUID[]{event.seat(1), event.seat(2)},
                event.standingZoneId(), 3));
        UUID id = orderId(json);

        assertThat(number(json, "$.total_amount")).isEqualTo(2 * VIP_PRICE + 3 * GA_PRICE);
        assertThat(orderSeatCount(id)).isEqualTo(2);
        assertThat(held(showtime)).isEqualTo(3);
        assertThat(seatState(showtime.id(), event.seat(1)).status()).isEqualTo("HELD");
        assertThat(seatState(showtime.id(), event.seat(2)).status()).isEqualTo("HELD");
        assertThat(pendingCount(showtime.id())).isEqualTo(1);
    }

    @Test
    void holdSeats_holdsTwoStandingZones_inOneOrder() {
        UUID zoneB = catalog.addStandingZone(showtime, 5);
        UUID zoneA = showtime.event().standingZoneId();
        String body = "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":2},{\"zone_id\":\"%s\",\"quantity\":1}]}"
                .formatted(zoneA, zoneB);

        String json = holdOk(token, showtime.id(), body);

        assertThat(number(json, "$.total_amount")).isEqualTo(3 * GA_PRICE);
        assertThat(standingHeld(zoneA)).isEqualTo(2);
        assertThat(standingHeld(zoneB)).isEqualTo(1);
        assertThat(pendingCount(showtime.id())).isEqualTo(1);
    }

    @Test
    void holdSeats_treatsStandingListWithOneZone_likeLegacyForm() {
        UUID zone = showtime.event().standingZoneId();
        String json = holdOk(token, showtime.id(),
                "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":4}]}".formatted(zone));

        assertThat(number(json, "$.total_amount")).isEqualTo(4 * GA_PRICE);
        assertThat(held(showtime)).isEqualTo(4);
    }

    @Test
    void holdSeats_rollsBackSeats_whenStandingZoneIsFull() {
        var event = showtime.event();
        catalog.setZoneStock(showtime.id(), event.standingZoneId(), 5, 0); // dung lượng mặc định của khu đứng là 5

        problem(hold(token, showtime.id(), mixed(new UUID[]{event.seat(1)}, event.standingZoneId(), 1)),
                409, "NOT_ENOUGH_STOCK");

        assertAvailable(showtime, event.seat(1));
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_rollsBackStanding_whenSeatIsTaken() {
        var event = showtime.event();
        holdOk(buyerToken(catalog.buyer()), showtime.id(), seats(event.seat(1)));

        problem(hold(token, showtime.id(), mixed(new UUID[]{event.seat(1)}, event.standingZoneId(), 2)),
                409, "SEAT_TAKEN");

        assertThat(held(showtime)).isZero();
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_rollsBackFirstStandingZone_whenSecondStandingZoneIsFull() {
        UUID zoneB = catalog.addStandingZone(showtime, 1);
        UUID zoneA = showtime.event().standingZoneId();
        String body = "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":2},{\"zone_id\":\"%s\",\"quantity\":5}]}"
                .formatted(zoneA, zoneB);

        problem(hold(token, showtime.id(), body), 409, "NOT_ENOUGH_STOCK");

        assertThat(standingHeld(zoneA)).isZero();
        assertThat(standingHeld(zoneB)).isZero();
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns422_whenTotalOfAllLinesExceedsMaxTickets() {
        var limited = catalog.event(EventSpec.defaults().withMaxTicketsPerOrder(3));
        var limitedShowtime = catalog.showtime(limited, Window.onSale());

        // 2 ghế + 2 chỗ đứng = 4 vé, mỗi dòng riêng lẻ đều nằm trong giới hạn 3.
        problem(hold(token, limitedShowtime.id(),
                mixed(new UUID[]{limited.seat(1), limited.seat(2)}, limited.standingZoneId(), 2)),
                422, "MAX_TICKETS_EXCEEDED");

        assertAvailable(limitedShowtime, limited.seat(1), limited.seat(2));
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns400_whenStandingHasDuplicateZone() {
        UUID zone = showtime.event().standingZoneId();
        String body = "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":1},{\"zone_id\":\"%s\",\"quantity\":1}]}"
                .formatted(zone, zone);

        problem(hold(token, showtime.id(), body), 400, "VALIDATION_ERROR");
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns400_whenLegacyFormIsMixedWithStandingList() {
        UUID zone = showtime.event().standingZoneId();
        String body = "{\"zone_id\":\"%s\",\"quantity\":1,\"standing\":[{\"zone_id\":\"%s\",\"quantity\":1}]}"
                .formatted(zone, zone);

        problem(hold(token, showtime.id(), body), 400, "VALIDATION_ERROR");
    }

    @Test
    void holdSeats_returns400_whenStandingListIsEmptyAndThereAreNoSeats() {
        problem(hold(token, showtime.id(), "{\"standing\":[]}"), 400, "VALIDATION_ERROR");
    }

    @Test
    void holdSeats_returns400_whenStandingLineQuantityIsZero() {
        UUID zone = showtime.event().standingZoneId();
        problem(hold(token, showtime.id(),
                "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":0}]}".formatted(zone)), 400, "VALIDATION_ERROR");
    }

    @Test
    void holdSeats_returns400_whenStandingZoneIsSeatedZone() {
        problem(hold(token, showtime.id(),
                "{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":1}]}".formatted(showtime.event().seatedZoneId())),
                400, "VALIDATION_ERROR");
    }

    @Test
    void holdSeats_returnsSameOrder_whenSameKeyAndSameMixedBody() {
        var event = showtime.event();
        String key = UUID.randomUUID().toString();
        String body = mixed(new UUID[]{event.seat(1)}, event.standingZoneId(), 2);

        UUID first = orderId(holdOk(token, showtime.id(), key, body));
        UUID second = orderId(holdOk(token, showtime.id(), key, body));

        assertThat(second).isEqualTo(first);
        assertThat(held(showtime)).isEqualTo(2);
    }

    @Test
    void cancel_releasesSeatsAndEveryStandingZone_ofMixedOrder() {
        var event = showtime.event();
        UUID zoneB = catalog.addStandingZone(showtime, 5);
        String body = "{\"seat_ids\":[\"%s\"],\"standing\":[{\"zone_id\":\"%s\",\"quantity\":2},{\"zone_id\":\"%s\",\"quantity\":1}]}"
                .formatted(event.seat(1), event.standingZoneId(), zoneB);
        UUID id = orderId(holdOk(token, showtime.id(), body));

        body(cancel(token, id), 200);

        assertAvailable(showtime, event.seat(1));
        assertThat(held(showtime)).isZero();
        assertThat(standingHeld(zoneB)).isZero();
    }
}
