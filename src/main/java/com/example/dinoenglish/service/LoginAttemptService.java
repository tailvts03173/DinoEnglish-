package com.example.dinoenglish.service;

// Ghi chú: Theo dõi lần đăng nhập thất bại và thời gian khóa tài khoản.

import com.example.dinoenglish.model.LoginAttempt;
import com.example.dinoenglish.repository.LoginAttemptRepository;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;

/**
 * Giới hạn đăng nhập sai:
 *  - Sai từ lần thứ WARN_AFTER (3) trở đi: nhắc "còn N lần thử nữa".
 *  - Sai đủ MAX_FAILED (6) lần: khóa LOCK_DURATION (30 phút), trong thời gian khóa
 *    ngay cả mật khẩu đúng cũng không đăng nhập được.
 *  - Đăng nhập thành công hoặc hết thời gian khóa: đếm lại từ 0.
 */
@Service
public class LoginAttemptService {

    public static final int WARN_AFTER = 3;
    public static final int MAX_FAILED = 6;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(30);

    private static final int MAX_KEY_LENGTH = 100;

    /** Kết quả sau một lần sai. remaining = số lần còn được thử; lockMinutes chỉ có nghĩa khi locked. */
    public record FailureResult(int failedCount, int remaining, boolean locked, long lockMinutes) {
        /** true nếu nên hiện câu nhắc "còn N lần thử nữa". */
        public boolean shouldWarn() {
            return !locked && failedCount >= WARN_AFTER;
        }
    }

    private final LoginAttemptRepository repository;
    private final MongoTemplate mongoTemplate;

    public LoginAttemptService(LoginAttemptRepository repository, MongoTemplate mongoTemplate) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
    }

    private static String keyOf(String identifier) {
        if (identifier == null) return "";
        String k = identifier.trim().toLowerCase(Locale.ROOT);
        return k.length() > MAX_KEY_LENGTH ? k.substring(0, MAX_KEY_LENGTH) : k;
    }

    /** Số phút còn bị khóa (làm tròn lên); 0 nếu không bị khóa. Hết hạn khóa thì xóa bản ghi để đếm lại từ đầu. */
    public long lockMinutesLeft(String identifier) {
        String key = keyOf(identifier);
        if (key.isEmpty()) return 0;
        Optional<LoginAttempt> opt = repository.findById(key);
        if (opt.isEmpty() || opt.get().getLockedUntil() == null) return 0;

        LocalDateTime until = opt.get().getLockedUntil();
        LocalDateTime now = LocalDateTime.now();
        if (!until.isAfter(now)) {
            repository.deleteById(key);
            return 0;
        }
        long seconds = Duration.between(now, until).getSeconds();
        return Math.max(1, (seconds + 59) / 60);
    }

    /** Ghi nhận một lần sai (tăng bộ đếm nguyên tử, an toàn khi nhiều request cùng lúc). */
    public FailureResult recordFailure(String identifier) {
        String key = keyOf(identifier);
        if (key.isEmpty()) return new FailureResult(0, MAX_FAILED, false, 0);

        LoginAttempt attempt = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(key)),
                new Update().inc("failedCount", 1).set("lastFailedAt", LocalDateTime.now()),
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                LoginAttempt.class);

        int failed = attempt != null ? attempt.getFailedCount() : 1;
        if (failed >= MAX_FAILED) {
            attempt.setLockedUntil(LocalDateTime.now().plus(LOCK_DURATION));
            repository.save(attempt);
            return new FailureResult(failed, 0, true, LOCK_DURATION.toMinutes());
        }
        return new FailureResult(failed, MAX_FAILED - failed, false, 0);
    }

    /** Gọi khi đăng nhập thành công (hoặc sau khi đặt lại mật khẩu) để xóa bộ đếm. */
    public void reset(String identifier) {
        String key = keyOf(identifier);
        if (!key.isEmpty()) repository.deleteById(key);
    }
}
