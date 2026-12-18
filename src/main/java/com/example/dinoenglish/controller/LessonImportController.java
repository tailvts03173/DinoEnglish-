package com.example.dinoenglish.controller;

import com.example.dinoenglish.model.Course;
import com.example.dinoenglish.service.CourseService;
import com.example.dinoenglish.service.ExcelImportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/** Nhập bài học / từ vựng / quiz hàng loạt từ Excel. Đường dẫn /manager/** đã được AuthInterceptor giới hạn cho ADMIN và MANAGER. */
@Controller
@RequestMapping("/manager")
public class LessonImportController {

    private static final long MAX_SIZE = 5L * 1024 * 1024;

    private final CourseService courseService;
    private final ExcelImportService importService;

    public LessonImportController(CourseService courseService, ExcelImportService importService) {
        this.courseService = courseService;
        this.importService = importService;
    }

    @GetMapping("/courses/{courseId}/lessons/import")
    public String form(@PathVariable("courseId") String courseId, Model model) {
        Optional<Course> course = courseService.getCourseById(courseId);
        if (course.isEmpty()) return "redirect:/manager/courses";
        model.addAttribute("course", course.get());
        return "manager/lesson-import";
    }

    @PostMapping("/courses/{courseId}/lessons/import")
    public String upload(@PathVariable("courseId") String courseId,
                         @RequestParam("file") MultipartFile file,
                         Model model) {
        Optional<Course> courseOpt = courseService.getCourseById(courseId);
        if (courseOpt.isEmpty()) return "redirect:/manager/courses";
        Course course = courseOpt.get();
        model.addAttribute("course", course);

        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (file.isEmpty()) {
            model.addAttribute("errorMessage", "Bạn chưa chọn file Excel!");
        } else if (!name.endsWith(".xlsx")) {
            model.addAttribute("errorMessage", "Chỉ nhận file Excel định dạng .xlsx (Excel 2007 trở lên).");
        } else if (file.getSize() > MAX_SIZE) {
            model.addAttribute("errorMessage", "File quá lớn (tối đa 5 MB).");
        } else {
            try (InputStream in = file.getInputStream()) {
                model.addAttribute("result", importService.importLessons(course, in));
            } catch (Exception e) {
                model.addAttribute("errorMessage", "Không đọc được file. Hãy dùng đúng file mẫu (.xlsx). Chi tiết: " + e.getMessage());
            }
        }
        return "manager/lesson-import";
    }

    @GetMapping("/lessons/import-template")
    public ResponseEntity<byte[]> template() throws IOException {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mau_import_bai_hoc.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(importService.buildTemplate());
    }
}