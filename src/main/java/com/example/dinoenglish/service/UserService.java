package com.example.dinoenglish.service;

import com.example.dinoenglish.model.Role;
import com.example.dinoenglish.model.User;
import com.example.dinoenglish.model.UserStatus;
import com.example.dinoenglish.repository.UserRepository;
import com.example.dinoenglish.util.PasswordUtil;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final LoginAttemptService loginAttemptService;

    public UserService(UserRepository userRepository, LoginAttemptService loginAttemptService) {
        this.userRepository = userRepository;
        this.loginAttemptService = loginAttemptService;
    }

    public Optional<User> findById(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        return userRepository.findById(id);
    }

    public Optional<User> findByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    public Optional<User> findByEmail(String email) {
        return userRepository.findFirstByEmailIgnoreCase(email);
    }

    private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_.]{3,30}$");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE = Pattern.compile("^[0-9+ .-]{8,20}$");
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 72;
    private static final int MAX_FULLNAME_LENGTH = 100;
    private static final int MAX_AVATAR_URL_LENGTH = 500;

    /** Kiểm tra độ dài mật khẩu (không trim - khoảng trắng là ký tự hợp lệ). */
    public static void validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Mật khẩu phải có ít nhất " + MIN_PASSWORD_LENGTH + " ký tự!");
        }
        if (password.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Mật khẩu tối đa " + MAX_PASSWORD_LENGTH + " ký tự!");
        }
    }

    public User register(String username, String password, String fullName, String email, String phone) {
        // Chuẩn hóa TRƯỚC khi kiểm tra trùng
        String normUsername = username != null ? username.trim() : "";
        String normEmail = email != null ? email.trim().toLowerCase() : "";
        String normFullName = fullName != null ? fullName.trim() : "";
        String normPhone = phone != null ? phone.trim() : "";

        if (normUsername.isEmpty() || normEmail.isEmpty() || normFullName.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng điền đầy đủ tên đăng nhập, họ tên và email!");
        }
        if (!USERNAME.matcher(normUsername).matches()) {
            throw new IllegalArgumentException("Tên đăng nhập gồm 3-30 ký tự chữ, số, dấu chấm hoặc gạch dưới!");
        }
        if (normEmail.length() > 100 || !EMAIL.matcher(normEmail).matches()) {
            throw new IllegalArgumentException("Địa chỉ email không hợp lệ!");
        }
        if (normFullName.length() > MAX_FULLNAME_LENGTH) {
            throw new IllegalArgumentException("Họ tên quá dài!");
        }
        if (!normPhone.isEmpty() && !PHONE.matcher(normPhone).matches()) {
            throw new IllegalArgumentException("Số điện thoại không hợp lệ!");
        }
        validatePassword(password);

        if (userRepository.existsByUsernameIgnoreCase(normUsername)) {
            throw new IllegalArgumentException("Tên đăng nhập đã được sử dụng!");
        }
        if (userRepository.existsByEmailIgnoreCase(normEmail)) {
            throw new IllegalArgumentException("Địa chỉ email đã được đăng ký!");
        }

        User user = User.builder()
                .username(normUsername)
                .password(PasswordUtil.hashPassword(password))
                .fullName(normFullName)
                .email(normEmail)
                .phone(normPhone.isEmpty() ? null : normPhone)
                .role(Role.USER)
                .status(UserStatus.ACTIVE)
                .totalXp(0)
                .currentLevel(1)
                .currentStreak(0)
                .maxStreak(0)
                .avatarUrl("/images/dino-logo.png")
                .build();

        return userRepository.save(user);
    }

    public Optional<User> authenticate(String usernameOrEmail, String rawPassword) {
        if (usernameOrEmail == null || rawPassword == null) return Optional.empty();
        String login = usernameOrEmail.trim();
        // Tìm không phân biệt hoa/thường (giữ hành vi của SQL Server trước đây)
        Optional<User> userOpt = userRepository.findFirstByUsernameIgnoreCase(login);
        if (userOpt.isEmpty()) userOpt = userRepository.findFirstByEmailIgnoreCase(login);
        if (userOpt.isEmpty()) return Optional.empty();

        User user = userOpt.get();
        // Thử mật khẩu nguyên bản; thử thêm bản đã trim để tương thích tài khoản cũ (trước đây mật khẩu bị trim khi lưu)
        String matched = null;
        if (PasswordUtil.matches(rawPassword, user.getPassword())) {
            matched = rawPassword;
        } else if (!rawPassword.equals(rawPassword.trim())
                && PasswordUtil.matches(rawPassword.trim(), user.getPassword())) {
            matched = rawPassword.trim();
        }
        if (matched == null) return Optional.empty();

        if (PasswordUtil.needsRehash(user.getPassword())) {
            user.setPassword(PasswordUtil.hashPassword(matched));
            userRepository.save(user);
        }
        return Optional.of(user);
    }

    public User updateProfile(String userId, String fullName, String phone, String avatarUrl) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng!"));

        if (fullName != null && !fullName.isBlank()) {
            String name = fullName.trim();
            if (name.length() > MAX_FULLNAME_LENGTH) {
                throw new IllegalArgumentException("Họ tên quá dài (tối đa " + MAX_FULLNAME_LENGTH + " ký tự)!");
            }
            user.setFullName(name);
        }
        if (phone != null) {
            String p = phone.trim();
            if (!p.isEmpty() && !PHONE.matcher(p).matches()) {
                throw new IllegalArgumentException("Số điện thoại không hợp lệ!");
            }
            user.setPhone(p.isEmpty() ? null : p);
        }
        if (avatarUrl != null && !avatarUrl.isBlank()) {
            String avatar = avatarUrl.trim();
            if (avatar.length() > MAX_AVATAR_URL_LENGTH) {
                throw new IllegalArgumentException("Đường dẫn ảnh đại diện quá dài!");
            }
            user.setAvatarUrl(avatar);
        }

        return userRepository.save(user);
    }

    /**
     * Đổi mật khẩu. Nhập sai mật khẩu hiện tại đủ số lần quy định (cùng bộ đếm với đăng nhập, theo từng tài khoản)
     * thì tạm khóa chức năng này, tránh việc session bị cướp rồi dò mật khẩu hiện tại.
     * @return false nếu mật khẩu hiện tại sai
     */
    public boolean changePassword(String userId, String currentPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng!"));

        String limitKey = "chpw:" + userId;
        long lockMinutes = loginAttemptService.lockMinutesLeft(limitKey);
        if (lockMinutes > 0) {
            throw new IllegalArgumentException("Bạn đã nhập sai mật khẩu hiện tại quá nhiều lần. "
                    + "Vui lòng thử lại sau " + lockMinutes + " phút.");
        }

        if (!PasswordUtil.matches(currentPassword, user.getPassword())) {
            LoginAttemptService.FailureResult fail = loginAttemptService.recordFailure(limitKey);
            if (fail.locked()) {
                throw new IllegalArgumentException("Bạn đã nhập sai mật khẩu hiện tại " + LoginAttemptService.MAX_FAILED
                        + " lần. Chức năng đổi mật khẩu bị tạm khóa " + fail.lockMinutes() + " phút.");
            }
            return false;
        }
        loginAttemptService.reset(limitKey);

        validatePassword(newPassword);
        user.setPassword(PasswordUtil.hashPassword(newPassword));
        userRepository.save(user);
        return true;
    }

    /** Đặt mật khẩu mới (dùng sau khi đã xác minh mã gửi qua email). */
    public void setNewPassword(User user, String newPassword) {
        validatePassword(newPassword);
        user.setPassword(PasswordUtil.hashPassword(newPassword));
        userRepository.save(user);
    }

    public List<User> getAllUsers() {
        return userRepository.findAll();
    }

    public User toggleUserStatus(String userId, String actorId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng!"));
        if (user.getId().equals(actorId)) {
            throw new IllegalArgumentException("Bạn không thể tự khóa tài khoản của chính mình!");
        }
        if (user.getStatus() == UserStatus.ACTIVE && isLastActiveAdmin(user)) {
            throw new IllegalArgumentException("Không thể khóa quản trị viên cuối cùng của hệ thống!");
        }
        user.setStatus(user.getStatus() == UserStatus.ACTIVE ? UserStatus.BLOCKED : UserStatus.ACTIVE);
        return userRepository.save(user);
    }

    public User changeUserRole(String userId, Role newRole, String actorId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy người dùng!"));
        if (user.getRole() == Role.ADMIN && newRole != Role.ADMIN) {
            if (user.getId().equals(actorId)) {
                throw new IllegalArgumentException("Bạn không thể tự hạ quyền của chính mình!");
            }
            if (isLastActiveAdmin(user)) {
                throw new IllegalArgumentException("Không thể hạ quyền quản trị viên cuối cùng của hệ thống!");
            }
        }
        user.setRole(newRole);
        return userRepository.save(user);
    }

    /** Dùng khi tạo tài khoản mới (không có "người thực hiện" nào bị ảnh hưởng). */
    public User createUserWithRole(String username, String password, String fullName,
                                   String email, String phone, Role role) {
        User user = register(username, password, fullName, email, phone);
        if (role != Role.USER) {
            user.setRole(role);
            user = userRepository.save(user);
        }
        return user;
    }

    private boolean isLastActiveAdmin(User user) {
        return user.getRole() == Role.ADMIN
                && user.getStatus() == UserStatus.ACTIVE
                && userRepository.countByRoleAndStatus(Role.ADMIN, UserStatus.ACTIVE) <= 1;
    }

    public long countAllUsers() {
        return userRepository.count();
    }

    public long countUsersByRole(Role role) {
        return userRepository.countByRole(role);
    }
}