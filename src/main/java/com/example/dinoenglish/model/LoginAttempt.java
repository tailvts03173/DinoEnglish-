package com.example.dinoenglish.model;

// Ghi chú: Lưu bộ đếm và thời điểm khóa tạm thời sau các lần đăng nhập thất bại.

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

/**
 * Số lần đăng nhập sai theo tên đăng nhập/email (viết thường). Id chính là khóa này.
 * lastFailedAt có TTL 1 ngày: không ai sai thêm trong 24h thì bản ghi tự bị MongoDB xóa.
 * (TTL chỉ hoạt động khi bật spring.data.mongodb.auto-index-creation=true.)
 */
@Document(collection = "login_attempts")
public class LoginAttempt {

    @Id
    private String id;

    private int failedCount;

    private LocalDateTime lockedUntil;

    @Indexed(expireAfterSeconds = 86400)
    private LocalDateTime lastFailedAt;

    public LoginAttempt() {
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public int getFailedCount() { return failedCount; }
    public void setFailedCount(int failedCount) { this.failedCount = failedCount; }

    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }

    public LocalDateTime getLastFailedAt() { return lastFailedAt; }
    public void setLastFailedAt(LocalDateTime lastFailedAt) { this.lastFailedAt = lastFailedAt; }
}
