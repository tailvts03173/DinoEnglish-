package com.example.dinoenglish.model;

// Ghi chú: Các vai trò dùng để phân quyền trong ứng dụng.

public enum Role {
    ADMIN("Quản trị viên"),
    MANAGER("Quản lí nội dung"),
    USER("Học viên");

    private final String displayName;

    Role(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
