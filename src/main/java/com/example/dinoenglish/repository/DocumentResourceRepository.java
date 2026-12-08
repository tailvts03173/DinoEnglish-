package com.example.dinoenglish.repository;

import com.example.dinoenglish.model.Course;
import com.example.dinoenglish.model.DocumentResource;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DocumentResourceRepository extends MongoRepository<DocumentResource, String> {

    List<DocumentResource> findAllByOrderByUploadedAtDesc();

    List<DocumentResource> findByCourseOrderByUploadedAtDesc(Course course);

    List<DocumentResource> findByFileTypeIgnoreCase(String fileType);
}