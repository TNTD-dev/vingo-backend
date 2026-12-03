package vingo.chat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vingo.shared.security.AgentTokens;
import vingo.shared.security.AuthenticatedUser;
import vingo.auth.internal.TokenSecrets;
import vingo.shared.security.Role;
import vingo.support.IntegrationTest;
import static org.assertj.core.api.Assertions.assertThat;

class ChatProxyTest extends IntegrationTest {
    private static final String SECRET = "test-agent-secret-with-at-least-32-bytes";
    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();
    static final AtomicReference<String> mode = new AtomicReference<>("json");
    static final AtomicReference<com.sun.net.httpserver.Headers> headers = new AtomicReference<>();
    static final AtomicReference<String> requestBody = new AtomicReference<>();
    static final AtomicReference<String> path = new AtomicReference<>();
    static final String SSE = "event: text.delta\r\nid: 1\r\ndata: {\"text\":\"Xin chào\",\"seq\":1}\r\n\r\n";
    static final HttpServer agent;
    static {
        try {
            agent = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            agent.createContext("/", exchange -> {
                headers.set(exchange.getRequestHeaders());
                path.set(exchange.getRequestURI().getPath());
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                String state = mode.get();
                if (state.equals("disconnect")) { exchange.close(); return; }
                if (state.equals("sse-slow")) {
                    // Frame đầu gửi ngay, frame sau cách 1,5 giây: backend phải chuyển tiếp frame đầu ngay khi nhận.
                    exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, 0);
                    var out = exchange.getResponseBody();
                    out.write(SSE.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    try { Thread.sleep(1500); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                    out.write(SSE.getBytes(StandardCharsets.UTF_8));
                    exchange.close();
                    return;
                }
                int status = state.startsWith("error:") ? Integer.parseInt(state.split(":")[1]) : state.equals("conflict") ? 409 : 200;
                String body = state.equals("sse") ? SSE : state.equals("conflict")
                        ? "{\"code\":\"TURN_IN_PROGRESS\"}" : "{\"state\":\"COMPLETED\"}";
                if (state.startsWith("error:")) body = "{\"code\":\"" + state.split(":")[2] + "\"}";
                exchange.getResponseHeaders().set("Content-Type", state.equals("sse") ? "text/event-stream" : "application/json");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            agent.start();
        } catch (java.io.IOException ex) { throw new ExceptionInInitializerError(ex); }
    }
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("vingo.agent.url", () -> "http://127.0.0.1:" + agent.getAddress().getPort());
        registry.add("vingo.agent.token-secret", () -> SECRET);
    }
    @LocalServerPort int port;
    @AfterAll static void stop() { agent.stop(0); }
    @Test void conversations_returns401_whenNotAuthenticated() {
        client.post().uri("/api/v1/chat/conversations").exchange().expectStatus().isUnauthorized();
    }
    @Test void chat_sendsOnlyAgentToken_withUserRoleAndSession() {
        mode.set("json");
        String token = tokenFor(Role.BUYER);
        client.post().uri("/api/v1/chat/conversations").header("Authorization", "Bearer " + token)
                .header("X-Untrusted-Identity", "ADMIN").exchange().expectStatus().isOk();
        assertThat(headers.get().keySet()).allMatch(name ->
                java.util.Set.of("authorization", "accept", "host", "user-agent", "content-length",
                        "connection", "upgrade", "http2-settings").contains(name.toLowerCase(java.util.Locale.ROOT)));
        String outbound = headers.get().getFirst("Authorization");
        assertThat(outbound).startsWith("Bearer ").isNotEqualTo("Bearer " + token);
        var principal = session(token, Role.BUYER);
        assertThat(tokens().verify(outbound.substring(7))).contains(
                new AgentTokens.Claims(principal.userId(), principal.role(), principal.sessionId()));
        assertThat(path.get()).isEqualTo("/internal/v1/conversations");
    }
    @Test void messages_preservesSseBytes() throws Exception {
        mode.set("sse");
        String token = tokenFor(Role.BUYER);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/conversations/" + UUID.randomUUID() + "/messages"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"command_id\":\"" + UUID.randomUUID() + "\",\"text\":\"Chào\"}")).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo(SSE);
        assertThat(JSON.readTree(requestBody.get()).has("upload_ids")).isFalse();
        assertThat(JSON.readTree(requestBody.get()).has("selection_lines")).isFalse();
        assertThat(JSON.readTree(requestBody.get()).has("event_draft")).isFalse();
        assertThat(JSON.readTree(requestBody.get()).has("venue_draft")).isFalse();
    }
    @Test void messages_preservesUploadOrder_forVenueForm() throws Exception {
        mode.set("sse");
        var uploads = java.util.List.of(
                "01a23a47-2039-7a0a-bd56-98292d5eb78f",
                "01a23a47-2142-7df9-8040-e3727db6338d");
        var body = java.util.Map.of("command_id", UUID.randomUUID(), "text", "Kiểm tra SVG",
                "upload_ids", uploads, "venue_draft", java.util.Map.of("seat_map_types", java.util.List.of("FOOTBALL")));
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/conversations/" + UUID.randomUUID() + "/messages"))
                .header("Authorization", "Bearer " + tokenFor(Role.ADMIN)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
        assertThat(HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        var forwarded = JSON.readTree(requestBody.get());
        assertThat(forwarded.get("upload_ids").get(0).asString()).isEqualTo(uploads.get(0));
        assertThat(forwarded.get("upload_ids").get(1).asString()).isEqualTo(uploads.get(1));
    }

    @Test void messages_forwardsSeatsAndStandingTicketsAcrossZones() {
        mode.set("sse");
        String lines = """
                [{"zone_id":"%s","seat_ids":["%s","%s"]},{"zone_id":"%s","quantity":2}]
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        postSelectionLines(lines).expectStatus().isOk();
        var expected = JSON.readTree(lines);
        var forwarded = JSON.readTree(requestBody.get()).get("selection_lines");
        assertThat(forwarded.size()).isEqualTo(expected.size());
        var forwardedSeatIds = new java.util.ArrayList<String>();
        forwarded.get(0).get("seat_ids").forEach(id -> forwardedSeatIds.add(id.asString()));
        assertThat(forwardedSeatIds).containsExactlyInAnyOrder(
                expected.get(0).get("seat_ids").get(0).asString(),
                expected.get(0).get("seat_ids").get(1).asString());
        // Ghế là tập hợp; các trường còn lại và dòng vé đứng vẫn phải khớp chính xác.
        ((tools.jackson.databind.node.ObjectNode) forwarded.get(0)).remove("seat_ids");
        ((tools.jackson.databind.node.ObjectNode) expected.get(0)).remove("seat_ids");
        assertThat(forwarded).isEqualTo(expected);
    }
    @Test void messages_rejectsEmptySelectionLines() {
        requestBody.set(null);
        postSelectionLines("[]").expectStatus().isBadRequest();
        assertThat(requestBody.get()).isNull();
    }
    private org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec postSelectionLines(String lines) {
        return client.post().uri("/api/v1/chat/conversations/{id}/messages", UUID.randomUUID())
                .header("Authorization", "Bearer " + tokenFor(Role.BUYER))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("""
                        {"command_id":"%s","text":"Chọn vé","selection_lines":%s}
                        """.formatted(UUID.randomUUID(), lines))
                .exchange();
    }
    @Test void messages_forwardsFormDraft_toAgent() throws Exception {
        mode.set("sse");
        String token = tokenFor(Role.ADMIN);
        String draft = "{\"category\":\"FOOTBALL\",\"title\":\"Việt Nam vs Thái Lan\",\"home_team\":\"Việt Nam\","
                + "\"away_team\":\"Thái Lan\",\"league\":null,\"max_tickets_per_order\":6,"
                + "\"seat_layout_id\":\"01a23078-48f7-7588-98cb-25bc4efd08c8\"}";
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/conversations/" + UUID.randomUUID() + "/messages"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"command_id\":\"" + UUID.randomUUID()
                        + "\",\"text\":\"Tạo sự kiện\",\"event_draft\":" + draft + "}")).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var forwarded = JSON.readTree(requestBody.get());
        assertThat(forwarded.get("event_draft").get("title").asString()).isEqualTo("Việt Nam vs Thái Lan");
        assertThat(forwarded.get("event_draft").get("max_tickets_per_order").asInt()).isEqualTo(6);
        assertThat(forwarded.get("event_draft").get("seat_layout_id").asString()).isEqualTo("01a23078-48f7-7588-98cb-25bc4efd08c8");
        assertThat(forwarded.has("showtime_draft")).isFalse();
        assertThat(forwarded.has("pricing_draft")).isFalse();
    }
    @Test void messages_forwardsFirstFrameBeforeAgentFinishes() throws Exception {
        mode.set("sse-slow");
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/conversations/" + UUID.randomUUID() + "/messages"))
                .header("Authorization", "Bearer " + tokenFor(Role.BUYER)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"command_id\":\"" + UUID.randomUUID() + "\",\"text\":\"Chào\"}")).build();
        long start = System.nanoTime();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
        byte[] firstFrame = new byte[SSE.getBytes(StandardCharsets.UTF_8).length];
        try (var input = response.body()) { input.readNBytes(firstFrame, 0, firstFrame.length); }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertThat(new String(firstFrame, StandardCharsets.UTF_8)).isEqualTo(SSE);
        // Frame đầu tới trong vòng 1 giây dù agent còn 1,5 giây nữa mới xong: không bị giữ lại trong bộ đệm.
        assertThat(elapsedMs).isLessThan(1000);
    }
    @Test void proxy_returns409_withAgentCode() {
        mode.set("conflict");
        client.post().uri("/api/v1/chat/conversations").header("Authorization", "Bearer " + tokenFor(Role.BUYER))
                .exchange().expectStatus().isEqualTo(409).expectBody().jsonPath("$.code").isEqualTo("TURN_IN_PROGRESS");
    }
    @Test void cookieSession_mintsAgentToken() {
        mode.set("json");
        String token = tokenFor(Role.BUYER);
        client.get().uri("/api/v1/chat/turns/" + UUID.randomUUID())
                .header("Cookie", "vingo_session=" + token).exchange().expectStatus().isOk();
        assertThat(tokens().verify(headers.get().getFirst("Authorization").substring(7)))
                .get().extracting(AgentTokens.Claims::sessionId).isEqualTo(session(token, Role.BUYER).sessionId());
    }

    @Test void agentToken_authenticatesAsUser_andMarksViaAgent() {
        var user = session(tokenFor(Role.ADMIN), Role.ADMIN);
        String token = tokens().issue(user);
        client.get().uri("/api/v1/me").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.id").isEqualTo(user.userId().toString());
        client.get().uri("/api/v1/admin/audit-logs").headers(h -> h.setBearerAuth(token)).exchange().expectStatus().isOk();
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE actor_id = :actor AND via_agent")
                .param("actor", user.userId()).query(Long.class).single()).isEqualTo(1L);
    }

    @Test void agentToken_returns401_whenSignatureWrong() {
        var other = new AgentTokens(SECRET + "-other", clock, JSON);
        assertUnauthorized(other.issue(session(tokenFor(Role.BUYER), Role.BUYER)));
    }

    @Test void agentToken_returns401_whenExpired() {
        var old = new AgentTokens(SECRET, java.time.Clock.offset(clock, java.time.Duration.ofSeconds(-331)), JSON);
        assertUnauthorized(old.issue(session(tokenFor(Role.BUYER), Role.BUYER)));
    }

    @Test void agentToken_returns401_whenWrongAudience() throws Exception {
        assertUnauthorized(mutatedToken("aud", "another-service", false));
    }

    @Test void agentToken_returns401_whenAlgNone() throws Exception {
        assertUnauthorized(mutatedToken("alg", "none", true));
    }

    @Test void agentToken_returns401_whenSessionRevoked() {
        String sessionToken = tokenFor(Role.BUYER);
        String token = tokens().issue(session(sessionToken, Role.BUYER));
        client.get().uri("/api/v1/me").headers(h -> h.setBearerAuth(token)).exchange().expectStatus().isOk();
        client.post().uri("/api/v1/auth/logout").headers(h -> h.setBearerAuth(sessionToken))
                .exchange().expectStatus().isNoContent();
        assertUnauthorized(token);
    }

    @Test void agentToken_rejected_onAuthEndpoints() {
        String token = tokens().issue(session(tokenFor(Role.BUYER), Role.BUYER));
        client.post().uri("/api/v1/auth/logout").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isForbidden();
        client.get().uri("/api/v1/me/sessions").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isForbidden();
        client.patch().uri("/api/v1/me").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isForbidden();
        client.delete().uri("/api/v1/me").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isForbidden();
    }

    @Test void agentToken_rejected_onConversationEndpoints() {
        client.post().uri("/api/v1/chat/conversations")
                .headers(h -> h.setBearerAuth(tokens().issue(session(tokenFor(Role.BUYER), Role.BUYER))))
                .exchange().expectStatus().isForbidden();
    }

    @Test void agentToken_notAcceptedFromCookie() {
        client.get().uri("/api/v1/me").cookie("vingo_session", tokens().issue(session(tokenFor(Role.BUYER), Role.BUYER)))
                .exchange().expectStatus().isUnauthorized();
    }

    private void assertUnauthorized(String token) {
        client.get().uri("/api/v1/me").headers(h -> h.setBearerAuth(token))
                .exchange().expectStatus().isUnauthorized().expectBody().jsonPath("$.code").isEqualTo("UNAUTHORIZED");
    }

    private AgentTokens tokens() {
        return new AgentTokens(SECRET, clock, JSON);
    }

    private AuthenticatedUser session(String token, Role role) {
        return jdbc.sql("SELECT id, user_id, expires_at FROM login_session WHERE token_hash = :hash")
                .param("hash", TokenSecrets.hash(token))
                .query((rs, row) -> new AuthenticatedUser(rs.getObject("user_id", UUID.class), role,
                        rs.getObject("id", UUID.class), rs.getObject("expires_at", java.time.OffsetDateTime.class)))
                .single();
    }

    private String mutatedToken(String claim, String value, boolean header) throws Exception {
        var encoder = java.util.Base64.getUrlEncoder().withoutPadding();
        var decoder = java.util.Base64.getUrlDecoder();
        var parts = tokens().issue(session(tokenFor(Role.BUYER), Role.BUYER)).split("\\.");
        int index = header ? 0 : 1;
        var json = (tools.jackson.databind.node.ObjectNode) JSON.readTree(decoder.decode(parts[index]));
        json.put(claim, value);
        parts[index] = encoder.encodeToString(JSON.writeValueAsBytes(json));
        String unsigned = parts[0] + "." + parts[1];
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return unsigned + "." + encoder.encodeToString(mac.doFinal(unsigned.getBytes(StandardCharsets.US_ASCII)));
    }
    @Test void upload_rejectsOversizeAndUnsupportedFile() throws Exception {
        String token = tokenFor(Role.ADMIN);
        for (boolean oversize : java.util.List.of(false, true)) {
            String prefix = "--test\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.svg\"\r\nContent-Type: "
                    + (oversize ? "image/svg+xml" : "text/plain") + "\r\n\r\n";
            String body = prefix + (oversize ? "a".repeat(10 * 1024 * 1024 + 1) : "invalid") + "\r\n--test--\r\n";
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/uploads"))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "multipart/form-data; boundary=test")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(oversize ? 413 : 415);
            assertThat(response.body()).contains(oversize ? "PAYLOAD_TOO_LARGE" : "UNSUPPORTED_MEDIA_TYPE");
        }
    }
    @Test void proxy_returns503_whenAgentDisconnects() {
        mode.set("disconnect");
        client.post().uri("/api/v1/chat/conversations").header("Authorization", "Bearer " + tokenFor(Role.BUYER))
                .exchange().expectStatus().isEqualTo(503).expectBody().jsonPath("$.code").isEqualTo("SERVICE_UNAVAILABLE");
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"create", "conversation", "message", "confirm", "reject", "turn", "upload"})
    void allRoutes_proxySuccess_andDeclaredErrors(String route) throws Exception {
        String token = tokenFor(Role.ADMIN);
        mode.set(route.equals("message") || route.equals("confirm") ? "sse" : "json");
        assertThat(call(route, token).statusCode()).isEqualTo(200);
        assertThat(call(route, null).statusCode()).isEqualTo(401);
        // Mỗi route chỉ kiểm các mã lỗi nó khai báo trong contract.
        var errors = switch (route) {
            case "create" -> java.util.List.of("401:UNAUTHORIZED", "403:FORBIDDEN", "429:RATE_LIMITED");
            case "conversation", "turn" -> java.util.List.of("400:VALIDATION_ERROR", "401:UNAUTHORIZED",
                    "404:NOT_FOUND", "429:RATE_LIMITED");
            case "message" -> java.util.List.of("400:VALIDATION_ERROR", "401:UNAUTHORIZED", "404:NOT_FOUND",
                    "409:TURN_IN_PROGRESS", "409:ACTION_NOT_PENDING", "413:PAYLOAD_TOO_LARGE", "429:RATE_LIMITED");
            case "confirm" -> java.util.List.of("400:VALIDATION_ERROR", "401:UNAUTHORIZED", "403:FORBIDDEN",
                    "404:NOT_FOUND", "409:TURN_IN_PROGRESS", "409:ACTION_NOT_PENDING", "429:RATE_LIMITED");
            case "reject" -> java.util.List.of("400:VALIDATION_ERROR", "401:UNAUTHORIZED", "404:NOT_FOUND",
                    "409:ACTION_NOT_PENDING", "429:RATE_LIMITED");
            default -> java.util.List.of("400:VALIDATION_ERROR", "401:UNAUTHORIZED", "413:PAYLOAD_TOO_LARGE",
                    "415:UNSUPPORTED_MEDIA_TYPE", "429:RATE_LIMITED");
        };
        for (String error : errors) {
            mode.set("error:" + error);
            var response = call(route, token);
            assertThat(response.statusCode()).as(route + " " + error).isEqualTo(Integer.parseInt(error.split(":")[0]));
            assertThat(response.body()).contains("\"code\":\"" + error.split(":")[1] + "\"");
        }
    }
    @Test void messages_validatesInput_beforeCallingAgent() throws Exception {
        String token = tokenFor(Role.BUYER);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/conversations/" + UUID.randomUUID() + "/messages"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"\"}")).build();
        assertThat(HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(400);
    }
    private HttpResponse<String> call(String route, String token) throws Exception {
        String id = UUID.randomUUID().toString();
        String endpoint = switch (route) {
            case "create" -> "conversations";
            case "conversation" -> "conversations/" + id;
            case "message" -> "conversations/" + id + "/messages";
            case "confirm", "reject" -> "actions/" + id + "/" + route;
            case "turn" -> "turns/" + id;
            default -> "uploads";
        };
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/chat/" + endpoint));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (route.equals("message") || route.equals("confirm")) request.header("Accept", "text/event-stream");
        if (route.equals("conversation") || route.equals("turn")) request.GET();
        else if (route.equals("upload")) {
            request.header("Content-Type", "multipart/form-data; boundary=test")
                    .POST(HttpRequest.BodyPublishers.ofString("--test\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.svg\"\r\nContent-Type: image/svg+xml\r\n\r\n<svg/>\r\n--test--\r\n"));
        } else if (route.equals("create")) request.POST(HttpRequest.BodyPublishers.noBody());
        else request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(
                "{\"command_id\":\"" + UUID.randomUUID() + "\",\"version\":1,\"text\":\"Chào\"}"));
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
    @Test void proxy_returns503_whenAgentUnavailable() throws Exception {
        var unavailable = new ChatService("http://127.0.0.1:1", tokens(), JSON);
        var user = new vingo.shared.security.AuthenticatedUser(UUID.randomUUID(), Role.BUYER, UUID.randomUUID(), java.time.OffsetDateTime.now(clock));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> unavailable.request("GET", "turns/" + UUID.randomUUID(), new byte[0], "", false, user))
                .isInstanceOfSatisfying(vingo.shared.error.DomainException.class, ex -> assertThat(ex.code()).isEqualTo(vingo.shared.error.ErrorCode.SERVICE_UNAVAILABLE));
    }
}
