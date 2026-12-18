package com.example.dinoenglish.controller;

import com.example.dinoenglish.config.AuthInterceptor;
import com.example.dinoenglish.config.CsrfRequestDataValueProcessor;
import com.example.dinoenglish.service.LoginAttemptService;
import com.example.dinoenglish.model.Role;
import com.example.dinoenglish.model.User;
import com.example.dinoenglish.model.UserStatus;
import com.example.dinoenglish.service.RateLimitService;
import com.example.dinoenglish.service.UserService;
import com.example.dinoenglish.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

@Controller
public class AuthController {

    // ---- Giới hạn theo IP (chống làm quá tải CPU vì băm mật khẩu, chống spam mail) ----
    private static final int LOGIN_MAX_PER_IP = 30;
    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(5);
    private static final int REGISTER_MAX_PER_IP = 10;
    private static final Duration REGISTER_WINDOW = Duration.ofHours(1);
    private static final int FORGOT_MAX_PER_IP = 5;
    private static final Duration FORGOT_WINDOW = Duration.ofMinutes(15);
    private static final int FORGOT_MAX_PER_EMAIL = 3;
    private static final Duration FORGOT_EMAIL_WINDOW = Duration.ofHours(1);
    private static final int RESET_MAX_PER_IP = 10;
    private static final Duration RESET_WINDOW = Duration.ofMinutes(15);
    private static final int MAX_RATE_KEY_LENGTH = 100;

    private static final String TOO_MANY_REQUESTS_MESSAGE = "Bạn thao tác quá nhanh. Vui lòng đợi vài phút rồi thử lại.";

    private final UserService userService;
    private final PasswordResetService passwordResetService;
    private final LoginAttemptService loginAttemptService;
    private final RateLimitService rateLimitService;

    public AuthController(UserService userService,
                          PasswordResetService passwordResetService,
                          LoginAttemptService loginAttemptService,
                          RateLimitService rateLimitService) {
        this.userService = userService;
        this.passwordResetService = passwordResetService;
        this.loginAttemptService = loginAttemptService;
        this.rateLimitService = rateLimitService;
    }

    @GetMapping("/login")
    public String showLoginForm(@RequestParam(value = "error", required = false) String error,
                                @RequestParam(value = "message", required = false) String message,
                                HttpSession session,
                                Model model) {
        User currentUser = (User) session.getAttribute(AuthInterceptor.SESSION_USER);
        if (currentUser != null) {
            return redirectByRole(currentUser);
        }

        if ("unauthorized".equals(error)) {
            model.addAttribute("errorMessage", "Bạn cần đăng nhập với quyền phù hợp để truy cập trang này!");
        } else if ("blocked".equals(error)) {
            model.addAttribute("errorMessage", "Tài khoản của bạn đã bị tạm khóa. Vui lòng liên hệ Admin!");
        } else if ("invalid".equals(error)) {
            model.addAttribute("errorMessage", "Tên đăng nhập hoặc mật khẩu không chính xác!");
        }

        if ("require_login".equals(message)) {
            model.addAttribute("infoMessage", "Vui lòng đăng nhập để tiếp tục hành trình học cùng Dino!");
        } else if ("logged_out".equals(message)) {
            model.addAttribute("successMessage", "Bạn đã đăng xuất thành công. Hẹn gặp lại bạn!");
        } else if ("password_reset".equals(message)) {
            model.addAttribute("successMessage", "Đặt lại mật khẩu thành công! Vui lòng đăng nhập với mật khẩu mới.");
        } else if ("registered".equals(message)) {
            model.addAttribute("successMessage", "Đăng ký thành công! Vui lòng đăng nhập để bắt đầu.");
        }

        return "auth/login";
    }

    @PostMapping("/login")
    public String processLogin(@RequestParam("usernameOrEmail") String usernameOrEmail,
                               @RequestParam("password") String password,
                               HttpServletRequest request,
                               HttpServletResponse response,
                               Model model) {
        // 0) Giới hạn theo IP: mỗi lần kiểm tra mật khẩu tốn CPU (PBKDF2), nên chặn trước khi băm
        if (!rateLimitService.tryAcquire("login:" + RateLimitService.clientIp(request), LOGIN_MAX_PER_IP, LOGIN_WINDOW)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("errorMessage", TOO_MANY_REQUESTS_MESSAGE);
            model.addAttribute("enteredUsername", usernameOrEmail);
            return "auth/login";
        }

        HttpSession session = request.getSession();

        // 1) Đang bị khóa thì chặn luôn, không kiểm tra mật khẩu (mật khẩu đúng cũng không vào được)
        long lockMinutes = loginAttemptService.lockMinutesLeft(usernameOrEmail);
        if (lockMinutes > 0) {
            model.addAttribute("errorMessage", "Bạn đã nhập sai quá nhiều lần. Đăng nhập bị tạm khóa, "
                    + "vui lòng thử lại sau " + lockMinutes + " phút.");
            model.addAttribute("enteredUsername", usernameOrEmail);
            return "auth/login";
        }

        Optional<User> userOpt = userService.authenticate(usernameOrEmail, password);

        // 2) Sai thông tin: ghi nhận lần sai, nhắc số lần còn lại hoặc khóa
        if (userOpt.isEmpty()) {
            LoginAttemptService.FailureResult fail = loginAttemptService.recordFailure(usernameOrEmail);
            String msg;
            if (fail.locked()) {
                msg = "Bạn đã nhập sai " + LoginAttemptService.MAX_FAILED + " lần. Đăng nhập bị tạm khóa "
                        + fail.lockMinutes() + " phút.";
            } else if (fail.shouldWarn()) {
                msg = "Tên đăng nhập hoặc mật khẩu không chính xác! Bạn còn "
                        + fail.remaining() + " lần thử nữa, sau đó đăng nhập sẽ bị khóa "
                        + LoginAttemptService.LOCK_DURATION.toMinutes() + " phút.";
            } else {
                msg = "Tên đăng nhập hoặc mật khẩu không chính xác!";
            }
            model.addAttribute("errorMessage", msg);
            model.addAttribute("enteredUsername", usernameOrEmail);
            return "auth/login";
        }

        // 3) Đúng thông tin: xóa bộ đếm
        loginAttemptService.reset(usernameOrEmail);

        User user = userOpt.get();

        if (user.getStatus() == UserStatus.BLOCKED) {
            model.addAttribute("errorMessage", "Tài khoản này hiện đang bị khóa!");
            return "auth/login";
        }

        // Chống session fixation: cấp session ID mới sau khi đăng nhập thành công
        request.changeSessionId();
        session = request.getSession();
        // Xoay token CSRF: token của phiên chưa đăng nhập không còn dùng được cho phiên đã đăng nhập
        session.removeAttribute(CsrfRequestDataValueProcessor.SESSION_TOKEN);
        CsrfRequestDataValueProcessor.tokenFor(session);
        session.setAttribute(AuthInterceptor.SESSION_USER, user);

        String redirectUrl = (String) session.getAttribute("redirectAfterLogin");
        if (redirectUrl != null && !redirectUrl.isBlank()) {
            session.removeAttribute("redirectAfterLogin");
            // Chỉ chuyển hướng tới đường dẫn nội bộ (chống open redirect)
            if (isSafeInternalPath(redirectUrl)) {
                return "redirect:" + redirectUrl;
            }
        }

        return redirectByRole(user);
    }

    @GetMapping("/register")
    public String showRegisterForm(HttpSession session) {
        User currentUser = (User) session.getAttribute(AuthInterceptor.SESSION_USER);
        if (currentUser != null) {
            return redirectByRole(currentUser);
        }
        return "auth/register";
    }

    @PostMapping("/register")
    public String processRegister(@RequestParam("username") String username,
                                  @RequestParam("fullName") String fullName,
                                  @RequestParam("email") String email,
                                  @RequestParam("phone") String phone,
                                  @RequestParam("password") String password,
                                  @RequestParam("confirmPassword") String confirmPassword,
                                  HttpServletRequest request,
                                  HttpServletResponse response,
                                  Model model) {
        if (!rateLimitService.tryAcquire("register:" + RateLimitService.clientIp(request), REGISTER_MAX_PER_IP, REGISTER_WINDOW)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            fillRegisterForm(model, username, fullName, email, phone);
            model.addAttribute("errorMessage", TOO_MANY_REQUESTS_MESSAGE);
            return "auth/register";
        }

        if (!password.equals(confirmPassword)) {
            model.addAttribute("errorMessage", "Mật khẩu xác nhận không khớp!");
            fillRegisterForm(model, username, fullName, email, phone);
            return "auth/register";
        }

        try {
            userService.register(username, password, fullName, email, phone);
            return "redirect:/login?message=registered";
        } catch (IllegalArgumentException e) {
            model.addAttribute("errorMessage", e.getMessage());
            fillRegisterForm(model, username, fullName, email, phone);
            return "auth/register";
        }
    }

    // ============ Quên mật khẩu: gửi mã qua email ============
    @GetMapping("/forgot-password")
    public String showForgotPasswordForm(Model model) {
        model.addAttribute("step", 1);
        return "auth/forgot-password";
    }

    /** Bước 1: nhận email, gửi mã 6 số. Luôn trả về cùng một thông báo để không lộ email nào đã đăng ký. */
    @PostMapping("/forgot-password")
    public String sendResetCode(@RequestParam("email") String email,
                                HttpServletRequest request,
                                HttpServletResponse response,
                                Model model) {
        if (!rateLimitService.tryAcquire("forgot-ip:" + RateLimitService.clientIp(request), FORGOT_MAX_PER_IP, FORGOT_WINDOW)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("step", 1);
            model.addAttribute("errorMessage", TOO_MANY_REQUESTS_MESSAGE);
            return "auth/forgot-password";
        }

        // Giới hạn theo email: không gửi quá nhiều mã tới cùng một hộp thư. Vẫn hiện cùng một thông báo
        // dù có gửi hay không, để không lộ email nào đã đăng ký.
        String emailKey = email.trim().toLowerCase(Locale.ROOT);
        if (emailKey.length() > MAX_RATE_KEY_LENGTH) emailKey = emailKey.substring(0, MAX_RATE_KEY_LENGTH);
        if (rateLimitService.tryAcquire("forgot-email:" + emailKey, FORGOT_MAX_PER_EMAIL, FORGOT_EMAIL_WINDOW)) {
            passwordResetService.requestCode(email);
        }

        model.addAttribute("step", 2);
        model.addAttribute("email", email.trim());
        model.addAttribute("infoMessage", "Nếu email này đã đăng ký, Dino vừa gửi một mã xác minh 6 số tới hộp thư của bạn. "
                + "Mã có hiệu lực " + PasswordResetService.VALID_MINUTES + " phút (kiểm tra cả mục Spam).");
        return "auth/forgot-password";
    }

    /** Bước 2: nhận mã + mật khẩu mới. */
    @PostMapping("/forgot-password/reset")
    public String resetPassword(@RequestParam("email") String email,
                                @RequestParam("code") String code,
                                @RequestParam("newPassword") String newPassword,
                                @RequestParam("confirmPassword") String confirmPassword,
                                HttpServletRequest request,
                                HttpServletResponse response,
                                Model model) {
        model.addAttribute("step", 2);
        model.addAttribute("email", email.trim());

        if (!rateLimitService.tryAcquire("reset-ip:" + RateLimitService.clientIp(request), RESET_MAX_PER_IP, RESET_WINDOW)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            model.addAttribute("errorMessage", TOO_MANY_REQUESTS_MESSAGE);
            return "auth/forgot-password";
        }

        if (!newPassword.equals(confirmPassword)) {
            model.addAttribute("errorMessage", "Mật khẩu xác nhận không khớp!");
            return "auth/forgot-password";
        }
        try {
            UserService.validatePassword(newPassword);
        } catch (IllegalArgumentException e) {
            model.addAttribute("errorMessage", e.getMessage());
            return "auth/forgot-password";
        }

        PasswordResetService.Result result = passwordResetService.resetPassword(email, code, newPassword);
        switch (result) {
            case OK:
                // Mở khóa đăng nhập: người dùng vừa chứng minh được quyền sở hữu email và đã đặt mật khẩu mới
                loginAttemptService.reset(email);
                userService.findByEmail(email.trim()).ifPresent(u -> {
                    loginAttemptService.reset(u.getUsername());
                    loginAttemptService.reset(u.getEmail());
                });
                return "redirect:/login?message=password_reset";
            case TOO_MANY_ATTEMPTS:
                model.addAttribute("step", 1);
                model.addAttribute("errorMessage", "Bạn đã nhập sai mã quá nhiều lần. Vui lòng yêu cầu mã mới.");
                break;
            default:
                model.addAttribute("errorMessage", "Mã xác minh không đúng hoặc đã hết hạn. Vui lòng kiểm tra lại hoặc yêu cầu mã mới.");
        }
        return "auth/forgot-password";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return "redirect:/login?message=logged_out";
    }

    private void fillRegisterForm(Model model, String username, String fullName, String email, String phone) {
        model.addAttribute("username", username);
        model.addAttribute("fullName", fullName);
        model.addAttribute("email", email);
        model.addAttribute("phone", phone);
    }

    /** Đường dẫn nội bộ an toàn: bắt đầu bằng "/", không phải "//", không có "\" và không có ký tự điều khiển. */
    private static boolean isSafeInternalPath(String url) {
        if (url == null || !url.startsWith("/") || url.startsWith("//") || url.contains("\\")) return false;
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c < 0x20 || c == 0x7f) return false;
        }
        return true;
    }

    private String redirectByRole(User user) {
        if (user.getRole() == Role.ADMIN) {
            return "redirect:/admin/dashboard";
        } else if (user.getRole() == Role.MANAGER) {
            return "redirect:/manager/dashboard";
        } else {
            return "redirect:/user/dashboard";
        }
    }
}
