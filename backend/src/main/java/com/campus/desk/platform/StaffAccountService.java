package com.campus.desk.platform;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 工作人员账号、角色与授权部门管理（仅系统管理员，FR-01-05）。
 *
 * <p>所有变更与审计在同一事务内完成；系统至少保留一个启用的系统管理员，
 * 且管理员不能停用或降级自己，避免把自己锁在门外。</p>
 */
@Service
public class StaffAccountService {

    public static final List<String> ROLES = List.of("STAFF", "AGENT", "ADMIN");
    /** 承接部门使用规范全称，避免把“校园卡”这类业务名称当作部门。 */
    public static final List<String> DEPARTMENTS = List.of("教务处", "学生事务中心", "后勤保障处", "校园卡服务中心");

    public record StaffForm(String username, String name, String role, List<String> departments,
                            String password, Boolean enabled) {}

    public record StaffView(String id, String username, String name, String role, List<String> departments,
                            boolean enabled, LocalDateTime createdAt) {}

    private record Row(String id, String username, String name, String hash, String role, String departments,
                       boolean enabled, LocalDateTime createdAt) {}

    private final JdbcTemplate db;
    private final AuditService audit;
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    StaffAccountService(JdbcTemplate db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    public List<StaffView> list() {
        return db.query("""
                SELECT id, username, name, password_hash, role, departments, enabled, created_at
                  FROM staff_account ORDER BY CASE role WHEN 'ADMIN' THEN 0 WHEN 'STAFF' THEN 1 ELSE 2 END, username
                """, (row, n) -> toView(mapRow(row)));
    }

    @Transactional
    public StaffView create(PlatformIdentity actor, StaffForm form) {
        if (form == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少请求内容");
        }
        String username = normalizeUsername(form.username());
        String name = cleanName(form.name());
        String role = normalizeRole(form.role());
        List<String> departments = normalizeDepartments(role, form.departments());
        if (form.password() == null || form.password().length() < 8 || form.password().length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码长度需为 8~128 位");
        }
        boolean enabled = form.enabled() == null || form.enabled();
        String id = UUID.randomUUID().toString();
        try {
            db.update("""
                    INSERT INTO staff_account(id, username, name, password_hash, role, departments, enabled)
                    VALUES (?,?,?,?,?,?,?)
                    """, id, username, name, passwords.encode(form.password()), role,
                    String.join(",", departments), enabled);
        } catch (DuplicateKeyException taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "这个工作人员账号已经存在");
        }
        audit.record(actor, "STAFF_ACCOUNT_CREATED", "STAFF_ACCOUNT", id, AuditService.RESULT_SUCCESS,
                username + " / " + role + (departments.isEmpty() ? "" : " / " + String.join(",", departments)));
        return find(id);
    }

    @Transactional
    public StaffView update(PlatformIdentity actor, String id, StaffForm form) {
        if (form == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少请求内容");
        }
        Row existing = require(id);
        String name = form.name() == null ? existing.name() : cleanName(form.name());
        String role = form.role() == null ? existing.role() : normalizeRole(form.role());
        List<String> departments = form.departments() == null
                ? ("AGENT".equals(role) ? existingDepartments(existing) : List.of())
                : normalizeDepartments(role, form.departments());
        boolean enabled = form.enabled() == null ? existing.enabled() : form.enabled();
        String hash = existing.hash();
        boolean passwordReset = false;
        if (form.password() != null && !form.password().isBlank()) {
            if (form.password().length() < 8 || form.password().length() > 128) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码长度需为 8~128 位");
            }
            hash = passwords.encode(form.password());
            passwordReset = true;
        }
        if (actor.id().equals(id)) {
            if (!enabled) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "不能停用当前登录的管理员账户");
            }
            if (!"ADMIN".equals(role)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "不能降级当前登录的管理员账户");
            }
        }
        boolean wasAdmin = "ADMIN".equals(existing.role()) && existing.enabled();
        boolean stillAdmin = "ADMIN".equals(role) && enabled;
        if (wasAdmin && !stillAdmin && countOtherEnabledAdmins(id) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "系统至少需要保留一个启用的系统管理员");
        }
        db.update("""
                UPDATE staff_account SET name=?, password_hash=?, role=?, departments=?, enabled=? WHERE id=?
                """, name, hash, role, String.join(",", departments), enabled, id);
        List<String> changes = new ArrayList<>();
        if (!existing.name().equals(name)) changes.add("姓名 " + existing.name() + "→" + name);
        if (!existing.role().equals(role)) changes.add("角色 " + existing.role() + "→" + role);
        if (!existingDepartments(existing).equals(departments)) {
            changes.add("部门 [" + String.join(",", existingDepartments(existing)) + "]→["
                    + String.join(",", departments) + "]");
        }
        if (existing.enabled() != enabled) changes.add(enabled ? "启用账号" : "停用账号");
        if (passwordReset) changes.add("重置密码");
        audit.record(actor, "STAFF_ACCOUNT_UPDATED", "STAFF_ACCOUNT", id, AuditService.RESULT_SUCCESS,
                changes.isEmpty() ? "无字段变化" : String.join("；", changes));
        return find(id);
    }

    public StaffView find(String id) {
        return toView(require(id));
    }

    private Row require(String id) {
        List<Row> rows = db.query("""
                SELECT id, username, name, password_hash, role, departments, enabled, created_at
                  FROM staff_account WHERE id=?
                """, (row, n) -> mapRow(row), id);
        return rows.stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "工作人员账号不存在"));
    }

    private long countOtherEnabledAdmins(String excludeId) {
        Long count = db.queryForObject(
                "SELECT COUNT(*) FROM staff_account WHERE role='ADMIN' AND enabled=TRUE AND id<>?",
                Long.class, excludeId);
        return count == null ? 0 : count;
    }

    private static Row mapRow(java.sql.ResultSet row) throws java.sql.SQLException {
        Timestamp createdAt = row.getTimestamp("created_at");
        return new Row(row.getString("id"), row.getString("username"), row.getString("name"),
                row.getString("password_hash"), row.getString("role"), row.getString("departments"),
                row.getBoolean("enabled"), createdAt == null ? null : createdAt.toLocalDateTime());
    }

    private static StaffView toView(Row row) {
        return new StaffView(row.id(), row.username(), row.name(), row.role(),
                PlatformSession.departments(row.departments()), row.enabled(), row.createdAt());
    }

    private static List<String> existingDepartments(Row row) {
        return PlatformSession.departments(row.departments());
    }

    private static String normalizeUsername(String raw) {
        String username = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z0-9_]{4,24}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "账号需为 4~24 位字母、数字或下划线");
        }
        return username;
    }

    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "姓名需为 1~64 个字符");
        }
        return name;
    }

    private static String normalizeRole(String raw) {
        String role = raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "角色只能是知识维护（STAFF）、人工客服（AGENT）或系统管理员（ADMIN）");
        }
        return role;
    }

    private static List<String> normalizeDepartments(String role, List<String> raw) {
        if (!"AGENT".equals(role)) {
            return List.of();
        }
        List<String> list = new ArrayList<>();
        if (raw != null) {
            for (String value : raw) {
                if (value == null) continue;
                String department = value.strip();
                if (department.isEmpty()) continue;
                if (!DEPARTMENTS.contains(department)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "授权部门不在可选范围：" + department);
                }
                if (!list.contains(department)) list.add(department);
            }
        }
        if (list.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "人工客服至少需要授权一个部门");
        }
        return list;
    }
}
