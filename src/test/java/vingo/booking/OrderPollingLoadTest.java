package vingo.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;

import vingo.support.CatalogFixture;

/**
 * Bài đo tải cho luồng polling trạng thái đơn ở màn checkout và VNPay return:
 * - Khởi chạy đồng thời N phiên checkout tại t = 0.
 * - Đọc đơn ngay lúc mở trang, rải lượt đọc đầu bằng jitter ngẫu nhiên trong cửa sổ (0, 20s], sau đó đọc mỗi 20s.
 * - Giữ ổn định một chu kỳ 20s đầu để đo RPS từng giây và p95 của GET /api/v1/orders/{orderId},
 *   rồi mô phỏng backend lần lượt ghi PAID từ giây 22..32 để đo độ trễ từ lúc ghi DB đến lúc giao diện nhận PAID.
 *
 * Chạy bằng lệnh:
 * ./mvnw test -Dtest=OrderPollingLoadTest -Dvingo.benchmark.polling=true -Dvingo.benchmark.sessions=1000
 */
@EnabledIfSystemProperty(named = "vingo.benchmark.polling", matches = "true")
class OrderPollingLoadTest extends BookingTestSupport {

    private static final long POLL_INTERVAL_MS = 20_000L;

    private record SessionFixture(UUID orderId, String token) {}

    private record RequestSample(int secondBucket, int status, double latencyMs, boolean initialBurst) {}

    @Test
    @Timeout(300)
    void checkoutPolling_spreadsTrafficWithJitterAndConfirmsPaidWithinOneCycle() throws Exception {
        LoggerContext ctx = (LoggerContext) LoggerFactory.getILoggerFactory();
        Map<Logger, Level> savedLevels = new HashMap<>();
        for (Logger logger : ctx.getLoggerList()) {
            savedLevels.put(logger, logger.getLevel());
            if (logger.getLevel() != null && logger.getLevel().levelInt < Level.WARN_INT) {
                logger.setLevel(Level.WARN);
            }
        }
        Logger root = ctx.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        root.setLevel(Level.WARN);
        try {
            runBenchmark();
        } finally {
            for (var entry : savedLevels.entrySet()) {
                entry.getKey().setLevel(entry.getValue());
            }
        }
    }

    private void runBenchmark() throws Exception {
        int sessions = Integer.getInteger("vingo.benchmark.sessions", 1000);
        var event = catalog.event(CatalogFixture.EventSpec.defaults().withStandingCapacity(sessions + 100));
        var show = catalog.showtime(event, CatalogFixture.Window.onSale());
        String holdPayload = standing(event.standingZoneId(), 1);

        // Tạo N đơn PENDING thực tế (có đầy đủ order_item, showtime, event, venue) trước khi bấm giờ.
        List<SessionFixture> fixtures = new ArrayList<>(sessions);
        try (var setupPool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<SessionFixture>> setupFutures = new ArrayList<>(sessions);
            for (int i = 0; i < sessions; i++) {
                setupFutures.add(setupPool.submit(() -> {
                    UUID buyerId = catalog.buyer();
                    String token = buyerToken(buyerId);
                    UUID orderId = orderId(holdOk(token, show.id(), holdPayload));
                    setBuyer(orderId);
                    return new SessionFixture(orderId, token);
                }));
            }
            for (var f : setupFutures) {
                fixtures.add(f.get(120, TimeUnit.SECONDS));
            }
        }

        // Ấm máy nhẹ để JIT/pool ổn định trước khi đo.
        for (int i = 0; i < Math.min(20, fixtures.size()); i++) {
            var warm = fixtures.get(i);
            body(get(warm.token(), "/api/v1/orders/{id}", warm.orderId()), 200);
        }

        int maxSeconds = 65;
        var rpsBuckets = new AtomicIntegerArray(maxSeconds);
        var samples = new ConcurrentLinkedQueue<RequestSample>();
        var transportErrors = new ConcurrentLinkedQueue<String>();
        var paidAtNanos = new ConcurrentHashMap<UUID, Long>(sessions);
        var uiLagMs = new ConcurrentLinkedQueue<Double>();

        var ready = new CountDownLatch(sessions);
        var start = new CountDownLatch(1);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final long[] originNanos = new long[1];
            List<Future<Void>> pollers = new ArrayList<>(sessions);

            for (var session : fixtures) {
                pollers.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(30, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Start latch timed out");
                    }

                    // 1. Đọc đơn ngay khi mở trang checkout / VNPay return (single-flight trên cùng luồng phiên).
                    if (readOrderOnce(session, originNanos[0], true, rpsBuckets, samples, transportErrors, paidAtNanos, uiLagMs)) {
                        return null;
                    }

                    // 2. Rải đều lượt polling đầu tiên trong cửa sổ (0, 20_000] ms.
                    long firstDelayMs = ThreadLocalRandom.current().nextLong(1L, POLL_INTERVAL_MS + 1L);
                    Thread.sleep(firstDelayMs);

                    // 3. Đọc định kỳ mỗi 20s; chỉ lên lịch lượt kế sau khi lượt hiện tại kết thúc (single-flight).
                    while (!readOrderOnce(session, originNanos[0], false, rpsBuckets, samples, transportErrors, paidAtNanos, uiLagMs)) {
                        Thread.sleep(POLL_INTERVAL_MS);
                    }
                    return null;
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            originNanos[0] = System.nanoTime();
            start.countDown();

            // Giữ toàn bộ N phiên ở trạng thái PENDING suốt 22s đầu để ghi nhận trọn chu kỳ jitter đầu tiên,
            // sau đó mô phỏng IPN chốt PAID thành 20 đợt cách nhau 500ms (t = 22s..32s).
            Future<Void> ipnWriter = executor.submit(() -> {
                Thread.sleep(22_000L);
                int slices = 20;
                int batchSize = Math.max(1, (fixtures.size() + slices - 1) / slices);
                for (int i = 0; i < fixtures.size(); i += batchSize) {
                    int end = Math.min(fixtures.size(), i + batchSize);
                    OffsetDateTime paidTime = catalog.now();
                    for (int j = i; j < end; j++) {
                        var session = fixtures.get(j);
                        paidAtNanos.put(session.orderId(), System.nanoTime());
                        jdbc.sql("UPDATE ticket_order SET status = 'PAID', paid_at = :paidAt WHERE id = :id")
                                .param("paidAt", paidTime)
                                .param("id", session.orderId())
                                .update();
                    }
                    if (end < fixtures.size()) {
                        Thread.sleep(500L);
                    }
                }
                return null;
            });

            ipnWriter.get(120, TimeUnit.SECONDS);
            for (var poller : pollers) {
                poller.get(120, TimeUnit.SECONDS);
            }

            long totalElapsedSec = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - originNanos[0]) + 1;
            assertThat(transportErrors).as("Transport errors").isEmpty();
            assertThat(samples).allMatch(s -> s.status() == 200);
            assertThat(uiLagMs).hasSize(sessions);

            double[] allLatencies = samples.stream().mapToDouble(RequestSample::latencyMs).sorted().toArray();
            double[] steadyLatencies = samples.stream()
                    .filter(s -> !s.initialBurst())
                    .mapToDouble(RequestSample::latencyMs)
                    .sorted()
                    .toArray();
            double[] confirmLags = uiLagMs.stream().mapToDouble(Double::doubleValue).sorted().toArray();

            StringBuilder rpsReport = new StringBuilder();
            int steadyMinRps = Integer.MAX_VALUE;
            int steadyMaxRps = 0;
            long steadyTotal = 0;
            for (int sec = 0; sec < Math.min(maxSeconds, (int) totalElapsedSec + 1); sec++) {
                int count = rpsBuckets.get(sec);
                if (count > 0 || sec <= 35) {
                    rpsReport.append(String.format("s%02d=%d ", sec, count));
                }
                if (sec >= 1 && sec <= 20) {
                    steadyMinRps = Math.min(steadyMinRps, count);
                    steadyMaxRps = Math.max(steadyMaxRps, count);
                    steadyTotal += count;
                }
            }

            double avgConfirmLag = Arrays.stream(confirmLags).average().orElse(0.0);
            System.out.printf(
                    "POLLING_BENCHMARK sessions=%d total_requests=%d steady_avg_rps=%.1f steady_min_rps=%d steady_max_rps=%d "
                            + "api_all_p50_ms=%.2f api_all_p95_ms=%.2f api_all_p99_ms=%.2f "
                            + "api_steady_p50_ms=%.2f api_steady_p95_ms=%.2f api_steady_p99_ms=%.2f "
                            + "paid_to_ui_avg_ms=%.1f paid_to_ui_p50_ms=%.1f paid_to_ui_p95_ms=%.1f paid_to_ui_max_ms=%.1f%n",
                    sessions,
                    samples.size(),
                    steadyTotal / 20.0,
                    steadyMinRps,
                    steadyMaxRps,
                    percentile(allLatencies, 0.50),
                    percentile(allLatencies, 0.95),
                    percentile(allLatencies, 0.99),
                    percentile(steadyLatencies, 0.50),
                    percentile(steadyLatencies, 0.95),
                    percentile(steadyLatencies, 0.99),
                    avgConfirmLag,
                    percentile(confirmLags, 0.50),
                    percentile(confirmLags, 0.95),
                    confirmLags[confirmLags.length - 1]);
            System.out.println("POLLING_RPS_BY_SECOND " + rpsReport.toString().trim());
        } finally {
            start.countDown();
        }
    }

    private boolean readOrderOnce(
            SessionFixture session,
            long originNanos,
            boolean initialBurst,
            AtomicIntegerArray rpsBuckets,
            ConcurrentLinkedQueue<RequestSample> samples,
            ConcurrentLinkedQueue<String> transportErrors,
            ConcurrentHashMap<UUID, Long> paidAtNanos,
            ConcurrentLinkedQueue<Double> uiLagMs) {
        long t0 = System.nanoTime();
        int bucket = (int) Math.min(rpsBuckets.length() - 1, Math.max(0L, TimeUnit.NANOSECONDS.toSeconds(t0 - originNanos)));
        rpsBuckets.incrementAndGet(bucket);
        try {
            var result = get(session.token(), "/api/v1/orders/{id}", session.orderId())
                    .expectBody(String.class)
                    .returnResult();
            long t1 = System.nanoTime();
            int status = result.getStatus().value();
            double latencyMs = (t1 - t0) / 1_000_000.0;
            samples.add(new RequestSample(bucket, status, latencyMs, initialBurst));
            if (status == 200 && result.getResponseBody() != null && result.getResponseBody().contains("\"status\":\"PAID\"")) {
                Long writtenAt = paidAtNanos.get(session.orderId());
                if (writtenAt != null) {
                    uiLagMs.add(Math.max(0.0, (t1 - writtenAt) / 1_000_000.0));
                }
                return true;
            }
            return false;
        } catch (RuntimeException ex) {
            transportErrors.add(ex.toString());
            return true;
        }
    }

    private static double percentile(double[] sorted, double p) {
        if (sorted.length == 0) return 0.0;
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        return sorted[Math.min(Math.max(idx, 0), sorted.length - 1)];
    }
}
