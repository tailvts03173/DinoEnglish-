package com.example.dinoenglish.repository;

// Ghi chú: Repository dự phòng cho tài liệu; tài liệu hiện được nhúng trong khóa học.

import com.example.dinoenglish.model.DocumentResource;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Tài liệu hiện được lưu NHÚNG trong Course.documents và thao tác qua DocumentService + CourseRepository.
 * Hàm findByCourse... đã bị tắt vì DocumentResource không có trường "course" để lưu (chỉ để giao diện dùng),
 * Spring Data sẽ báo lỗi và làm ứng dụng không khởi động được.
 */
@Repository
public interface DocumentResourceRepository extends MongoRepository<DocumentResource, String> {

    // List<DocumentResource> findByCourseOrderByUploadedAtDesc(Course course);

    List<DocumentResource> findAllByOrderByUploadedAtDesc();

    List<DocumentResource> findByFileTypeIgnoreCase(String fileType);
}
