package vingo.shared.security;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Ngữ cảnh nội bộ, chỉ filter xác thực được phép thiết lập. */
public final class AgentRequest {
    static final String VIA_AGENT = AgentRequest.class.getName() + ".viaAgent";
    private AgentRequest() {}
    public static void markViaAgent(jakarta.servlet.http.HttpServletRequest request) {
        request.setAttribute(VIA_AGENT, true);
    }

    public static boolean isViaAgent() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && Boolean.TRUE.equals(attributes.getRequest().getAttribute(VIA_AGENT));
    }
}
