package com.example.dinoenglish.util;

import java.net.URI;

/** Chỉ cho phép URL http(s) hoặc đường dẫn nội bộ; chặn javascript:, data: ... (chống XSS lưu trữ, open redirect). */
public final class UrlUtil {

    private UrlUtil() {
    }

    /** Ký tự điều khiển (tab, xuống dòng...) bị trình duyệt tự bỏ đi nên "/<tab>/evil.com" sẽ thành "//evil.com". */
    private static boolean hasControlChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    public static String safeUrl(String url) {
        if (url == null) return null;
        String trimmed = url.trim();
        if (trimmed.isEmpty()) return trimmed;
        // Đường dẫn nội bộ (/images/...), nhưng không phải "//host" (protocol-relative),
        // không chứa "\" (trình duyệt coi "/\host" như "//host") và không chứa ký tự điều khiển
        if (trimmed.startsWith("/")
                && !trimmed.startsWith("//")
                && !trimmed.contains("\\")
                && !hasControlChars(trimmed)) {
            return trimmed;
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                    && uri.getHost() != null) {
                return trimmed;
            }
        } catch (Exception ignored) {
            // rơi xuống trả về lỗi bên dưới
        }
        throw new IllegalArgumentException("URL không hợp lệ (chỉ chấp nhận http:// hoặc https://): " + trimmed);
    }
}
