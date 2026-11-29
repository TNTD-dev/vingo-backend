package vingo.auth.web;

import java.net.URI;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.util.Assert;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.util.UriComponentsBuilder;

import vingo.auth.AuthService;
import vingo.auth.internal.AuthProperties;
import vingo.shared.security.AgentTokens;
import vingo.shared.security.ProblemAuthenticationHandlers;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AuthWebConfig implements WebMvcConfigurer {

    private final String frontendOrigin;

    /** Suy ra origin hợp lệ từ URL frontend nhận kết quả đăng nhập. */
    AuthWebConfig(AuthProperties properties) {
        URI frontend = properties.frontendReturnUrl();
        Assert.isTrue(frontend.getHost() != null && frontend.getUserInfo() == null
                        && ("https".equals(frontend.getScheme()) || "http".equals(frontend.getScheme())),
                "AUTH_FRONTEND_RETURN_URL must be an absolute HTTP(S) URL");
        int port = frontend.getPort();
        if (("https".equals(frontend.getScheme()) && port == 443) || ("http".equals(frontend.getScheme()) && port == 80)) {
            port = -1;
        }
        frontendOrigin = UriComponentsBuilder.newInstance().scheme(frontend.getScheme())
                .host(frontend.getHost()).port(port).build().toUriString();
    }

    // Spring Security applies this customizer once to each servlet filter chain (including Google OIDC).
    @Bean
    @Profile("!worker")
    Customizer<HttpSecurity> sessionSecurity(AuthService auth, AuthCookies cookies, ProblemAuthenticationHandlers problems,
                                             AgentTokens agentTokens) {
        return http -> http.addFilterBefore(new SessionAuthenticationFilter(auth, cookies, problems, frontendOrigin, agentTokens),
                CorsFilter.class);
    }

    /** Cho phép frontend đã cấu hình gửi credential tới logout. */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/v1/auth/logout")
                .allowedOrigins(frontendOrigin).allowedMethods("POST").allowCredentials(true);
    }
}
