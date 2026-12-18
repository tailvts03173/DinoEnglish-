package com.example.dinoenglish.service;

import com.example.dinoenglish.model.Course;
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
import java.util.*;

/**
 * Nhập hàng loạt bài học từ file Excel (.xlsx) gồm 3 sheet:
 *  1) Bai hoc   2) Tu vung   3) Quiz
 * Từ vựng / quiz được gắn vào bài học theo TÊN BÀI HỌC (không phân biệt hoa thường).
 * Nhập lại cùng một file không bị trùng: bài, từ vựng, câu hỏi đã có sẽ được bỏ qua.
 */
@Service
public class ExcelImportService {

    public record Result(int lessonsCreated, int vocabAdded, int quizAdded, List<String> messages) {}

    private static final int MAX_ROWS = 2000;
    private final DataFormatter fmt = new DataFormatter();
    private final LessonService lessonService;

    public ExcelImportService(LessonService lessonService) {
        this.lessonService = lessonService;
    }

    // ============================== NHẬP ==============================
    public Result importLessons(Course course, InputStream in) throws IOException {
        List<String> msg = new ArrayList<>();
        Map<String, Lesson> byTitle = new HashMap<>();
        Set<Lesson> newOnes = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Lesson> touched = new LinkedHashSet<>();
        int maxOrder = 0;
        for (Lesson l : lessonService.getLessonsByCourseId(course.getId())) {
            byTitle.put(key(l.getTitle()), l);
            if (l.getOrderIndex() != null) maxOrder = Math.max(maxOrder, l.getOrderIndex());
        }
        int vocab = 0, quiz = 0;

        try (Workbook wb = WorkbookFactory.create(in)) {

            // ---------- Sheet 1: bài học ----------
            Sheet s1 = sheet(wb, 0);
            if (s1 != null) {
                for (int i = 1; i <= Math.min(s1.getLastRowNum(), MAX_ROWS); i++) {
                    Row r = s1.getRow(i);
                    if (isBlank(r, 9)) continue;
                    String where = "Sheet Bài học, dòng " + (i + 1) + ": ";
                    try {
                        String title = str(r, 0);
                        if (title.isEmpty()) throw new IllegalArgumentException("thiếu tiêu đề bài học");
                        if (byTitle.containsKey(key(title))) {
                            msg.add(where + "bài \"" + title + "\" đã tồn tại, bỏ qua.");
                            continue;
                        }
                        LessonType type = parseType(str(r, 1));
                        if (type == null) throw new IllegalArgumentException("loại bài \"" + str(r, 1) + "\" không hợp lệ");
                        Integer order = intOrNull(str(r, 2), "thứ tự");
                        if (order == null) order = maxOrder + 1;
                        maxOrder = Math.max(maxOrder, order);
                        Integer xp = intOrNull(str(r, 3), "XP");
                        if (xp == null) xp = 20;
                        if (xp < 0) throw new IllegalArgumentException("XP không được âm");

                        Lesson l = new Lesson();
                        l.setCourseId(course.getId());
                        l.setTitle(title);
                        l.setLessonType(type);
                        l.setOrderIndex(order);
                        l.setXpReward(xp);
                        l.setDescription(emptyToNull(str(r, 4)));
                        l.setContent(emptyToNull(str(r, 5)));
                        l.setAudioUrl(emptyToNull(UrlUtil.safeUrl(str(r, 6))));
                        l.setVideoUrl(emptyToNull(UrlUtil.safeUrl(str(r, 7))));
                        l.setActive(parseActive(str(r, 8)));
                        l.setVocabularies(new ArrayList<>());
                        l.setQuizQuestions(new ArrayList<>());
                        byTitle.put(key(title), l);
                        newOnes.add(l);
                        touched.add(l);
                    } catch (IllegalArgumentException e) {
                        msg.add(where + e.getMessage());
                    }
                }
            }

            // ---------- Sheet 2: từ vựng ----------
            Sheet s2 = sheet(wb, 1);
            if (s2 != null) {
                for (int i = 1; i <= Math.min(s2.getLastRowNum(), MAX_ROWS); i++) {
                    Row r = s2.getRow(i);
                    if (isBlank(r, 8)) continue;
                    String where = "Sheet Từ vựng, dòng " + (i + 1) + ": ";
                    try {
                        Lesson l = byTitle.get(key(str(r, 0)));
                        if (l == null) throw new IllegalArgumentException("không tìm thấy bài học \"" + str(r, 0) + "\"");
                        String word = str(r, 1), meaning = str(r, 4);
                        if (word.isEmpty() || meaning.isEmpty()) throw new IllegalArgumentException("thiếu từ tiếng Anh hoặc nghĩa tiếng Việt");
                        if (l.getVocabularies() == null) l.setVocabularies(new ArrayList<>());
                        boolean dup = l.getVocabularies().stream().anyMatch(v -> v.getWord() != null && v.getWord().equalsIgnoreCase(word));
                        if (dup) { msg.add(where + "từ \"" + word + "\" đã có trong bài, bỏ qua."); continue; }
                        Vocabulary v = new Vocabulary();
                        v.setWord(word);
                        v.setPhonetic(emptyToNull(str(r, 2)));
                        v.setPartOfSpeech(emptyToNull(str(r, 3)));
                        v.setMeaningVi(meaning);
                        v.setExampleEn(emptyToNull(str(r, 5)));
                        v.setExampleVi(emptyToNull(str(r, 6)));
                        v.setImageUrl(emptyToNull(UrlUtil.safeUrl(str(r, 7))));
                        l.getVocabularies().add(v);
                        touched.add(l);
                        vocab++;
                    } catch (IllegalArgumentException e) {
                        msg.add(where + e.getMessage());
                    }
                }
            }

            // ---------- Sheet 3: quiz ----------
            Sheet s3 = sheet(wb, 2);
            if (s3 != null) {
                for (int i = 1; i <= Math.min(s3.getLastRowNum(), MAX_ROWS); i++) {
                    Row r = s3.getRow(i);
                    if (isBlank(r, 8)) continue;
                    String where = "Sheet Quiz, dòng " + (i + 1) + ": ";
                    try {
                        Lesson l = byTitle.get(key(str(r, 0)));
                        if (l == null) throw new IllegalArgumentException("không tìm thấy bài học \"" + str(r, 0) + "\"");
                        String question = str(r, 1), a = str(r, 2), b = str(r, 3), c = str(r, 4), d = str(r, 5);
                        String correct = str(r, 6).toUpperCase(Locale.ROOT);
                        if (question.isEmpty() || a.isEmpty() || b.isEmpty()) throw new IllegalArgumentException("thiếu câu hỏi hoặc đáp án A/B");
                        if (!correct.matches("[ABCD]")) throw new IllegalArgumentException("đáp án đúng phải là A, B, C hoặc D");
                        if ((correct.equals("C") && c.isEmpty()) || (correct.equals("D") && d.isEmpty()))
                            throw new IllegalArgumentException("đáp án đúng " + correct + " đang để trống");
                        if (l.getQuizQuestions() == null) l.setQuizQuestions(new ArrayList<>());
                        boolean dup = l.getQuizQuestions().stream().anyMatch(q -> key(q.getQuestion()).equals(key(question)));
                        if (dup) { msg.add(where + "câu hỏi đã có trong bài, bỏ qua."); continue; }
                        QuizQuestion q = new QuizQuestion();
                        q.setQuestion(question);
                        q.setOptionA(a);
                        q.setOptionB(b);
                        q.setOptionC(emptyToNull(c));
                        q.setOptionD(emptyToNull(d));
                        q.setCorrectOption(correct);
                        q.setExplanation(emptyToNull(str(r, 7)));
                        q.setOrderIndex(l.getQuizQuestions().size() + 1);
                        l.getQuizQuestions().add(q);
                        touched.add(l);
                        quiz++;
                    } catch (IllegalArgumentException e) {
                        msg.add(where + e.getMessage());
                    }
                }
            }
        }

        // ---------- Lưu mỗi bài một lần ----------
        int created = 0;
        for (Lesson l : touched) {
            try {
                lessonService.saveLesson(l);
                if (newOnes.contains(l)) created++;
            } catch (Exception e) {
                msg.add("Không lưu được bài \"" + l.getTitle() + "\": " + e.getMessage());
            }
        }
        return new Result(created, vocab, quiz, msg);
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

            Sheet s1 = wb.createSheet("Bai hoc");
            row(s1, head, "Tiêu đề bài học *", "Loại bài", "Thứ tự", "XP", "Mô tả", "Nội dung", "Audio URL", "Video URL", "Hiển thị (Có/Không)");
            row(s1, null, "Bài 1: Chào hỏi", "Từ vựng", "1", "20", "Các câu chào hỏi cơ bản", "Hello, Hi, Good morning...", "", "", "Có");
            row(s1, null, "Bài 2: Kiểm tra", "Kiểm tra trắc nghiệm", "2", "30", "Trắc nghiệm tổng hợp", "", "", "", "Có");
            String[] types = Arrays.stream(LessonType.values()).map(LessonType::getTitle).toArray(String[]::new);
            dropdown(s1, 1, types);

            Sheet s2 = wb.createSheet("Tu vung");
            row(s2, head, "Tên bài học *", "Từ tiếng Anh *", "Phiên âm", "Từ loại", "Nghĩa tiếng Việt *", "Câu ví dụ (EN)", "Câu ví dụ (VI)", "Link hình ảnh");
            row(s2, null, "Bài 1: Chào hỏi", "hello", "/həˈləʊ/", "interjection", "xin chào", "Hello, how are you?", "Xin chào, bạn khỏe không?", "");
            row(s2, null, "Bài 1: Chào hỏi", "goodbye", "/ˌɡʊdˈbaɪ/", "interjection", "tạm biệt", "Goodbye, see you tomorrow.", "Tạm biệt, hẹn gặp ngày mai.", "");

            Sheet s3 = wb.createSheet("Quiz");
            row(s3, head, "Tên bài học *", "Câu hỏi *", "Đáp án A *", "Đáp án B *", "Đáp án C", "Đáp án D", "Đáp án đúng (A/B/C/D) *", "Giải thích");
            row(s3, null, "Bài 2: Kiểm tra", "\"Hello\" nghĩa là gì?", "Tạm biệt", "Xin chào", "Cảm ơn", "Xin lỗi", "B", "Hello = xin chào.");
            dropdown(s3, 6, new String[]{"A", "B", "C", "D"});

            for (Sheet s : new Sheet[]{s1, s2, s3}) {
                for (int c = 0; c < 9; c++) s.setColumnWidth(c, 6500);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    // ============================== TIỆN ÍCH ==============================
    private static void row(Sheet s, CellStyle style, String... values) {
        Row r = s.createRow(s.getLastRowNum() < 0 || s.getPhysicalNumberOfRows() == 0 ? 0 : s.getLastRowNum() + 1);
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

    private static Sheet sheet(Workbook wb, int index) {
        return wb.getNumberOfSheets() > index ? wb.getSheetAt(index) : null;
    }

    private boolean isBlank(Row r, int cols) {
        if (r == null) return true;
        for (int i = 0; i < cols; i++) if (!str(r, i).isEmpty()) return false;
        return true;
    }

    private String str(Row r, int col) {
        if (r == null) return "";
        Cell c = r.getCell(col);
        return c == null ? "" : fmt.formatCellValue(c).trim();
    }

    private static String key(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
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
        String t = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        return !(t.equals("không") || t.equals("khong") || t.equals("no") || t.equals("false") || t.equals("0") || t.equals("ẩn"));
    }
}