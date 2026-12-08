package com.example.dinoenglish.repository;

import com.example.dinoenglish.model.LoginAttempt;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface LoginAttemptRepository extends MongoRepository<LoginAttempt, String> {
}
