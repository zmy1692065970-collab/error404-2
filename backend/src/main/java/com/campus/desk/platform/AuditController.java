package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/**
 * 审计查询与保留清理（仅系统管理员，FR-10-05）。
 *
 * <p>查询只返回主体、动作、对象、结果、时间与请求标识，不包含对话正文、口令或令牌；
 * 支持按结果与主体名称筛选。清理接口调用 {@link AuditRetentionService}（与定时任务同一逻辑），
 * 供演示与验收时手动触发。</p>
 */
@RestController
@RequestMapping("/api/v1/platform")
class AuditController {

    public record AuditEventView(long id, LocalDateTime occurredAt, String actorName, String actorRole,
                                 String action, String targetType, String targetId, String result,
                                 String reason, String requestId) {
    }

    private final JdbcTemplate db;
    private final AuditRetentionService retention;

    AuditController(JdbcTemplate db, AuditRetentionService retention) {
        this.db = db;
        this.retention = retention;
    }

    @GetMapping("/audit-events")
    List<AuditEventView> recent(@RequestParam(required = false) String result,
                                @RequestParam(required = false) String actor,
                                @RequestParam(required = false, defaultValue = "50") int limit,
                                HttpSession session) {
        PlatformSession.requireRole(session, PlatformRole.ADMIN);
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        StringBuilder sql = new StringBuilder("""
                SELECT id, occurred_at, actor_name, actor_role, action, target_type, target_id, result, reason, request_id
                  FROM audit_event WHERE 1=1
                """);
        List<Object> args = new ArrayList<>();
        if (result != null && !result.isBlank()) {
            sql.append(" AND result = ?");
            args.add(result.strip().toUpperCase(Locale.ROOT));
        }
        if (actor != null && !actor.isBlank()) {
            sql.append(" AND LOWER(actor_name) LIKE LOWER(?)");
            args.add("%" + actor.strip() + "%");
        }
        sql.append(" ORDER BY id DESC LIMIT ?");
        args.add(safeLimit);
        return db.query(sql.toString(), (row, n) -> new AuditEventView(
                row.getLong("id"),
                row.getTimestamp("occurred_at").toLocalDateTime(),
                row.getString("actor_name"),
                row.getString("actor_role"),
                row.getString("action"),
                row.getString("target_type"),
                row.getString("target_id"),
                row.getString("result"),
                row.getString("reason"),
                row.getString("request_id")), args.toArray());
    }

    /** 清理超过保留期的审计事件（默认 180 天）；返回删除条数与当前保留天数。 */
    @PostMapping("/audit-events/cleanup")
    Map<String, Object> cleanup(HttpSession session) {
        PlatformSession.requireRole(session, PlatformRole.ADMIN);
        int removed = retention.cleanup();
        return Map.of("removed", removed, "retentionDays", retention.retentionDays());
    }
}
