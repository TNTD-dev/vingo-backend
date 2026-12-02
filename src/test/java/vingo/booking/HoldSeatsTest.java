package vingo.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static vingo.support.CatalogFixture.GA_PRICE;
import static vingo.support.CatalogFixture.VIP_PRICE;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import vingo.support.CatalogFixture.EventSpec;
import vingo.support.CatalogFixture.Showtime;
import vingo.support.CatalogFixture.Window;

class HoldSeatsTest extends BookingTestSupport {

    private Showtime showtime;
    private UUID buyer;
    private String token;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @BeforeEach
    void createBuyerAndShowtime() {
        showtime = catalog.onSaleShowtime();
        buyer = catalog.buyer();
        token = buyerToken(buyer);
    }

    @Test
    void holdSeats_returns201_withPendingOrderPricesAndTenMinuteExpiry() {
        var event = showtime.event();
        var expectedExpiry = catalog.now().plusMinutes(10);
        String json = holdOk(token, showtime.id(), seats(event.seat(1), event.seat(2)));
        UUID id = orderId(json);
        var expiresAt = OffsetDateTime.parse(text(json, "$.expires_at"));

        assertThat(text(json, "$.status")).isEqualTo("PENDING");
        assertThat(text(json, "$.code")).hasSize(6);
        assertThat(text(json, "$.currency")).isEqualTo("VND");
        assertThat(number(json, "$.total_amount")).isEqualTo(2 * VIP_PRICE);
        assertThat(strings(json, "$.items[*].seat_id"))
                .containsExactlyInAnyOrder(event.seat(1).toString(), event.seat(2).toString());
        assertThat(strings(json, "$.items[*].tier")).containsExactly("VIP", "VIP");
        assertThat(number(json, "$.items[0].unit_price")).isEqualTo(VIP_PRICE);
        assertThat(number(json, "$.items[1].unit_price")).isEqualTo(VIP_PRICE);
        assertThat(text(json, "$.showtime.id")).isEqualTo(showtime.id().toString());
        assertThat(text(json, "$.event.id")).isEqualTo(event.id().toString());
        assertNear(expiresAt, expectedExpiry);
        assertThat(orderStatus(id)).isEqualTo("PENDING");
        for (UUID seat : new UUID[]{event.seat(1), event.seat(2)}) {
            var state = seatState(showtime.id(), seat);
            assertThat(state.status()).isEqualTo("HELD");
            assertThat(state.orderId()).isEqualTo(id);
            assertNear(state.heldUntil(), expiresAt);
        }
        assertAvailable(showtime, event.seats().subList(2, 10).toArray(UUID[]::new));
    }

    @Test
    void holdSeats_recordsInitialHistoryAndExactlyOneHeldEvent() {
        UUID id = orderId(holdOk(token, showtime.id(), seats(showtime.event().seat(1))));

        assertThat(historyCount(id, null, "PENDING")).isEqualTo(1);
        assertThat(eventCount(buyer, id, "order.held")).isEqualTo(1);
    }

    @Test
    void holdSeats_returns201_whenAnotherBuyersHeldSeatHasExpired() {
        UUID seat = showtime.event().seat(1);
        var past = catalog.now().minusMinutes(1);
        UUID old = catalog.order(catalog.buyer(), showtime.id(), "PENDING", past);
        catalog.setSeat(showtime.id(), seat, "HELD", old, past);

        UUID id = orderId(holdOk(token, showtime.id(), seats(seat)));

        assertThat(seatState(showtime.id(), seat).status()).isEqualTo("HELD");
        assertThat(seatState(showtime.id(), seat).orderId()).isEqualTo(id).isNotEqualTo(old);
    }

    @Test
    void holdSeats_expiresOwnOverdueOrderAndReleasesItsOtherSeat() {
        UUID old = orderId(holdOk(token, showtime.id(), seats(showtime.event().seat(1))));
        makeOverdue(old);

        UUID fresh = orderId(holdOk(token, showtime.id(), seats(showtime.event().seat(2))));

        assertThat(fresh).isNotEqualTo(old);
        assertThat(orderStatus(old)).isEqualTo("EXPIRED");
        assertThat(historyCount(old, "PENDING", "EXPIRED")).isEqualTo(1);
        assertAvailable(showtime, showtime.event().seat(1));
        assertThat(seatState(showtime.id(), showtime.event().seat(2)).orderId()).isEqualTo(fresh);
        assertThat(orderCount(buyer)).isEqualTo(2);
        assertThat(pendingCount(showtime.id())).isEqualTo(1);
    }

    @Test
    void holdSeats_returns409_whenSeatAlreadyHeld() {
        UUID taken = showtime.event().seat(1);
        occupy(taken, "HELD");

        String json = problem(hold(token, showtime.id(), seats(taken, showtime.event().seat(2))), 409, "SEAT_TAKEN");

        assertThat(strings(json, "$.taken_seat_ids")).containsExactly(taken.toString());
        var suggested = strings(json, "$.suggested_seat_ids");
        assertThat(suggested).hasSize(2).doesNotHaveDuplicates().doesNotContain(taken.toString());
        for (String seat : suggested) {
            UUID id = UUID.fromString(seat);
            assertThat(showtime.event().seats()).contains(id);
            assertAvailable(showtime, id);
        }
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_rollsBackAllSeatsAndOrder_whenOneOfThreeSeatsIsTaken() {
        var event = showtime.event();
        occupy(event.seat(2), "HELD");

        problem(hold(token, showtime.id(), seats(event.seat(1), event.seat(2), event.seat(3))), 409, "SEAT_TAKEN");

        assertAvailable(showtime, event.seat(1), event.seat(3));
        assertThat(orderCount(buyer)).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM realtime_event WHERE user_id = :user")
                .param("user", buyer).query(Integer.class).single()).isZero();
    }

    @Test
    void holdSeats_returns409_whenSeatSold() {
        occupy(showtime.event().seat(1), "SOLD");
        assertSeatTaken(showtime.event().seat(1));
    }

    @Test
    void holdSeats_returns409_whenSeatBlocked() {
        catalog.setSeat(showtime.id(), showtime.event().seat(1), "BLOCKED", null, null);
        assertSeatTaken(showtime.event().seat(1));
    }

    @Test
    void holdSeats_returns201_andIncrementsStandingHeldWithOneQuantityItem() {
        catalog.setZoneStock(showtime.id(), showtime.event().standingZoneId(), 0, 1);

        String json = holdOk(token, showtime.id(), standing(showtime.event().standingZoneId(), 3));

        assertThat(text(json, "$.status")).isEqualTo("PENDING");
        assertThat(number(json, "$.total_amount")).isEqualTo(3 * GA_PRICE);
        assertThat(held(showtime)).isEqualTo(4);
        var items = jdbc.sql("SELECT zone_id, quantity, unit_price FROM order_standing WHERE order_id = :id")
                .param("id", orderId(json)).query().listOfRows();
        assertThat(items).hasSize(1);
        assertThat(((Number) items.getFirst().get("quantity")).intValue()).isEqualTo(3);
        assertThat(((Number) items.getFirst().get("unit_price")).longValue()).isEqualTo(GA_PRICE);
    }

    @Test
    void holdSeats_returns409WithSeatsLeft_whenStandingStockInsufficient() {
        catalog.setZoneStock(showtime.id(), showtime.event().standingZoneId(), 2, 2);

        String json = problem(hold(token, showtime.id(), standing(showtime.event().standingZoneId(), 2)),
                409, "NOT_ENOUGH_STOCK");

        assertThat(number(json, "$.seats_left")).isEqualTo(1);
        assertThat(held(showtime)).isEqualTo(2);
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns409_whenSaleNotOpenYet() { assertNotOnSale(Window.notOpenYet()); }

    @Test
    void holdSeats_returns409_whenSalesClosed() { assertNotOnSale(Window.salesClosed()); }

    @Test
    void holdSeats_returns409_whenShowtimeCancelled() { assertNotOnSale(Window.cancelled()); }

    @Test
    void holdSeats_returns409_whenEventCancelledDespiteOnSaleShowtime() {
        var cancelled = catalog.showtime(catalog.event(EventSpec.defaults().withStatus("CANCELLED")), Window.onSale());

        problem(hold(token, cancelled.id(), seats(cancelled.event().seat(1))), 409, "SHOWTIME_NOT_ON_SALE");

        assertAvailable(cancelled, cancelled.event().seats().toArray(UUID[]::new));
        assertThat(held(cancelled)).isZero();
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns409_whenShowtimeFinished() { assertNotOnSale(Window.finished()); }

    @Test
    void holdSeats_returns404_whenShowtimeDoesNotExist() {
        problem(hold(token, UUID.randomUUID(), seats(showtime.event().seat(1))), 404, "NOT_FOUND");
        assertAvailable(showtime, showtime.event().seats().toArray(UUID[]::new));
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns422_whenThreeSeatsExceedEventMaximumTwo() {
        var limited = limitedShowtime();
        assertMaximum(limited, seats(limited.event().seat(1), limited.event().seat(2), limited.event().seat(3)));
    }

    @Test
    void holdSeats_returns422_whenStandingQuantityExceedsEventMaximumTwo() {
        var limited = limitedShowtime();
        assertMaximum(limited, standing(limited.event().standingZoneId(), 3));
    }

    @Test
    void holdSeats_returns409_whenBuyerAlreadyHasLivePendingOrderForShowtime() {
        UUID first = orderId(holdOk(token, showtime.id(), seats(showtime.event().seat(1))));

        problem(hold(token, showtime.id(), seats(showtime.event().seat(2))), 409, "ORDER_STATE_INVALID");

        assertThat(orderCount(buyer)).isEqualTo(1);
        assertThat(orderStatus(first)).isEqualTo("PENDING");
        assertAvailable(showtime, showtime.event().seat(2));
    }

    @Test
    void holdSeats_returnsSame201Order_whenIdempotencyKeyAndBodyRepeated() {
        String key = UUID.randomUUID().toString();
        String request = seats(showtime.event().seat(1));
        UUID first = orderId(holdOk(token, showtime.id(), key, request));

        UUID second = orderId(holdOk(token, showtime.id(), key, request));

        assertThat(second).isEqualTo(first);
        assertThat(orderCount(buyer)).isEqualTo(1);
        assertThat(historyCount(first, null, "PENDING")).isEqualTo(1);
        assertThat(eventCount(buyer, first, "order.held")).isEqualTo(1);
    }

    @Test
    void holdSeats_returns409_whenIdempotencyKeyReusedWithDifferentBody() {
        String key = UUID.randomUUID().toString();
        holdOk(token, showtime.id(), key, seats(showtime.event().seat(1)));

        problem(hold(token, showtime.id(), key, seats(showtime.event().seat(2))), 409, "IDEMPOTENCY_CONFLICT");

        assertAvailable(showtime, showtime.event().seat(2));
        assertThat(orderCount(buyer)).isEqualTo(1);
    }

    @Test
    void holdSeats_allowsRetryWithSameKey_afterFailedAttempt() {
        UUID seat = showtime.event().seat(1);
        String key = UUID.randomUUID().toString();
        String request = seats(seat);
        occupy(seat, "HELD");

        problem(hold(token, showtime.id(), key, request), 409, "SEAT_TAKEN");

        assertThat(jdbc.sql("SELECT count(*) FROM idempotency_record WHERE user_id = :user AND key = :key")
                .param("user", buyer).param("key", key).query(Integer.class).single()).isZero();
        catalog.setSeat(showtime.id(), seat, "AVAILABLE", null, null);

        UUID id = orderId(holdOk(token, showtime.id(), key, request));

        assertThat(orderCount(buyer)).isEqualTo(1);
        assertThat(seatState(showtime.id(), seat).orderId()).isEqualTo(id);
        assertThat(historyCount(id, null, "PENDING")).isEqualTo(1);
        assertThat(eventCount(buyer, id, "order.held")).isEqualTo(1);
    }

    @Test
    void holdSeats_treatsSameIdempotencyKeyIndependentlyForDifferentBuyers() {
        String key = UUID.randomUUID().toString();
        UUID other = catalog.buyer();
        UUID first = orderId(holdOk(token, showtime.id(), key, seats(showtime.event().seat(1))));
        UUID second = orderId(holdOk(buyerToken(other), showtime.id(), key, seats(showtime.event().seat(2))));

        assertThat(second).isNotEqualTo(first);
        assertThat(orderCount(buyer)).isEqualTo(1);
        assertThat(orderCount(other)).isEqualTo(1);
    }

    @Test
    void holdSeats_returns400_whenBothSeatedAndStandingFormsPresent() {
        assertValidation("{\"seat_ids\":[\"%s\"],\"zone_id\":\"%s\",\"quantity\":1}"
                .formatted(showtime.event().seat(1), showtime.event().standingZoneId()));
    }

    @Test
    void holdSeats_returns400_whenStandingListSentBeforeMultiZoneIsSupported() {
        // Contract đã mô tả standing nhưng chưa làm logic: phải từ chối rõ ràng, không bỏ qua âm thầm.
        assertValidation("{\"standing\":[{\"zone_id\":\"%s\",\"quantity\":1}]}"
                .formatted(showtime.event().standingZoneId()));
    }

    @Test
    void holdSeats_returns400_whenBodyEmpty() { assertValidation("{}"); }

    @Test
    void holdSeats_returns400_whenZoneIdMissingQuantity() {
        assertValidation("{\"zone_id\":\"%s\"}".formatted(showtime.event().standingZoneId()));
    }

    @Test
    void holdSeats_returns400_whenQuantityMissingZoneId() { assertValidation("{\"quantity\":1}"); }

    @Test
    void holdSeats_returns400_whenSeatIdsEmpty() { assertValidation(seats()); }

    @Test
    void holdSeats_returns400_whenSeatBelongsToDifferentShowtime() {
        var other = catalog.onSaleShowtime();
        assertValidation(seats(other.event().seat(1)));
        assertAvailable(other, other.event().seat(1));
    }

    @Test
    void holdSeats_returns400_whenStandingZoneIdRefersToSeatedZone() {
        assertValidation(standing(showtime.event().seatedZoneId(), 1));
    }

    @Test
    void holdSeats_returns400_whenQuantityTwentyOne() {
        assertValidation(standing(showtime.event().standingZoneId(), 21));
    }

    @Test
    void holdSeats_returns400_whenIdempotencyKeyMissing() {
        problem(hold(token, showtime.id(), null, seats(showtime.event().seat(1))), 400, "VALIDATION_ERROR");
        assertAvailable(showtime, showtime.event().seat(1));
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_returns401_whenSignedTokenBelongsToBuyerWithoutVerifiedEmail() {
        jdbc.sql("UPDATE user_account SET email_verified_at = NULL WHERE id = :id").param("id", buyer).update();
        UUID seat = showtime.event().seat(1);

        problem(hold(token, showtime.id(), seats(seat)), 401, "UNAUTHORIZED");

        assertAvailable(showtime, seat);
        assertThat(orderCount(buyer)).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM idempotency_record WHERE user_id = :id")
                .param("id", buyer).query(Integer.class).single()).isZero();
    }

    @Test
    void holdSeats_returns201_whenEmailVerifiedAndPhoneMissing() {
        jdbc.sql("UPDATE user_account SET phone = NULL WHERE id = :id").param("id", buyer).update();
        holdOk(token, showtime.id(), seats(showtime.event().seat(1)));
        assertThat(orderCount(buyer)).isEqualTo(1);
    }

    @Test
    void holdSeats_returns401_whenTokenMissing() {
        problem(hold(null, showtime.id(), seats(showtime.event().seat(1))), 401, "UNAUTHORIZED");
        assertAvailable(showtime, showtime.event().seat(1));
        assertThat(pendingCount(showtime.id())).isZero();
    }

    private void occupy(UUID seat, String status) {
        var expires = catalog.now().plusMinutes(10);
        UUID order = catalog.order(catalog.buyer(), showtime.id(), status.equals("SOLD") ? "PAID" : "PENDING", expires);
        catalog.setSeat(showtime.id(), seat, status, order, status.equals("HELD") ? expires : null);
    }

    private void assertSeatTaken(UUID seat) {
        var before = seatState(showtime.id(), seat);
        String json = problem(hold(token, showtime.id(), seats(seat)), 409, "SEAT_TAKEN");
        assertThat(strings(json, "$.taken_seat_ids")).containsExactly(seat.toString());
        assertThat(seatState(showtime.id(), seat)).isEqualTo(before);
        assertThat(orderCount(buyer)).isZero();
    }

    private void assertNotOnSale(Window window) {
        var closed = catalog.showtime(showtime.event(), window);
        problem(hold(token, closed.id(), seats(closed.event().seat(1))), 409, "SHOWTIME_NOT_ON_SALE");
        assertAvailable(closed, closed.event().seats().toArray(UUID[]::new));
        assertThat(orderCount(buyer)).isZero();
    }

    private Showtime limitedShowtime() {
        return catalog.showtime(catalog.event(EventSpec.defaults().withMaxTicketsPerOrder(2)
                .withStandingCapacity(100)), Window.onSale());
    }

    private void assertMaximum(Showtime limited, String request) {
        problem(hold(token, limited.id(), request), 422, "MAX_TICKETS_EXCEEDED");
        assertAvailable(limited, limited.event().seats().toArray(UUID[]::new));
        assertThat(held(limited)).isZero();
        assertThat(orderCount(buyer)).isZero();
    }

    @Test
    void holdSeats_keepsInventoryIndependentAcrossShowtimesUsingSameSeat() {
        var otherShowtime = catalog.showtime(showtime.event(), Window.onSale());
        UUID seat = showtime.event().seat(1);

        UUID firstOrder = orderId(holdOk(token, showtime.id(), seats(seat)));
        assertAvailable(otherShowtime, seat);

        UUID secondOrder = orderId(holdOk(token, otherShowtime.id(), seats(seat)));
        assertThat(firstOrder).isNotEqualTo(secondOrder);
        assertThat(seatState(showtime.id(), seat).orderId()).isEqualTo(firstOrder);
        assertThat(seatState(otherShowtime.id(), seat).orderId()).isEqualTo(secondOrder);
    }

    @Test
    void holdSeats_usesCurrentPrice_whenNextPriceIsScheduledInFuture() {
        UUID eventId = showtime.event().id();
        UUID vipSkuId = skuIdFor(eventId, "VIP");
        UUID currentPriceId = latestSkuPriceId(vipSkuId);
        OffsetDateTime tomorrow = catalog.now().plusDays(1);
        UUID futurePriceId = insertSkuPrice(vipSkuId, 700_000, tomorrow, catalog.buyer());

        UUID firstOrder = orderId(holdOk(token, showtime.id(), seats(showtime.event().seat(1))));
        var firstRow = orderSeatPrice(firstOrder);
        assertThat(firstRow.unitPrice()).isEqualTo(VIP_PRICE);
        assertThat(firstRow.skuPriceId()).isEqualTo(currentPriceId);

        clock.set(tomorrow.plusMinutes(1).toInstant());
        String secondBuyerToken = buyerToken(catalog.buyer());
        UUID secondOrder = orderId(holdOk(secondBuyerToken, showtime.id(), seats(showtime.event().seat(2))));
        var secondRow = orderSeatPrice(secondOrder);
        assertThat(secondRow.unitPrice()).isEqualTo(700_000);
        assertThat(secondRow.skuPriceId()).isEqualTo(futurePriceId);

        // Đơn giữ ở bước 1 vẫn giữ nguyên giá và phiên bản giá lúc giữ chỗ.
        assertThat(orderSeatPrice(firstOrder)).isEqualTo(firstRow);
    }

    @Test
    void holdStanding_usesCurrentPrice_whenNextPriceIsScheduledInFuture() {
        UUID eventId = showtime.event().id();
        UUID gaSkuId = skuIdFor(eventId, "GA");
        UUID currentPriceId = latestSkuPriceId(gaSkuId);
        OffsetDateTime tomorrow = catalog.now().plusDays(1);
        UUID futurePriceId = insertSkuPrice(gaSkuId, 500_000, tomorrow, catalog.buyer());

        UUID firstOrder = orderId(holdOk(token, showtime.id(), standing(showtime.event().standingZoneId(), 2)));
        var firstRow = orderStandingPrice(firstOrder);
        assertThat(firstRow.unitPrice()).isEqualTo(GA_PRICE);
        assertThat(firstRow.skuPriceId()).isEqualTo(currentPriceId);

        clock.set(tomorrow.plusMinutes(1).toInstant());
        String secondBuyerToken = buyerToken(catalog.buyer());
        UUID secondOrder = orderId(holdOk(secondBuyerToken, showtime.id(), standing(showtime.event().standingZoneId(), 1)));
        var secondRow = orderStandingPrice(secondOrder);
        assertThat(secondRow.unitPrice()).isEqualTo(500_000);
        assertThat(secondRow.skuPriceId()).isEqualTo(futurePriceId);

        // Đơn khu đứng giữ ở bước 1 vẫn giữ nguyên giá lúc giữ chỗ.
        assertThat(orderStandingPrice(firstOrder)).isEqualTo(firstRow);
    }

    private UUID skuIdFor(UUID eventId, String name) {
        return jdbc.sql("SELECT id FROM ticket_type WHERE event_id = :event AND name = :name")
                .param("event", eventId).param("name", name).query(UUID.class).single();
    }

    private UUID latestSkuPriceId(UUID skuId) {
        return jdbc.sql("SELECT id FROM ticket_type_price WHERE ticket_type_id = :sku ORDER BY effective_from DESC LIMIT 1")
                .param("sku", skuId).query(UUID.class).single();
    }

    private UUID insertSkuPrice(UUID skuId, long price, OffsetDateTime effectiveFrom, UUID createdBy) {
        return jdbc.sql("""
                        INSERT INTO ticket_type_price (ticket_type_id, price, effective_from, created_by)
                        VALUES (:sku, :price, :effectiveFrom, :createdBy)
                        RETURNING id
                        """)
                .param("sku", skuId)
                .param("price", price)
                .param("effectiveFrom", effectiveFrom)
                .param("createdBy", createdBy)
                .query(UUID.class).single();
    }

    private OrderPriceRow orderSeatPrice(UUID orderId) {
        return jdbc.sql("SELECT ticket_type_price_id, unit_price FROM order_seat WHERE order_id = :order")
                .param("order", orderId)
                .query((rs, row) -> new OrderPriceRow(
                        rs.getObject("ticket_type_price_id", UUID.class), rs.getLong("unit_price")))
                .single();
    }

    private OrderPriceRow orderStandingPrice(UUID orderId) {
        return jdbc.sql("SELECT ticket_type_price_id, unit_price FROM order_standing WHERE order_id = :order")
                .param("order", orderId)
                .query((rs, row) -> new OrderPriceRow(
                        rs.getObject("ticket_type_price_id", UUID.class), rs.getLong("unit_price")))
                .single();
    }

    private record OrderPriceRow(UUID skuPriceId, long unitPrice) {}

    private void assertValidation(String request) {
        problem(hold(token, showtime.id(), request), 400, "VALIDATION_ERROR");
        assertAvailable(showtime, showtime.event().seats().toArray(UUID[]::new));
        assertThat(held(showtime)).isZero();
        assertThat(orderCount(buyer)).isZero();
    }
}
