package com.example.dinoenglish.model;

// Ghi chú: Các trạng thái hoạt động của tài khoản người dùng.

public enum UserStatus {
    ACTIVE("Hoạt động"),
    BLOCKED("Bị khóa");

    private final String displayName;

    UserStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
