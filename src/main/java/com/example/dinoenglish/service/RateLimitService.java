package com.example.dinoenglish.service;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Giới hạn số lần thao tác theo khóa (thường là IP + loại thao tác) trong một khoảng thời gian (cửa sổ cố định).
 * Lưu trong bộ nhớ của một tiến trình: khởi động lại ứng dụng thì đếm lại từ đầu, và nếu chạy nhiều bản
 * ứng dụng song song thì mỗi bản đếm riêng (khi đó nên chuyển sang Redis hoặc đặt giới hạn ở reverse proxy).
 */
@Service
public class RateLimitService {

    /** Trần số khóa theo dõi cùng lúc để kẻ tấn công không làm đầy bộ nhớ. */
    private static final int MAX_TRACKED_KEYS = 100_000;
    private static final long CLEANUP_INTERVAL_MS = 60_000;

    private static final class Window {
        final long start;
        final long lengthMs;
        int count;

        Window(long start, long lengthMs) {
            this.start = start;
            this.lengthMs = lengthMs;
        }
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private volatile long lastCleanup = System.currentTimeMillis();

    /** @return true nếu còn lượt trong cửa sổ hiện tại (và đã ghi nhận một lượt); false nếu đã vượt giới hạn. */
    public boolean tryAcquire(String key, int maxRequests, Duration window) {
        long now = System.currentTimeMillis();
        long lengthMs = window.toMillis();
        cleanupIfNeeded(now);

        // Quá nhiều khóa: không ghi thêm khóa mới (bộ nhớ có trần), thà bỏ qua giới hạn còn hơn chặn nhầm người dùng thật
        if (windows.size() >= MAX_TRACKED_KEYS && !windows.containsKey(key)) {
            return true;
        }

        AtomicBoolean allowed = new AtomicBoolean(true);
        windows.compute(key, (k, w) -> {
            if (w == null || now - w.start >= w.lengthMs) {
                w = new Window(now, lengthMs);
            }
            if (w.count >= maxRequests) {
                allowed.set(false);
            } else {
                w.count++;
            }
            return w;
        });
        return allowed.get();
    }

    private void cleanupIfNeeded(long now) {
        if (now - lastCleanup < CLEANUP_INTERVAL_MS) return;
        lastCleanup = now;
        windows.entrySet().removeIf(e -> now - e.getValue().start >= e.getValue().lengthMs);
    }

    /**
     * Địa chỉ IP của client. Nếu ứng dụng chạy sau reverse proxy (Nginx, Render, Railway...), hãy đặt
     * server.forward-headers-strategy=native để getRemoteAddr() trả về IP thật thay vì IP của proxy.
     */
    public static String clientIp(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        return ip == null ? "unknown" : ip;
    }
}