package com.example.dinoenglish.config;

// Ghi chú: Đăng ký bộ chuyển đổi dữ liệu Role khi đọc từ MongoDB.

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;

@Configuration
public class MongoRoleConversionConfig {

    @Bean
    MongoCustomConversions mongoCustomConversions() {
        return MongoCustomConversions.create(adapter ->
                adapter.registerConverter(new QuotedRoleReadConverter()));
    }
}
