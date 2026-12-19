package com.example.dinoenglish.repository;

// Ghi chú: Repository cho câu hỏi trắc nghiệm; nội dung hiện được nhúng trong bài học.

import com.example.dinoenglish.model.QuizQuestion;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface QuizQuestionRepository extends MongoRepository<QuizQuestion, String> {

    // List<QuizQuestion> findByLessonOrderByOrderIndexAsc(Lesson lesson);
    // List<QuizQuestion> findByLessonIdOrderByOrderIndexAsc(String lessonId);
    // long countByLessonId(String lessonId);
}
