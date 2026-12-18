package com.example.dinoenglish.service;

import com.example.dinoenglish.model.PasswordResetToken;
import com.example.dinoenglish.model.User;
import com.example.dinoenglish.model.UserStatus;
import com.example.dinoenglish.repository.PasswordResetTokenRepository;
import com.example.dinoenglish.repository.UserRepository;
import com.example.dinoenglish.util.PasswordUtil;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Quên mật khẩu 2 bước: (1) nhập email -> gửi mã 6 số; (2) nhập mã + mật khẩu mới.
 * Mã hết hạn sau 10 phút, dùng 1 lần, tối đa 5 lần nhập sai, gửi lại cách nhau tối thiểu 60 giây.
 * Số lần thử được tăng bằng thao tác nguyên tử trên MongoDB TRƯỚC khi so mã, nên nhiều request song song
 * cũng không thể vượt quá giới hạn.
 */
@Service
public class PasswordResetService {

    public static final int VALID_MINUTES = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    public enum Result { OK, INVALID_OR_EXPIRED, TOO_MANY_ATTEMPTS }

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final UserService userService;
    private final MailService mailService;
    private final MongoTemplate mongoTemplate;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                UserService userService,
                                MailService mailService,
                                MongoTemplate mongoTemplate) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.userService = userService;
        this.mailService = mailService;
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Gửi mã nếu email thuộc một tài khoản đang hoạt động. Luôn không tiết lộ email có tồn tại hay không
     * (người gọi hiển thị cùng một thông báo cho mọi trường hợp).
     */
    public void requestCode(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) return;
        Optional<User> userOpt = userRepository.findFirstByEmailIgnoreCase(rawEmail.trim());
        if (userOpt.isEmpty()) return;
        User user = userOpt.get();
        if (user.getStatus() == UserStatus.BLOCKED) return;

        Optional<PasswordResetToken> last = tokenRepository.findFirstByUserIdAndUsedFalseOrderByCreatedAtDesc(user.getId());
        if (last.isPresent() && last.get().getCreatedAt().plus(RESEND_COOLDOWN).isAfter(LocalDateTime.now())) {
            return; // đã gửi gần đây, chống spam email
        }

        // Vô hiệu các mã cũ
        List<PasswordResetToken> old = tokenRepository.findByUserIdAndUsedFalse(user.getId());
        for (PasswordResetToken t : old) t.setUsed(true);
        tokenRepository.saveAll(old);

        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId(user.getId());
        token.setCodeHash(PasswordUtil.hashPassword(code));
        token.setExpiresAt(LocalDateTime.now().plusMinutes(VALID_MINUTES));
        tokenRepository.save(token);

        mailService.sendResetCode(user.getEmail(), user.getFullName(), code, VALID_MINUTES);
    }

    /** Xác minh mã và đặt mật khẩu mới. Ném IllegalArgumentException nếu mật khẩu mới không hợp lệ. */
    public Result resetPassword(String rawEmail, String code, String newPassword) {
        if (rawEmail == null || code == null) return Result.INVALID_OR_EXPIRED;

        // Kiểm tra mật khẩu mới TRƯỚC khi đụng tới bộ đếm hoặc mã, để người dùng nhập lại được nếu mật khẩu quá ngắn
        UserService.validatePassword(newPassword);

        Optional<User> userOpt = userRepository.findFirstByEmailIgnoreCase(rawEmail.trim());
        if (userOpt.isEmpty()) return Result.INVALID_OR_EXPIRED;
        User user = userOpt.get();

        Optional<PasswordResetToken> tokenOpt = tokenRepository.findFirstByUserIdAndUsedFalseOrderByCreatedAtDesc(user.getId());
        if (tokenOpt.isEmpty()) return Result.INVALID_OR_EXPIRED;
        PasswordResetToken token = tokenOpt.get();

        if (token.getExpiresAt() == null || token.getExpiresAt().isBefore(LocalDateTime.now())) {
            markUsed(token.getId());
            return Result.INVALID_OR_EXPIRED;
        }

        // Tăng số lần thử NGUYÊN TỬ và chỉ khi còn lượt: nhiều request song song không thể cùng "thấy" attempts cũ
        PasswordResetToken claimed = mongoTemplate.findAndModify(
                Query.query(Criteria.where("_id").is(token.getId())
                        .and("used").is(false)
                        .and("attempts").lt(MAX_ATTEMPTS)),
                new Update().inc("attempts", 1),
                FindAndModifyOptions.options().returnNew(true),
                PasswordResetToken.class);
        if (claimed == null) {
            // Hết lượt thử (hoặc mã vừa bị request khác dùng mất)
            markUsed(token.getId());
            return Result.TOO_MANY_ATTEMPTS;
        }

        if (!PasswordUtil.matches(code.trim(), claimed.getCodeHash())) {
            int attempts = claimed.getAttempts() != null ? claimed.getAttempts() : MAX_ATTEMPTS;
            if (attempts >= MAX_ATTEMPTS) {
                markUsed(claimed.getId());
                return Result.TOO_MANY_ATTEMPTS;
            }
            return Result.INVALID_OR_EXPIRED;
        }

        // Đúng mã: đánh dấu đã dùng NGUYÊN TỬ, chỉ một request được thành công
        long consumed = mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(claimed.getId()).and("used").is(false)),
                new Update().set("used", true),
                PasswordResetToken.class).getModifiedCount();
        if (consumed != 1) return Result.INVALID_OR_EXPIRED;

        userService.setNewPassword(user, newPassword);
        return Result.OK;
    }

    private void markUsed(String tokenId) {
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(tokenId)),
                new Update().set("used", true),
                PasswordResetToken.class);
    }
}
