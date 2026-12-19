package com.example.dinoenglish.service;

// Ghi chú: Đọc, kiểm tra và nhập nội dung bài học từ bảng tính Excel.

import com.example.dinoenglish.model.Course;
import com.example.dinoenglish.model.CourseLevel;
import com.example.dinoenglish.model.Lesson;
import com.example.dinoenglish.model.LessonType;
import com.example.dinoenglish.model.QuizQuestion;
import com.example.dinoenglish.model.Vocabulary;
import com.example.dinoenglish.util.UrlUtil;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.*;

/**
 * Nhập hàng loạt bài học + từ vựng + câu hỏi từ Excel (.xlsx).
 *  - Tìm sheet theo TÊN: "Bài học", "Từ vựng", "Câu hỏi" (hoặc "Quiz"); sheet "Hướng dẫn" bị bỏ qua.
 *  - Tìm cột theo TIÊU ĐỀ cột (không phân biệt hoa thường, dấu, thứ tự cột).
 *  - Cột "Khóa": ghi tên khóa hoặc trình độ (A1, A2, B1, B2) để bài tự vào đúng khóa.
 *    Dòng không ghi Khóa sẽ vào khóa đang mở trên trang nhập.
 *  - Từ vựng / câu hỏi gắn vào bài theo (Khóa + Tên bài). Nhập lại cùng file không bị trùng.
 */
@Service
public class ExcelImportService {

    public record Result(int lessonsCreated, int vocabAdded, int quizAdded, List<String> messages) {}

    /** Một bài học đọc được từ file (chưa lưu). key = "idKhóa|tên bài chuẩn hóa", dùng để người quản lý tick chọn. */
    public record LessonPreview(String key, String title, String type, int order, int xp, int vocab, int quiz) {}

    /** Các bài của một khóa + các bài đã có sẵn trong khóa đó (bị bỏ qua). */
    public record CoursePreview(String courseId, String courseTitle, List<LessonPreview> lessons, List<String> existing) {}

    public record Preview(List<CoursePreview> courses, List<String> messages) {
        public int totalLessons() {
            int n = 0;
            for (CoursePreview c : courses) n += c.lessons().size();
            return n;
        }
    }

    private static final int MAX_ROWS = 3000;
    private final DataFormatter fmt = new DataFormatter();
    private final LessonService lessonService;
    private final CourseService courseService;

    public ExcelImportService(LessonService lessonService, CourseService courseService) {
        this.lessonService = lessonService;
        this.courseService = courseService;
    }

    // ============================== NHẬP ==============================
    /** Bước 1: đọc file và liệt kê bài học theo khóa để chọn. KHÔNG ghi vào cơ sở dữ liệu. */
    public Preview preview(Course defaultCourse, InputStream in) throws IOException {
        Run run = new Run(defaultCourse, courseService.getAllCourses(), null);
        parse(run, in);
        Map<String, List<LessonPreview>> lessonsBy = new LinkedHashMap<>();
        Map<String, List<String>> existingBy = new LinkedHashMap<>();
        for (Lesson l : run.createdList) {
            lessonsBy.computeIfAbsent(l.getCourseId(), k -> new ArrayList<>()).add(new LessonPreview(
                    l.getCourseId() + "|" + norm(l.getTitle()), l.getTitle(), l.getLessonType().getTitle(),
                    l.getOrderIndex(), l.getXpReward(), l.getVocabularies().size(), l.getQuizQuestions().size()));
        }
        for (String[] e : run.existing) existingBy.computeIfAbsent(e[0], k -> new ArrayList<>()).add(e[1]);
        Set<String> ids = new LinkedHashSet<>(lessonsBy.keySet());
        ids.addAll(existingBy.keySet());
        List<CoursePreview> courses = new ArrayList<>();
        for (String id : ids) {
            courses.add(new CoursePreview(id, run.courseTitles.getOrDefault(id, id),
                    lessonsBy.getOrDefault(id, List.of()), existingBy.getOrDefault(id, List.of())));
        }
        return new Preview(courses, run.msg);
    }

    /** Bước 2: chỉ nhập các bài có key nằm trong selected (null = nhập tất cả). */
    public Result importSelected(Course defaultCourse, InputStream in, Set<String> selected) throws IOException {
        Run run = new Run(defaultCourse, courseService.getAllCourses(), selected);
        parse(run, in);
        int created = 0;
        for (Lesson l : run.touched) {
            try {
                boolean emptyQuiz = l.getLessonType() == LessonType.QUIZ
                        && (l.getQuizQuestions() == null || l.getQuizQuestions().isEmpty());
                lessonService.saveLesson(l);
                if (run.created.contains(l)) created++;
                if (emptyQuiz) {
                    run.msg.add("Bài kiểm tra \"" + l.getTitle()
                            + "\" chưa có câu hỏi nên đã được lưu ở trạng thái ẩn.");
                }
            } catch (Exception e) {
                run.msg.add("Không lưu được bài \"" + l.getTitle() + "\": " + e.getMessage());
            }
        }
        return new Result(created, run.vocab, run.quiz, run.msg);
    }

    public Result importLessons(Course defaultCourse, InputStream in) throws IOException {
        return importSelected(defaultCourse, in, null);
    }

    private void parse(Run run, InputStream in) throws IOException {
        try (Workbook wb = WorkbookFactory.create(in)) {
            Sheet sLesson = null, sVocab = null, sQuiz = null;
            for (Sheet s : wb) {
                String n = norm(s.getSheetName());
                if (n.contains("huong dan")) continue;
                if (sLesson == null && n.startsWith("bai hoc")) sLesson = s;
                else if (sVocab == null && n.startsWith("tu vung")) sVocab = s;
                else if (sQuiz == null && (n.startsWith("cau hoi") || n.startsWith("quiz") || n.contains("trac nghiem"))) sQuiz = s;
            }
            if (sLesson == null && sVocab == null && sQuiz == null) {
                run.msg.add("Không tìm thấy sheet nào tên \"Bài học\", \"Từ vựng\" hoặc \"Câu hỏi\" trong file.");
            }
            if (sLesson != null) readLessons(run, sLesson);
            if (sVocab != null) readVocab(run, sVocab);
            if (sQuiz != null) readQuiz(run, sQuiz);
        }
    }

    // ---------- Sheet: bài học ----------
    private void readLessons(Run run, Sheet s) {
        String[] k = headerKeys(s);
        int cKhoa = col(k, "khoa"), cOrder = col(k, "thu tu"), cTitle = col(k, "tieu de", "tieu de bai hoc", "ten bai hoc"),
            cDesc = col(k, "mo ta"), cType = col(k, "loai bai gia tri", "loai bai"), cXp = col(k, "xp"),
            cContent = col(k, "noi dung"), cAudio = col(k, "audio url"), cVideo = col(k, "video url"), cActive = col(k, "hien thi");
        if (cTitle < 0) { run.msg.add("Sheet \"" + s.getSheetName() + "\": thiếu cột \"Tiêu đề\"."); return; }
        for (int i = 1; i <= Math.min(s.getLastRowNum(), MAX_ROWS); i++) {
            Row r = s.getRow(i);
            if (isBlank(r, k.length)) continue;
            String where = "Bài học, dòng " + (i + 1) + ": ";
            try {
                String title = get(r, cTitle);
                if (title.isEmpty()) throw new IllegalArgumentException("thiếu tiêu đề bài học");
                Course c = run.course(get(r, cKhoa));
                Map<String, Lesson> map = run.lessonsOf(c);
                if (map.containsKey(norm(title))) {
                    run.existing.add(new String[]{c.getId(), title});
                    continue;
                }
                LessonType type = parseType(get(r, cType));
                if (type == null) throw new IllegalArgumentException("loại bài \"" + get(r, cType) + "\" không hợp lệ");
                Integer order = intOrNull(get(r, cOrder), "thứ tự");
                String lessonKey = c.getId() + "|" + norm(title);
                if (run.selected != null && !run.selected.contains(lessonKey)) {
                    run.unselected.add(lessonKey);
                    continue;
                }
                int mx = run.maxOrder.getOrDefault(c.getId(), 0);
                if (order == null) order = mx + 1;
                run.maxOrder.put(c.getId(), Math.max(mx, order));
                Integer xp = intOrNull(get(r, cXp), "XP");
                if (xp == null) xp = 20;
                if (xp < 0) throw new IllegalArgumentException("XP không được âm");

                Lesson l = new Lesson();
                l.setCourseId(c.getId());
                l.setTitle(title);
                l.setLessonType(type);
                l.setOrderIndex(order);
                l.setXpReward(xp);
                l.setDescription(emptyToNull(get(r, cDesc)));
                l.setContent(emptyToNull(get(r, cContent)));
                l.setAudioUrl(emptyToNull(UrlUtil.safeUrl(get(r, cAudio))));
                l.setVideoUrl(emptyToNull(UrlUtil.safeUrl(get(r, cVideo))));
                l.setActive(parseActive(get(r, cActive)));
                l.setVocabularies(new ArrayList<>());
                l.setQuizQuestions(new ArrayList<>());
                map.put(norm(title), l);
                run.created.add(l);
                run.createdList.add(l);
                run.touched.add(l);
            } catch (IllegalArgumentException e) {
                run.msg.add(where + e.getMessage());
            }
        }
    }

    // ---------- Sheet: từ vựng ----------
    private void readVocab(Run run, Sheet s) {
        String[] k = headerKeys(s);
        int cKhoa = col(k, "khoa"), cLesson = col(k, "bai", "ten bai hoc"), cWord = col(k, "tu", "tu tieng anh"),
            cPhon = col(k, "phien am"), cPos = col(k, "tu loai"), cMean = col(k, "nghia tieng viet", "nghia"),
            cExEn = col(k, "vi du en", "cau vi du en"), cExVi = col(k, "vi du vi", "cau vi du vi"),
            cImg = col(k, "anh url", "link hinh anh"), cAudio = col(k, "audio url");
        if (cLesson < 0 || cWord < 0 || cMean < 0) { run.msg.add("Sheet \"" + s.getSheetName() + "\": thiếu cột Bài / Từ / Nghĩa."); return; }
        for (int i = 1; i <= Math.min(s.getLastRowNum(), MAX_ROWS); i++) {
            Row r = s.getRow(i);
            if (isBlank(r, k.length)) continue;
            String where = "Từ vựng, dòng " + (i + 1) + ": ";
            try {
                Course c = run.course(get(r, cKhoa));
                if (run.unselected.contains(c.getId() + "|" + norm(get(r, cLesson)))) continue;
                Lesson l = run.lessonsOf(c).get(norm(get(r, cLesson)));
                if (l == null) throw new IllegalArgumentException("không tìm thấy bài \"" + get(r, cLesson) + "\" trong khóa " + c.getTitle());
                if (!run.created.contains(l)) continue;   // bài đã có sẵn trong khóa: không thêm vào
                String word = get(r, cWord), meaning = get(r, cMean);
                if (word.isEmpty() || meaning.isEmpty()) throw new IllegalArgumentException("thiếu từ tiếng Anh hoặc nghĩa tiếng Việt");
                if (l.getVocabularies() == null) l.setVocabularies(new ArrayList<>());
                boolean dup = l.getVocabularies().stream().anyMatch(v -> v.getWord() != null && v.getWord().equalsIgnoreCase(word));
                if (dup) { run.msg.add(where + "từ \"" + word + "\" đã có trong bài, bỏ qua."); continue; }
                Vocabulary v = new Vocabulary();
                v.setWord(word);
                v.setPhonetic(emptyToNull(get(r, cPhon)));
                v.setPartOfSpeech(emptyToNull(get(r, cPos)));
                v.setMeaningVi(meaning);
                v.setExampleEn(emptyToNull(get(r, cExEn)));
                v.setExampleVi(emptyToNull(get(r, cExVi)));
                v.setImageUrl(emptyToNull(UrlUtil.safeUrl(get(r, cImg))));
                v.setAudioUrl(emptyToNull(UrlUtil.safeUrl(get(r, cAudio))));
                l.getVocabularies().add(v);
                run.touched.add(l);
                run.vocab++;
            } catch (IllegalArgumentException e) {
                run.msg.add(where + e.getMessage());
            }
        }
    }

    // ---------- Sheet: câu hỏi ----------
    private void readQuiz(Run run, Sheet s) {
        String[] k = headerKeys(s);
        int cKhoa = col(k, "khoa"), cLesson = col(k, "bai", "ten bai hoc"), cStt = col(k, "stt"), cQ = col(k, "cau hoi"),
            cA = col(k, "dap an a"), cB = col(k, "dap an b"), cC = col(k, "dap an c"), cD = col(k, "dap an d"),
            cCorrect = col(k, "dap an dung"), cExp = col(k, "giai thich");
        if (cLesson < 0 || cQ < 0 || cA < 0 || cB < 0 || cCorrect < 0) {
            run.msg.add("Sheet \"" + s.getSheetName() + "\": thiếu cột Bài / Câu hỏi / Đáp án A, B / Đáp án đúng."); return;
        }
        for (int i = 1; i <= Math.min(s.getLastRowNum(), MAX_ROWS); i++) {
            Row r = s.getRow(i);
            if (isBlank(r, k.length)) continue;
            String where = "Câu hỏi, dòng " + (i + 1) + ": ";
            try {
                Course c = run.course(get(r, cKhoa));
                if (run.unselected.contains(c.getId() + "|" + norm(get(r, cLesson)))) continue;
                Lesson l = run.lessonsOf(c).get(norm(get(r, cLesson)));
                if (l == null) throw new IllegalArgumentException("không tìm thấy bài \"" + get(r, cLesson) + "\" trong khóa " + c.getTitle());
                if (!run.created.contains(l)) continue;   // bài đã có sẵn trong khóa: không thêm vào
                String question = get(r, cQ), a = get(r, cA), b = get(r, cB), cc = get(r, cC), d = get(r, cD);
                String correct = get(r, cCorrect).toUpperCase(Locale.ROOT);
                if (question.isEmpty() || a.isEmpty() || b.isEmpty()) throw new IllegalArgumentException("thiếu câu hỏi hoặc đáp án A/B");
                if (!correct.matches("[ABCD]")) throw new IllegalArgumentException("đáp án đúng phải là A, B, C hoặc D");
                if ((correct.equals("C") && cc.isEmpty()) || (correct.equals("D") && d.isEmpty()))
                    throw new IllegalArgumentException("đáp án đúng " + correct + " đang để trống");
                if (l.getQuizQuestions() == null) l.setQuizQuestions(new ArrayList<>());
                boolean dup = l.getQuizQuestions().stream().anyMatch(q -> norm(q.getQuestion()).equals(norm(question)));
                if (dup) { run.msg.add(where + "câu hỏi đã có trong bài, bỏ qua."); continue; }
                QuizQuestion q = new QuizQuestion();
                q.setQuestion(question);
                q.setOptionA(a);
                q.setOptionB(b);
                q.setOptionC(emptyToNull(cc));
                q.setOptionD(emptyToNull(d));
                q.setCorrectOption(correct);
                q.setExplanation(emptyToNull(get(r, cExp)));
                Integer stt = null;
                try { stt = intOrNull(get(r, cStt), "STT"); } catch (IllegalArgumentException ignored) { }
                q.setOrderIndex(stt != null && stt > 0 ? stt : l.getQuizQuestions().size() + 1);
                l.getQuizQuestions().add(q);
                run.touched.add(l);
                run.quiz++;
            } catch (IllegalArgumentException e) {
                run.msg.add(where + e.getMessage());
            }
        }
    }

    // ============================== TRẠNG THÁI MỘT LẦN NHẬP ==============================
    private final class Run {
        final Course defaultCourse;
        final List<Course> all;
        final List<String> msg = new ArrayList<>();
        final Map<String, Course> courseCache = new HashMap<>();
        final Map<String, Map<String, Lesson>> lessons = new HashMap<>();
        final Map<String, Integer> maxOrder = new HashMap<>();
        final Set<Lesson> touched = new LinkedHashSet<>();
        final Set<Lesson> created = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Lesson> createdList = new ArrayList<>();
        final List<String[]> existing = new ArrayList<>();
        final Set<String> unselected = new HashSet<>();
        final Map<String, String> courseTitles = new HashMap<>();
        final Set<String> selected;   // null = chọn tất cả
        int vocab, quiz;

        Run(Course defaultCourse, List<Course> all, Set<String> selected) {
            this.defaultCourse = defaultCourse;
            this.all = all;
            this.selected = selected;
        }

        Course course(String khoa) {
            String k = norm(khoa);
            if (k.isEmpty()) {
                if (defaultCourse == null) throw new IllegalArgumentException("thiếu tên khóa");
                courseTitles.put(defaultCourse.getId(), defaultCourse.getTitle());
                return defaultCourse;
            }
            Course c = courseCache.get(k);
            if (c == null) {
                c = findCourse(khoa, k);
                courseCache.put(k, c);
            }
            courseTitles.put(c.getId(), c.getTitle());
            return c;
        }

        Course findCourse(String raw, String k) {
            for (Course c : all) if (norm(c.getTitle()).equals(k)) return c;
            CourseLevel lv = levelOf(k);
            if (lv == null) throw new IllegalArgumentException("không nhận ra khóa \"" + raw + "\" (hãy ghi tên khóa hoặc trình độ A1/A2/B1/B2)");
            List<Course> same = new ArrayList<>();
            for (Course c : all) if (c.getLevel() == lv) same.add(c);
            if (same.size() == 1) return same.get(0);
            if (same.isEmpty()) throw new IllegalArgumentException("chưa có khóa học trình độ " + lv.getTitle());
            if (defaultCourse != null && defaultCourse.getLevel() == lv) return defaultCourse;
            throw new IllegalArgumentException("có nhiều khóa trình độ " + lv.getTitle() + ", hãy ghi đúng tên khóa");
        }

        Map<String, Lesson> lessonsOf(Course c) {
            Map<String, Lesson> m = lessons.get(c.getId());
            if (m == null) {
                m = new HashMap<>();
                int mx = 0;
                for (Lesson l : lessonService.getLessonsByCourseId(c.getId())) {
                    m.put(norm(l.getTitle()), l);
                    if (l.getOrderIndex() != null) mx = Math.max(mx, l.getOrderIndex());
                }
                lessons.put(c.getId(), m);
                maxOrder.put(c.getId(), mx);
            }
            return m;
        }
    }

    // ============================== FILE MẪU ==============================
    public byte[] buildTemplate() throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle head = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Sheet s1 = wb.createSheet("Bài học");
            addRow(s1, head, "Khóa", "Thứ tự", "Tiêu đề", "Mô tả", "Loại bài", "XP", "Nội dung", "Audio URL", "Video URL", "Hiển thị");
            addRow(s1, null, "A1", "1", "Bài 1: Chào hỏi", "Các câu chào hỏi cơ bản", "Từ vựng", "20", "Hello, Hi, Good morning...", "", "", "Có");
            addRow(s1, null, "A1", "2", "Bài 2: Kiểm tra", "Trắc nghiệm tổng hợp", "Kiểm tra trắc nghiệm", "30", "", "", "", "Có");
            dropdown(s1, 4, Arrays.stream(LessonType.values()).map(LessonType::getTitle).toArray(String[]::new));

            Sheet s2 = wb.createSheet("Từ vựng");
            addRow(s2, head, "Khóa", "Bài", "Từ", "Phiên âm", "Từ loại", "Nghĩa tiếng Việt", "Ví dụ (EN)", "Ví dụ (VI)", "Ảnh URL", "Audio URL");
            addRow(s2, null, "A1", "Bài 1: Chào hỏi", "hello", "/həˈləʊ/", "interjection", "xin chào", "Hello, how are you?", "Xin chào, bạn khỏe không?", "", "");
            addRow(s2, null, "A1", "Bài 1: Chào hỏi", "goodbye", "/ˌɡʊdˈbaɪ/", "interjection", "tạm biệt", "Goodbye, see you tomorrow.", "Tạm biệt, hẹn gặp ngày mai.", "", "");

            Sheet s3 = wb.createSheet("Câu hỏi");
            addRow(s3, head, "Khóa", "Bài", "STT", "Câu hỏi", "Đáp án A", "Đáp án B", "Đáp án C", "Đáp án D", "Đáp án đúng", "Giải thích");
            addRow(s3, null, "A1", "Bài 2: Kiểm tra", "1", "\"Hello\" nghĩa là gì?", "Tạm biệt", "Xin chào", "Cảm ơn", "Xin lỗi", "B", "Hello = xin chào.");
            dropdown(s3, 8, new String[]{"A", "B", "C", "D"});

            for (Sheet s : new Sheet[]{s1, s2, s3}) for (int c = 0; c < 10; c++) s.setColumnWidth(c, 6000);
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ============================== TIỆN ÍCH ==============================
    private static void addRow(Sheet s, CellStyle style, String... values) {
        Row r = s.createRow(s.getPhysicalNumberOfRows());
        for (int i = 0; i < values.length; i++) {
            Cell c = r.createCell(i);
            c.setCellValue(values[i]);
            if (style != null) c.setCellStyle(style);
        }
    }

    private static void dropdown(Sheet s, int col, String[] items) {
        DataValidationHelper h = s.getDataValidationHelper();
        DataValidation v = h.createValidation(h.createExplicitListConstraint(items), new CellRangeAddressList(1, 1000, col, col));
        v.setShowErrorBox(true);
        s.addValidationData(v);
    }

    /** Tiêu đề cột ở dòng đầu, đã chuẩn hóa (không dấu, chữ thường). */
    private String[] headerKeys(Sheet s) {
        Row h = s.getRow(s.getFirstRowNum());
        int n = h == null ? 0 : Math.max(h.getLastCellNum(), 0);
        String[] keys = new String[n];
        for (int i = 0; i < n; i++) keys[i] = norm(h.getCell(i) == null ? "" : fmt.formatCellValue(h.getCell(i)));
        return keys;
    }

    /** Tìm cột theo danh sách tên (khớp hoàn toàn trước, rồi khớp phần đầu). -1 nếu không có. */
    private static int col(String[] keys, String... aliases) {
        for (String a : aliases) for (int i = 0; i < keys.length; i++) if (keys[i].equals(a)) return i;
        for (String a : aliases) for (int i = 0; i < keys.length; i++) if (keys[i].startsWith(a + " ")) return i;
        return -1;
    }

    private boolean isBlank(Row r, int cols) {
        if (r == null) return true;
        for (int i = 0; i < cols; i++) if (!get(r, i).isEmpty()) return false;
        return true;
    }

    private String get(Row r, int col) {
        if (r == null || col < 0) return "";
        Cell c = r.getCell(col);
        return c == null ? "" : fmt.formatCellValue(c).trim();
    }

    /** Bỏ dấu, chữ thường, chỉ giữ chữ và số: "Đáp án đúng (A/B)" -> "dap an dung a b". */
    private static String norm(String s) {
        if (s == null) return "";
        String t = Normalizer.normalize(s.trim().replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return t.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static CourseLevel levelOf(String normalized) {
        for (String w : normalized.split(" ")) {
            switch (w) {
                case "a1": case "beginner": return CourseLevel.BEGINNER_A1;
                case "a2": case "elementary": return CourseLevel.ELEMENTARY_A2;
                case "b1": case "intermediate": return CourseLevel.INTERMEDIATE_B1;
                case "b2": case "advanced": return CourseLevel.ADVANCED_B2;
                default: break;
            }
        }
        return null;
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Integer intOrNull(String s, String label) {
        if (s == null || s.isBlank()) return null;
        try {
            return Integer.parseInt(s.trim().replaceAll("\\.0+$", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " \"" + s + "\" không phải số nguyên");
        }
    }

    private static LessonType parseType(String s) {
        if (s == null || s.isBlank()) return LessonType.VOCABULARY;
        String t = s.trim();
        for (LessonType lt : LessonType.values()) {
            if (lt.name().equalsIgnoreCase(t) || lt.getTitle().equalsIgnoreCase(t)) return lt;
        }
        return null;
    }

    private static boolean parseActive(String s) {
        String t = norm(s);
        return !(t.equals("khong") || t.equals("no") || t.equals("false") || t.equals("0") || t.equals("an"));
    }
}
