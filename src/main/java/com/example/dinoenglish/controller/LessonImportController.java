package com.example.dinoenglish.controller;

// Ghi chú: Nhận tệp Excel và điều phối xem trước, xác nhận nhập bài học.

import com.example.dinoenglish.model.Course;
import com.example.dinoenglish.service.CourseService;
import com.example.dinoenglish.service.ExcelImportService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/**
 * Nhập bài học / từ vựng / quiz từ Excel theo 2 bước:
 *  1) Tải file lên -> xem danh sách bài theo từng khóa, tick chọn bài cần nhập (hoặc "Chọn tất cả").
 *  2) Xác nhận -> chỉ các bài đã chọn được lưu.
 * Đường dẫn /manager/** đã được AuthInterceptor giới hạn cho ADMIN và MANAGER.
 */
@Controller
@RequestMapping("/manager")
public class LessonImportController {

    private static final long MAX_SIZE = 5L * 1024 * 1024;
    private static final String SESSION_FILE = "IMPORT_EXCEL_BYTES";
    private static final String VIEW = "manager/lesson-import";

    private final CourseService courseService;
    private final ExcelImportService importService;

    public LessonImportController(CourseService courseService, ExcelImportService importService) {
        this.courseService = courseService;
        this.importService = importService;
    }

    @GetMapping("/courses/{courseId}/lessons/import")
    public String form(@PathVariable("courseId") String courseId, HttpSession session, Model model) {
        Optional<Course> course = courseService.getCourseById(courseId);
        if (course.isEmpty()) return "redirect:/manager/courses";
        session.removeAttribute(SESSION_FILE);
        model.addAttribute("course", course.get());
        return VIEW;
    }

    /** Bước 1: nhận file, chỉ đọc và hiển thị bản xem trước. */
    @PostMapping("/courses/{courseId}/lessons/import")
    public String upload(@PathVariable("courseId") String courseId,
                         @RequestParam("file") MultipartFile file,
                         HttpSession session,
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
            try {
                byte[] data = file.getBytes();
                model.addAttribute("preview", importService.preview(course, new ByteArrayInputStream(data)));
                session.setAttribute(SESSION_FILE, data);
            } catch (Exception e) {
                model.addAttribute("errorMessage", "Không đọc được file. Hãy dùng đúng file mẫu (.xlsx). Chi tiết: " + e.getMessage());
            }
        }
        return VIEW;
    }

    /** Bước 2: lưu các bài đã tick. */
    @PostMapping("/courses/{courseId}/lessons/import/confirm")
    public String confirm(@PathVariable("courseId") String courseId,
                          @RequestParam(value = "selected", required = false) List<String> selected,
                          HttpSession session,
                          Model model) {
        Optional<Course> courseOpt = courseService.getCourseById(courseId);
        if (courseOpt.isEmpty()) return "redirect:/manager/courses";
        Course course = courseOpt.get();
        model.addAttribute("course", course);

        byte[] data = (byte[]) session.getAttribute(SESSION_FILE);
        if (data == null) {
            model.addAttribute("errorMessage", "Phiên làm việc đã hết hạn, vui lòng tải lại file Excel.");
            return VIEW;
        }
        try {
            if (selected == null || selected.isEmpty()) {
                model.addAttribute("errorMessage", "Bạn chưa chọn bài học nào để nhập!");
                model.addAttribute("preview", importService.preview(course, new ByteArrayInputStream(data)));
                return VIEW;
            }
            model.addAttribute("result", importService.importSelected(course, new ByteArrayInputStream(data), new HashSet<>(selected)));
            session.removeAttribute(SESSION_FILE);
        } catch (Exception e) {
            model.addAttribute("errorMessage", "Không nhập được: " + e.getMessage());
        }
        return VIEW;
    }

    @GetMapping("/lessons/import-template")
    public ResponseEntity<byte[]> template() throws IOException {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mau_import_bai_hoc.xlsx\"")
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(importService.buildTemplate());
    }
}