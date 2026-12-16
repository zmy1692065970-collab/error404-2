package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 审计查询（仅系统管理员，FR-10-05）：只返回主体、动作、对象、结果、时间与请求标识，
 * 不包含对话正文、口令或令牌。
 */
@RestController
@RequestMapping("/api/v1/platform")
class AuditController {

    public record AuditEventView(long id, LocalDateTime occurredAt, String actorName, String actorRole,
                                 String action, String targetType, String targetId, String result,
                                 String reason, String requestId) {
    }

    private final JdbcTemplate db;

    AuditController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping("/audit-events")
    List<AuditEventView> recent(@RequestParam(required = false) String result,
                                @RequestParam(required = false, defaultValue = "50") int limit,
                                HttpSession session) {
        PlatformSession.requireRole(session, PlatformRole.ADMIN);
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        String filter = (result == null || result.isBlank()) ? null : result.strip().toUpperCase(java.util.Locale.ROOT);
        String sql = """
                SELECT id, occurred_at, actor_name, actor_role, action, target_type, target_id, result, reason, request_id
                  FROM audit_event
                """ + (filter == null ? "" : " WHERE result = ?") + " ORDER BY id DESC LIMIT ?";
        Object[] args = filter == null ? new Object[] {safeLimit} : new Object[] {filter, safeLimit};
        return db.query(sql, (row, n) -> new AuditEventView(
                row.getLong("id"),
                row.getTimestamp("occurred_at").toLocalDateTime(),
                row.getString("actor_name"),
                row.getString("actor_role"),
                row.getString("action"),
                row.getString("target_type"),
                row.getString("target_id"),
                row.getString("result"),
                row.getString("reason"),
                row.getString("request_id")), args);
    }
}
