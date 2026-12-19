package com.example.dinoenglish;

import com.example.dinoenglish.model.Lesson;
import com.example.dinoenglish.model.PasswordResetToken;
import com.example.dinoenglish.model.QuizQuestion;
import com.example.dinoenglish.model.QuizSubmission;
import com.example.dinoenglish.model.User;
import com.example.dinoenglish.model.UserStatus;
import com.example.dinoenglish.repository.LessonRepository;
import com.example.dinoenglish.repository.PasswordResetTokenRepository;
import com.example.dinoenglish.repository.QuizSubmissionRepository;
import com.example.dinoenglish.repository.UserRepository;
import com.example.dinoenglish.service.GamificationService;
import com.example.dinoenglish.service.LessonService;
import com.example.dinoenglish.service.MailService;
import com.example.dinoenglish.service.PasswordResetService;
import com.example.dinoenglish.service.QuizService;
import com.example.dinoenglish.service.UserService;
import com.example.dinoenglish.util.LevelUtil;
import com.example.dinoenglish.util.PasswordUtil;
import com.example.dinoenglish.util.UrlUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DinoEnglish50UnitTests {

    @Mock private UserRepository userRepository;
    @Mock private PasswordResetTokenRepository tokenRepository;
    @Mock private MailService mailService;
    @Mock private LessonRepository lessonRepository;
    @Mock private QuizSubmissionRepository quizSubmissionRepository;
    @Mock private LessonService lessonService;
    @Mock private GamificationService gamificationService;

    private UserService userService;
    private PasswordResetService passwordResetService;
    private QuizService quizService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository);
        passwordResetService = new PasswordResetService(userRepository, tokenRepository, userService, mailService);
        quizService = new QuizService(lessonRepository, quizSubmissionRepository, lessonService, gamificationService);
    }

    // ==================== 1-10: PasswordUtil (10 tests) ====================
    @Test @DisplayName("UT-01: Hash PBKDF2 co prefix va 4 phan")
    void ut01_hashPasswordFormat() {
        String hash = PasswordUtil.hashPassword("123456");
        assertNotNull(hash);
        assertTrue(hash.startsWith("pbkdf2$120000$"));
        assertEquals(4, hash.split("\\$").length);
    }

    @Test @DisplayName("UT-02: Hai lan hash cung mat khau tao salt khac nhau")
    void ut02_hashPasswordSalted() {
        assertNotEquals(PasswordUtil.hashPassword("123456"), PasswordUtil.hashPassword("123456"));
    }

    @Test @DisplayName("UT-03: Matches dung mat khau PBKDF2")
    void ut03_matchesValidPbkdf2() {
        String hash = PasswordUtil.hashPassword("Secret@123");
        assertTrue(PasswordUtil.matches("Secret@123", hash));
    }

    @Test @DisplayName("UT-04: Matches sai mat khau PBKDF2")
    void ut04_matchesInvalidPbkdf2() {
        String hash = PasswordUtil.hashPassword("Secret@123");
        assertFalse(PasswordUtil.matches("Wrong@123", hash));
    }

    @Test @DisplayName("UT-05: Matches null hoac rong")
    void ut05_matchesNullOrBlank() {
        assertFalse(PasswordUtil.matches(null, PasswordUtil.hashPassword("123456")));
        assertFalse(PasswordUtil.matches("123456", null));
        assertFalse(PasswordUtil.matches("123456", ""));
    }

    @Test @DisplayName("UT-06: Khong chap nhan chuoi hash lam mat khau")
    void ut06_rejectHashAsRawPassword() {
        String hash = PasswordUtil.hashPassword("123456");
        assertFalse(PasswordUtil.matches(hash, hash));
    }

    @Test @DisplayName("UT-07: Matches legacy SHA-256 64 hex")
    void ut07_matchesLegacySha256() throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest("legacy123".getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        assertTrue(PasswordUtil.matches("legacy123", sb.toString()));
    }

    @Test @DisplayName("UT-08: needsRehash true voi hash SHA-256 cu")
    void ut08_needsRehashLegacy() {
        assertTrue(PasswordUtil.needsRehash("a".repeat(64)));
    }

    @Test @DisplayName("UT-09: needsRehash false voi PBKDF2 hien tai")
    void ut09_needsRehashCurrent() {
        assertFalse(PasswordUtil.needsRehash(PasswordUtil.hashPassword("123456")));
    }

    @Test @DisplayName("UT-10: Hash null password khong nem loi")
    void ut10_hashNullPassword() {
        assertDoesNotThrow(() -> PasswordUtil.hashPassword(null));
    }

    // ==================== 11-20: LevelUtil (10 tests) ====================
    @Test @DisplayName("UT-11: 0 XP -> Level 1")
    void ut11_level0Xp() { assertEquals(1, LevelUtil.levelForXp(0)); }

    @Test @DisplayName("UT-12: Null XP -> Level 1")
    void ut12_levelNullXp() { assertEquals(1, LevelUtil.levelForXp(null)); }

    @Test @DisplayName("UT-13: 149 XP -> Level 1 (bien duoi level 2)")
    void ut13_level149Xp() { assertEquals(1, LevelUtil.levelForXp(149)); }

    @Test @DisplayName("UT-14: 150 XP -> Level 2")
    void ut14_level150Xp() { assertEquals(2, LevelUtil.levelForXp(150)); }

    @Test @DisplayName("UT-15: 350 XP -> Level 3")
    void ut15_level350Xp() { assertEquals(3, LevelUtil.levelForXp(350)); }

    @Test @DisplayName("UT-16: 700 XP -> Level 4")
    void ut16_level700Xp() { assertEquals(4, LevelUtil.levelForXp(700)); }

    @Test @DisplayName("UT-17: 1200 XP -> Level 5")
    void ut17_level1200Xp() { assertEquals(5, LevelUtil.levelForXp(1200)); }

    @Test @DisplayName("UT-18: 2000 XP -> Level 6 (max)")
    void ut18_level2000Xp() { assertEquals(6, LevelUtil.levelForXp(2000)); }

    @Test @DisplayName("UT-19: Next threshold tai 0 XP la 150")
    void ut19_nextThreshold0() { assertEquals(150, LevelUtil.nextLevelThreshold(0)); }

    @Test @DisplayName("UT-20: Progress percent tai level max la 100")
    void ut20_progressMaxLevel() { assertEquals(100, LevelUtil.progressPercent(2500)); }

    // ==================== 21-28: UrlUtil (8 tests) ====================
    @Test @DisplayName("UT-21: Cho phep duong dan noi bo")
    void ut21_internalPath() { assertEquals("/images/dino.png", UrlUtil.safeUrl("/images/dino.png")); }

    @Test @DisplayName("UT-22: Chan protocol-relative //evil.com")
    void ut22_blockProtocolRelative() { assertThrows(IllegalArgumentException.class, () -> UrlUtil.safeUrl("//evil.com/x")); }

    @Test @DisplayName("UT-23: Cho phep https URL")
    void ut23_httpsUrl() { assertEquals("https://example.com/a.mp3", UrlUtil.safeUrl("https://example.com/a.mp3")); }

    @Test @DisplayName("UT-24: Cho phep http URL")
    void ut24_httpUrl() { assertEquals("http://example.com", UrlUtil.safeUrl("http://example.com")); }

    @Test @DisplayName("UT-25: Chan javascript: XSS")
    void ut25_blockJavascript() { assertThrows(IllegalArgumentException.class, () -> UrlUtil.safeUrl("javascript:alert(1)")); }

    @Test @DisplayName("UT-26: Chan data: URI")
    void ut26_blockDataUri() { assertThrows(IllegalArgumentException.class, () -> UrlUtil.safeUrl("data:text/html,hi")); }

    @Test @DisplayName("UT-27: SafeUrl tra ve null khi input null")
    void ut27_nullUrl() { assertNull(UrlUtil.safeUrl(null)); }

    @Test @DisplayName("UT-28: SafeUrl tra ve chuoi rong khi trim rong")
    void ut28_blankUrl() { assertEquals("", UrlUtil.safeUrl("   ")); }

    // ==================== 29-38: UserService (10 tests) ====================
    @Test @DisplayName("UT-29: findById null tra ve empty")
    void ut29_findByIdNull() { assertTrue(userService.findById(null).isEmpty()); }

    @Test @DisplayName("UT-30: findById blank tra ve empty")
    void ut30_findByIdBlank() { assertTrue(userService.findById("   ").isEmpty()); }

    @Test @DisplayName("UT-31: findById hop le goi repository")
    void ut31_findByIdValid() {
        User u = new User(); u.setId("u1");
        when(userRepository.findById("u1")).thenReturn(Optional.of(u));
        assertTrue(userService.findById("u1").isPresent());
    }

    @Test @DisplayName("UT-32: validatePassword ngan hon 6 ky tu nem IllegalArgumentException")
    void ut32_passwordTooShort() {
        assertThrows(IllegalArgumentException.class, () -> UserService.validatePassword("12345"));
    }

    @Test @DisplayName("UT-33: validatePassword dung 6 ky tu hop le")
    void ut33_passwordMinValid() {
        assertDoesNotThrow(() -> UserService.validatePassword("123456"));
    }

    @Test @DisplayName("UT-34: validatePassword dai hon 72 ky tu nem IllegalArgumentException")
    void ut34_passwordTooLong() {
        assertThrows(IllegalArgumentException.class, () -> UserService.validatePassword("a".repeat(73)));
    }

    @Test @DisplayName("UT-35: validatePassword dung 72 ky tu hop le")
    void ut35_passwordMaxValid() {
        assertDoesNotThrow(() -> UserService.validatePassword("a".repeat(72)));
    }

    @Test @DisplayName("UT-36: validatePassword khong trim khoang trang")
    void ut36_passwordNoTrim() {
        assertDoesNotThrow(() -> UserService.validatePassword("      "));
    }

    @Test @DisplayName("UT-37: findByEmail goi findFirstByEmailIgnoreCase")
    void ut37_findByEmail() {
        when(userRepository.findFirstByEmailIgnoreCase("a@mail.com")).thenReturn(Optional.empty());
        assertTrue(userService.findByEmail("a@mail.com").isEmpty());
        verify(userRepository).findFirstByEmailIgnoreCase("a@mail.com");
    }

    @Test @DisplayName("UT-38: findByUsername goi repository")
    void ut38_findByUsername() {
        when(userRepository.findByUsername("dino01")).thenReturn(Optional.empty());
        assertTrue(userService.findByUsername("dino01").isEmpty());
    }

    // ==================== 39-44: PasswordResetService (6 tests) ====================
    @Test @DisplayName("UT-39: Reset voi mat khau qua ngan nem loi va khong dot token")
    void ut39_resetShortPasswordDoesNotBurnToken() {
        User u = new User(); u.setId("u1"); u.setStatus(UserStatus.ACTIVE);
        PasswordResetToken token = new PasswordResetToken();
        token.setUsed(false);
        token.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        token.setCodeHash(PasswordUtil.hashPassword("123456"));
        when(userRepository.findFirstByEmailIgnoreCase("a@mail.com")).thenReturn(Optional.of(u));
        when(tokenRepository.findFirstByUserIdAndUsedFalseOrderByCreatedAtDesc("u1")).thenReturn(Optional.of(token));

        assertThrows(IllegalArgumentException.class,
                () -> passwordResetService.resetPassword("a@mail.com", "123456", "123"));
        assertFalse(token.getUsed());
        verify(tokenRepository, never()).save(any());
    }

    @Test @DisplayName("UT-40: Reset voi email null tra ve INVALID_OR_EXPIRED")
    void ut40_resetNullEmail() {
        assertEquals(PasswordResetService.Result.INVALID_OR_EXPIRED,
                passwordResetService.resetPassword(null, "123456", "123456"));
    }

    @Test @DisplayName("UT-41: Reset voi code null tra ve INVALID_OR_EXPIRED")
    void ut41_resetNullCode() {
        assertEquals(PasswordResetService.Result.INVALID_OR_EXPIRED,
                passwordResetService.resetPassword("a@mail.com", null, "123456"));
    }

    @Test @DisplayName("UT-42: requestCode voi email khong ton tai khong gui mail")
    void ut42_requestCodeUnknownEmail() {
        when(userRepository.findFirstByEmailIgnoreCase("none@mail.com")).thenReturn(Optional.empty());
        assertDoesNotThrow(() -> passwordResetService.requestCode("none@mail.com"));
        verifyNoInteractions(mailService);
    }

    @Test @DisplayName("UT-43: Reset khi khong co token tra ve INVALID_OR_EXPIRED")
    void ut43_resetNoActiveToken() {
        User u = new User(); u.setId("u1"); u.setStatus(UserStatus.ACTIVE);
        when(userRepository.findFirstByEmailIgnoreCase("a@mail.com")).thenReturn(Optional.of(u));
        when(tokenRepository.findFirstByUserIdAndUsedFalseOrderByCreatedAtDesc("u1")).thenReturn(Optional.empty());
        assertEquals(PasswordResetService.Result.INVALID_OR_EXPIRED,
                passwordResetService.resetPassword("a@mail.com", "123456", "newpass123"));
    }

    @Test @DisplayName("UT-44: Reset khi token da het han tra ve INVALID_OR_EXPIRED")
    void ut44_resetExpiredToken() {
        User u = new User(); u.setId("u1"); u.setStatus(UserStatus.ACTIVE);
        PasswordResetToken token = new PasswordResetToken();
        token.setUsed(false);
        token.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        token.setCodeHash(PasswordUtil.hashPassword("123456"));
        when(userRepository.findFirstByEmailIgnoreCase("a@mail.com")).thenReturn(Optional.of(u));
        when(tokenRepository.findFirstByUserIdAndUsedFalseOrderByCreatedAtDesc("u1")).thenReturn(Optional.of(token));
        assertEquals(PasswordResetService.Result.INVALID_OR_EXPIRED,
                passwordResetService.resetPassword("a@mail.com", "123456", "newpass123"));
        assertTrue(token.getUsed());
    }

    // ==================== 45-50: QuizService (6 tests) ====================
    @Test @DisplayName("UT-45: getQuestionsByLessonId null tra ve list rong")
    void ut45_quizNullId() { assertTrue(quizService.getQuestionsByLessonId(null).isEmpty()); }

    @Test @DisplayName("UT-46: getQuestionsByLessonId blank tra ve list rong")
    void ut46_quizBlankId() { assertTrue(quizService.getQuestionsByLessonId("  ").isEmpty()); }

    @Test @DisplayName("UT-47: getQuestionsByLessonId khong tim thay bai hoc tra ve rong")
    void ut47_quizLessonNotFound() {
        when(lessonRepository.findById("missing")).thenReturn(Optional.empty());
        assertTrue(quizService.getQuestionsByLessonId("missing").isEmpty());
    }

    @Test @DisplayName("UT-48: getQuestionsByLessonId tra ve danh sach cau hoi nhung")
    void ut48_quizReturnsQuestions() {
        Lesson lesson = new Lesson();
        QuizQuestion q = new QuizQuestion();
        lesson.setQuizQuestions(List.of(q));
        when(lessonRepository.findById("l1")).thenReturn(Optional.of(lesson));
        assertEquals(1, quizService.getQuestionsByLessonId("l1").size());
    }

    @Test @DisplayName("UT-49: getUserSubmissions tra ve danh sach bai nop hop le")
    void ut49_getUserSubmissions() {
        QuizSubmission sub = new QuizSubmission();
        sub.setLessonId("l1");
        Lesson lesson = new Lesson();
        lesson.setId("l1");
        when(quizSubmissionRepository.findByUserIdOrderBySubmittedAtDesc("u1")).thenReturn(List.of(sub));
        when(lessonRepository.findAllById(any())).thenReturn(List.of(lesson));
        assertEquals(1, quizService.getUserSubmissions("u1").size());
    }

    @Test @DisplayName("UT-50: countTotalSubmissions tra ve tong so bai nop")
    void ut50_countTotalSubmissions() {
        when(quizSubmissionRepository.count()).thenReturn(42L);
        assertEquals(42L, quizService.countTotalSubmissions());
    }
}
