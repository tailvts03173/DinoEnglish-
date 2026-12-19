package com.example.dinoenglish.repository;

// Ghi chú: Truy vấn các bản ghi đếm lần đăng nhập thất bại.

import com.example.dinoenglish.model.LoginAttempt;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LoginAttemptRepository extends MongoRepository<LoginAttempt, String> {
}
