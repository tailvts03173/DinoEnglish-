package com.example.dinoenglish.util;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Base64;
import java.util.Locale;

/**
 * Băm mật khẩu bằng PBKDF2-HMAC-SHA256 có salt ngẫu nhiên (định dạng: pbkdf2$iterations$salt$hash).
 * Số vòng nằm ngay trong hash nên hash cũ (ít vòng hơn) vẫn đăng nhập được; khi đăng nhập thành công,
 * nếu needsRehash trả về true thì hệ thống băm lại bằng số vòng hiện tại.
 * Vẫn đọc được hash SHA-256 cũ (64 ký tự hex) để người dùng cũ đăng nhập được.
 * Không còn chấp nhận việc dùng chính chuỗi hash làm mật khẩu.
 */
public class PasswordUtil {

    private static final String PREFIX = "pbkdf2";
    /** Khuyến nghị hiện nay của OWASP cho PBKDF2-HMAC-SHA256. Mỗi lần băm mất khoảng vài trăm mili giây. */
    private static final int ITERATIONS = 600_000;
    /** Chặn giá trị bất thường trong DB (tránh bị biến thành đòn làm treo CPU). */
    private static final int MAX_ACCEPTED_ITERATIONS = 5_000_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    public static String hashPassword(String rawPassword) {
        if (rawPassword == null) rawPassword = "";
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] hash = pbkdf2(rawPassword, salt, ITERATIONS);
        return PREFIX + "$" + ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    public static boolean matches(String rawPassword, String storedHash) {
        if (rawPassword == null || storedHash == null) return false;

        if (storedHash.startsWith(PREFIX + "$")) {
            String[] parts = storedHash.split("\\$");
            if (parts.length != 4) return false;
            try {
                int iterations = Integer.parseInt(parts[1]);
                if (iterations < 1 || iterations > MAX_ACCEPTED_ITERATIONS) return false;
                byte[] salt = Base64.getDecoder().decode(parts[2]);
                byte[] expected = Base64.getDecoder().decode(parts[3]);
                byte[] actual = pbkdf2(rawPassword, salt, iterations);
                return MessageDigest.isEqual(expected, actual);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

        // Hash SHA-256 cũ (không salt) - chỉ để di chuyển dữ liệu
        return MessageDigest.isEqual(
                legacySha256(rawPassword).getBytes(StandardCharsets.UTF_8),
                storedHash.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    /** true nếu hash đang lưu là định dạng cũ hoặc có ít vòng hơn mức hiện tại, nên băm lại. */
    public static boolean needsRehash(String storedHash) {
        if (storedHash == null || !storedHash.startsWith(PREFIX + "$")) return true;
        String[] parts = storedHash.split("\\$");
        if (parts.length != 4) return true;
        try {
            return Integer.parseInt(parts[1]) < ITERATIONS;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("Không thể băm mật khẩu", e);
        }
    }

    private static String legacySha256(String rawPassword) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] encoded = digest.digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : encoded) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) sb.append('0');
                sb.append(hex);
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
