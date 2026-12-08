package com.example.dinoenglish.repository;

import com.example.dinoenglish.model.Lesson;
import com.example.dinoenglish.model.QuizQuestion;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuizQuestionRepository extends MongoRepository<QuizQuestion, String> {

    List<QuizQuestion> findByLessonOrderByOrderIndexAsc(Lesson lesson);

    List<QuizQuestion> findByLessonIdOrderByOrderIndexAsc(String lessonId);

    long countByLessonId(String lessonId);
}