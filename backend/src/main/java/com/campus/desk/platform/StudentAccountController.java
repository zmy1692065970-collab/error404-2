package com.campus.desk.platform;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 学生账号注册 / 登录 / 当前身份 / 退出。
 *
 * <p>会话身份由 {@link PlatformSession} 统一写入：学生登录会清掉同一会话中的工作人员身份，
 * 避免同一浏览器里学生与工作人员身份混用。</p>
 */
@RestController
@RequestMapping("/api/v1/auth")
class StudentAccountController {
    record Credentials(String username, String password) {}
    private record Account(String id, String hash) {}
    private final JdbcTemplate db;
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());
    private final AuditService audit;

    StudentAccountController(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @PostMapping(value = "/register", consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> register(@RequestBody Credentials form, HttpServletRequest request) {
        String username = normalize(form.username());
        if (!username.matches("[a-z0-9_]{4,24}") || form.password() == null
                || form.password().length() < 8 || form.password().length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请检查账号和密码格式");
        }
        String id = UUID.randomUUID().toString();
        try {
            db.update("INSERT INTO student_account(id,username,password_hash) VALUES (?,?,?)",
                    id, username, passwords.encode(form.password()));
        } catch (DuplicateKeyException taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这个账号已经注册");
        }
        PlatformIdentity identity = signIn(request, id, username);
        audit.record(identity, AuditService.REGISTER, "STUDENT_ACCOUNT", id, AuditService.RESULT_SUCCESS, null);
        return identity.toView();
    }

    @PostMapping(value = "/login", consumes = "application/json")
    Map<String, Object> login(@RequestBody Credentials form, HttpServletRequest request) {
        String username = normalize(form.username());
        if (form.password() == null || form.password().length() > 128 || username.length() > 24) {
            audit.recordLoginFailure(username, "凭据格式不正确");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        var accounts = db.query("SELECT id,password_hash FROM student_account WHERE username=?",
                (row, n) -> new Account(row.getString(1), row.getString(2)), username);
        var account = accounts.stream().findFirst().orElse(new Account(null, dummyHash));
        if (!passwords.matches(form.password(), account.hash()) || account.id() == null) {
            audit.recordLoginFailure(username, "账号或密码不正确");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        PlatformIdentity identity = signIn(request, account.id(), username);
        audit.recordLoginSuccess(identity);
        return identity.toView();
    }

    @GetMapping("/me")
    Map<String, Object> me(HttpSession session) {
        return PlatformSession.require(session).toView();
    }

    @PostMapping(value = "/logout", consumes = "application/json")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        PlatformIdentity current = PlatformSession.current(session);
        if (session != null) {
            session.invalidate();
        }
        if (current != null) {
            audit.record(current, AuditService.LOGOUT, "ACCOUNT", current.id(), AuditService.RESULT_SUCCESS, null);
        }
    }

    private static String normalize(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    private static PlatformIdentity signIn(HttpServletRequest request, String id, String username) {
        var session = request.getSession();
        request.changeSessionId();
        PlatformIdentity identity = PlatformIdentity.student(id, username);
        PlatformSession.signInStudent(session, id, username);
        return identity;
    }
}
