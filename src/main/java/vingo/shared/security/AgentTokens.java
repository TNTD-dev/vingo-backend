package vingo.shared.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class AgentTokens {
    private static final String ISSUER = "vingo-backend";
    private static final String AUDIENCE = "vingo-agent";
    private static final int TTL = 300;
    private static final int SKEW = 30;
    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();
    private final byte[] secret;
    private final Clock clock;
    private final JsonMapper json;

    public AgentTokens(@Value("${vingo.agent.token-secret:}") String secret, Clock clock, JsonMapper json) {
        this.secret = secret.isBlank() ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
        this.json = json;
    }

    public boolean configured() {
        return secret.length >= 32;
    }

    public String issue(AuthenticatedUser user) {
        if (!configured()) throw new IllegalStateException("Thiếu secret ký agent token");
        long now = clock.instant().getEpochSecond();
        String unsigned = ENCODER.encodeToString(json.writeValueAsBytes(Map.of("alg", "HS256", "typ", "JWT")))
                + "." + ENCODER.encodeToString(json.writeValueAsBytes(Map.of(
                        "iss", ISSUER, "aud", AUDIENCE, "sub", user.userId().toString(),
                        "role", user.role().name(), "sid", user.sessionId().toString(), "iat", now, "exp", now + TTL)));
        return unsigned + "." + ENCODER.encodeToString(sign(unsigned));
    }

    public Optional<Claims> verify(String token) {
        if (!configured() || token.length() > 4096 || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.");
        try {
            byte[] signature = DECODER.decode(parts[2]);
            if (!ENCODER.encodeToString(signature).equals(parts[2])
                    || !MessageDigest.isEqual(sign(parts[0] + "." + parts[1]), signature)) return Optional.empty();
            if (!"HS256".equals(json.readTree(DECODER.decode(parts[0])).path("alg").asText())) return Optional.empty();
            var payload = json.readTree(DECODER.decode(parts[1]));
            var iat = payload.path("iat");
            var exp = payload.path("exp");
            if (!ISSUER.equals(payload.path("iss").asText()) || !AUDIENCE.equals(payload.path("aud").asText())
                    || !iat.isIntegralNumber() || !exp.isIntegralNumber()
                    || !iat.canConvertToLong() || !exp.canConvertToLong()) return Optional.empty();
            long now = clock.instant().getEpochSecond();
            long issued = iat.asLong();
            if (issued < now - TTL - SKEW || issued > now + SKEW
                    || exp.asLong() != issued + TTL || exp.asLong() <= now - SKEW) return Optional.empty();
            return Optional.of(new Claims(UUID.fromString(payload.path("sub").asText()),
                    Role.valueOf(payload.path("role").asText()), UUID.fromString(payload.path("sid").asText())));
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException ex) {
            return Optional.empty();
        }
    }

    private byte[] sign(String unsigned) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return mac.doFinal(unsigned.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không ký được agent token", ex);
        }
    }

    public record Claims(UUID userId, Role role, UUID sessionId) {}
}
