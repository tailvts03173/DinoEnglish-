package com.example.dinoenglish.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Thêm các header bảo mật vào mọi phản hồi.
 *
 * Content-Security-Policy mặc định chạy ở chế độ BÁO CÁO (Content-Security-Policy-Report-Only): trình duyệt chỉ ghi
 * cảnh báo vào Console chứ chưa chặn gì, nên không làm hỏng giao diện. Khi không còn cảnh báo cho tài nguyên hợp lệ,
 * đặt app.security.csp-enforce=true để chặn thật. Có thể ghi đè toàn bộ chính sách bằng app.security.csp.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    /**
     * Còn 'unsafe-inline' ở script-src vì giao diện đang dùng onclick="..." / onsubmit="..." trực tiếp trong HTML.
     * Chính sách vẫn chặn script nạp từ domain lạ, nhưng chỉ chặn được hết XSS khi bỏ các thuộc tính inline đó.
     */
    private static final String DEFAULT_CSP = String.join("; ",
            "default-src 'self'",
            "script-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://cdnjs.cloudflare.com https://unpkg.com https://kit.fontawesome.com",
            "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://cdnjs.cloudflare.com https://fonts.googleapis.com https://unpkg.com",
            "font-src 'self' data: https://fonts.gstatic.com https://cdnjs.cloudflare.com https://cdn.jsdelivr.net https://ka-f.fontawesome.com",
            "img-src 'self' data: https: http:",
            "media-src 'self' https: http:",
            "frame-src 'self' https://www.youtube.com https://www.youtube-nocookie.com https://player.vimeo.com",
            "connect-src 'self' https://ka-f.fontawesome.com",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'self'");

    private final String cspHeaderName;
    private final String cspValue;

    public SecurityHeadersFilter(@Value("${app.security.csp-enforce:false}") boolean enforce,
                                 @Value("${app.security.csp:}") String customCsp) {
        this.cspHeaderName = enforce ? "Content-Security-Policy" : "Content-Security-Policy-Report-Only";
        this.cspValue = (customCsp == null || customCsp.isBlank()) ? DEFAULT_CSP : customCsp.trim();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "SAMEORIGIN");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        response.setHeader("Permissions-Policy", "camera=(), geolocation=(), payment=()");
        response.setHeader(cspHeaderName, cspValue);
        if (request.isSecure()) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
        chain.doFilter(request, response);
    }
}