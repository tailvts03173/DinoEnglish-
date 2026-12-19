package com.example.dinoenglish.config;

// Ghi chú: Chuẩn hóa giá trị Role bị bọc trong dấu nháy khi đọc MongoDB.

import com.example.dinoenglish.model.Role;
import org.springframework.core.convert.converter.Converter;
import org.springframework.data.convert.ReadingConverter;

/**
 * Accepts role values written with accidental surrounding quotes by older data-entry paths.
 */
@ReadingConverter
public class QuotedRoleReadConverter implements Converter<String, Role> {

    @Override
    public Role convert(String source) {
        if (source == null) {
            return null;
        }

        String normalized = source.trim();
        if (normalized.length() >= 2) {
            char first = normalized.charAt(0);
            char last = normalized.charAt(normalized.length() - 1);
            if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                normalized = normalized.substring(1, normalized.length() - 1).trim();
            }
        }
        return Role.valueOf(normalized);
    }
}
