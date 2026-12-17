package com.campus.desk.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 统一身份认证（SSO）登录入口（UC-01、SRS IF-01）。
 *
 * <p>登录成功后写入与本地登录相同的会话身份；学生账号不存在时按需创建本地学籍记录；
 * 工作人员必须已在 {@code staff_account} 开通且启用，角色与部门取本系统数据，
 * 不信任外部服务返回的权限字段。SSO 未配置 / 不可用时明确返回 503，不降级为默认允许。</p>
 */
@RestController
@RequestMapping("/api/v1/auth/sso")
class SsoAuthController {

    record TicketForm(String ticket) {}

    private final SsoVerifier verifier;
    private final JdbcTemplate db;
    private final AuditService audit;
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    SsoAuthController(SsoVerifier verifier, JdbcTemplate db, AuditService audit) {
        this.verifier = verifier;
        this.db = db;
        this.audit = audit;
    }

    @PostMapping(value = "/login", consumes = "application/json")
    Map<String, Object> login(@RequestBody TicketForm form, HttpServletRequest request) {
        String ticket = form == null || form.ticket() == null ? "" : form.ticket().strip();
        if (ticket.isEmpty() || ticket.length() > 512) {
            audit.recordLoginFailure("sso", "统一身份认证票据格式不正确");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "统一身份认证票据无效");
        }
        SsoVerifier.SsoIdentity user;
        try {
            user = verifier.verify(ticket);
        } catch (ResponseStatusException failure) {
            audit.recordLoginFailure("sso", "统一身份认证验证失败：" + failure.getReason());
            throw failure;
        }
        if (user == null) {
            audit.recordLoginFailure("sso", "统一身份认证票据无效");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "统一身份认证票据无效或已过期");
        }
        PlatformIdentity identity = PlatformIdentity.KIND_STUDENT.equals(user.kind())
                ? studentIdentity(user)
                : staffIdentity(user);
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        if (identity.isStudent()) {
            PlatformSession.signInStudent(session, identity.id(), identity.username());
        } else {
            PlatformSession.signInStaff(session, identity);
        }
        audit.recordLoginSuccess(identity);
        return identity.toView();
    }

    private PlatformIdentity studentIdentity(SsoVerifier.SsoIdentity user) {
        String username = user.username();
        if (username.length() > 24) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "统一身份认证返回的账号不合法");
        }
        List<String> ids = db.query("SELECT id FROM student_account WHERE username=?",
                (row, n) -> row.getString(1), username);
        if (!ids.isEmpty()) {
            return PlatformIdentity.student(ids.get(0), username);
        }
        String id = UUID.randomUUID().toString();
        // SSO 学生只在本地保留账号映射；随机口令占位，不能用于本地口令登录
        db.update("INSERT INTO student_account(id, username, password_hash) VALUES (?,?,?)",
                id, username, passwords.encode(UUID.randomUUID().toString()));
        return PlatformIdentity.student(id, username);
    }

    private PlatformIdentity staffIdentity(SsoVerifier.SsoIdentity user) {
        var rows = db.query("""
                SELECT id, username, name, role, departments, enabled FROM staff_account WHERE username=?
                """, (row, n) -> new Object[] {row.getString(1), row.getString(2), row.getString(3),
                row.getString(4), row.getString(5), row.getBoolean(6)}, user.username());
        if (rows.isEmpty() || !Boolean.TRUE.equals(rows.get(0)[5])) {
            audit.recordLoginFailure(user.username(), "统一身份认证账号未在本系统开通或已停用");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "该统一身份认证账号未在本系统开通或已停用");
        }
        Object[] row = rows.get(0);
        PlatformRole role;
        try {
            role = PlatformRole.valueOf(String.valueOf(row[3]));
        } catch (IllegalArgumentException unknownRole) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "工作人员账号配置异常，请联系管理员");
        }
        return PlatformIdentity.staff(String.valueOf(row[0]), String.valueOf(row[1]), String.valueOf(row[2]), role,
                PlatformSession.departments(row[4] == null ? null : String.valueOf(row[4])));
    }
}
