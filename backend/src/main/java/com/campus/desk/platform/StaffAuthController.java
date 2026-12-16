package com.campus.desk.platform;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 工作人员账号登录（人工客服 / 知识维护 / 系统管理员共用入口）。
 *
 * <p>登录成功后把角色与授权部门写入 HttpSession；账号与口令只保存哈希（PBKDF2），
 * 失败时同样不透露账号是否存在。演示账号由 {@code data.sql} 的种子数据提供，
 * 仅用于本地演示（详见 docs/本地复现教程.md）。</p>
 */
@RestController
@RequestMapping("/api/v1/auth/staff")
class StaffAuthController {

    record Credentials(String username, String password) {}

    private record Account(String id, String username, String name, String hash, String role,
                           String departments, boolean enabled) {}

    private final JdbcTemplate db;
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = passwords.encode(java.util.UUID.randomUUID().toString());
    private final AuditService audit;

    StaffAuthController(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @PostMapping(value = "/login", consumes = "application/json")
    Map<String, Object> login(@RequestBody Credentials form, HttpServletRequest request) {
        String username = normalize(form == null ? null : form.username());
        String password = form == null ? null : form.password();
        if (username.isEmpty() || username.length() > 24 || password == null || password.length() > 128) {
            audit.recordLoginFailure(username, "凭据格式不正确");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        var rows = db.query("""
                SELECT id, username, name, password_hash, role, departments, enabled
                  FROM staff_account WHERE username=?
                """,
                (row, n) -> new Account(row.getString(1), row.getString(2), row.getString(3), row.getString(4),
                        row.getString(5), row.getString(6), row.getBoolean(7)), username);
        Account account = rows.stream().findFirst()
                .orElse(new Account(null, username, null, dummyHash, null, "", false));
        boolean matched = account.id() != null && passwords.matches(password, account.hash());
        if (!matched) {
            // 账号不存在与密码错误使用同一提示，不透露账号是否存在
            audit.recordLoginFailure(username, "账号或密码不正确");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        if (!account.enabled()) {
            audit.recordLoginFailure(username, "账号已停用");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        PlatformRole role;
        try {
            role = PlatformRole.valueOf(account.role());
        } catch (IllegalArgumentException | NullPointerException unknownRole) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号配置异常，请联系管理员");
        }
        PlatformIdentity identity = PlatformIdentity.staff(account.id(), account.username(), account.name(), role,
                PlatformSession.departments(account.departments()));
        var session = request.getSession(true);
        request.changeSessionId();
        PlatformSession.signInStaff(session, identity);
        audit.recordLoginSuccess(identity);
        return identity.toView();
    }

    private static String normalize(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }
}
