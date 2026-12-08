package com.example.dinoenglish.repository;

import com.example.dinoenglish.model.QuizQuestion;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

/**
 * Câu hỏi trắc nghiệm hiện được lưu NHÚNG trong Lesson.quizQuestions và thao tác qua QuizService + LessonRepository.
 * Các hàm truy vấn cũ bên dưới đã bị tắt vì QuizQuestion không còn trường "lesson" / "lessonId"
 * (Spring Data đọc tên hàm để tạo truy vấn, sai tên trường thì ứng dụng không khởi động được).
 */
@Repository
public interface QuizQuestionRepository extends MongoRepository<QuizQuestion, String> {

    // List<QuizQuestion> findByLessonOrderByOrderIndexAsc(Lesson lesson);
    // List<QuizQuestion> findByLessonIdOrderByOrderIndexAsc(String lessonId);
    // long countByLessonId(String lessonId);
}