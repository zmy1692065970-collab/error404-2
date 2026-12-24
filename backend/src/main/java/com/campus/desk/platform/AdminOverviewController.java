package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统管理首页的数据汇总（仅系统管理员）。
 *
 * <p>只暴露账号、审计与平台内容的聚合数据，不返回口令、会话或业务正文。
 * 管理员依旧不能借此审核知识或处理咨询单；"平台数据速览"只读、不可操作。</p>
 */
@RestController
@RequestMapping("/api/v1/platform")
class AdminOverviewController {

    public record Overview(LocalDateTime generatedAt, StaffStats staff, long students, long publishedKnowledge,
                           long openTickets, AuditStats audit, long retentionDays) {}

    public record StaffStats(long total, long enabled, long disabled, Map<String, Long> byRole,
                             Map<String, Long> coverage) {}

    public record AuditStats(long total, long success, long denied, long failed, long last7Days,
                             List<DailyTrend> trend, List<ActionStat> topActions, List<RecentAlert> recentAlerts) {}

    public record DailyTrend(String date, long total, long issues) {}

    public record ActionStat(String action, long total, long issues) {}

    public record RecentAlert(long id, LocalDateTime occurredAt, String actorName, String actorRole,
                              String action, String targetType, String targetId, String result, String reason) {}

    private final StaffAccountService staff;
    private final JdbcTemplate db;
    private final AuditRetentionService retention;

    AdminOverviewController(StaffAccountService staff, JdbcTemplate db, AuditRetentionService retention) {
        this.staff = staff;
        this.db = db;
        this.retention = retention;
    }

    @GetMapping("/overview")
    Overview overview(HttpSession session) {
        PlatformSession.requireRole(session, PlatformRole.ADMIN);

        List<StaffAccountService.StaffView> accounts = staff.list();
        Map<String, Long> byRole = new LinkedHashMap<>();
        for (String role : StaffAccountService.ROLES) byRole.put(role, 0L);
        Map<String, Long> coverage = new LinkedHashMap<>();
        for (String department : StaffAccountService.DEPARTMENTS) coverage.put(department, 0L);
        long enabled = 0;
        for (StaffAccountService.StaffView account : accounts) {
            if (account.enabled()) {
                enabled++;
                byRole.merge(account.role(), 1L, Long::sum);
                if ("AGENT".equals(account.role())) {
                    for (String department : account.departments()) {
                        coverage.computeIfPresent(department, (key, count) -> count + 1);
                    }
                }
            }
        }
        StaffStats staffStats = new StaffStats(accounts.size(), enabled, accounts.size() - enabled,
                byRole, coverage);

        LocalDate today = LocalDate.now();
        LocalDate firstTrendDay = today.minusDays(6);
        LocalDateTime trendStart = firstTrendDay.atStartOfDay();
        Map<LocalDate, DailyTrend> daily = new LinkedHashMap<>();
        for (int offset = 0; offset < 7; offset++) {
            LocalDate day = firstTrendDay.plusDays(offset);
            daily.put(day, new DailyTrend(day.toString(), 0, 0));
        }
        db.query("""
                SELECT CAST(occurred_at AS DATE) AS day_key, COUNT(*) AS total,
                       COUNT(CASE WHEN result <> 'SUCCESS' THEN 1 END) AS issues
                  FROM audit_event WHERE occurred_at >= ?
                 GROUP BY CAST(occurred_at AS DATE)
                """, row -> {
                    Date day = row.getDate("day_key");
                    if (day != null) {
                        daily.put(day.toLocalDate(), new DailyTrend(day.toLocalDate().toString(),
                                row.getLong("total"), row.getLong("issues")));
                    }
                }, Timestamp.valueOf(trendStart));
        List<DailyTrend> trend = new ArrayList<>(daily.values());
        long last7Days = trend.stream().mapToLong(DailyTrend::total).sum();

        long total = count("SELECT COUNT(*) FROM audit_event");
        long success = count("SELECT COUNT(*) FROM audit_event WHERE result = 'SUCCESS'");
        long denied = count("SELECT COUNT(*) FROM audit_event WHERE result = 'DENIED'");
        long failed = count("SELECT COUNT(*) FROM audit_event WHERE result = 'FAILED'");

        List<ActionStat> topActions = db.query("""
                SELECT action, COUNT(*) AS total, COUNT(CASE WHEN result <> 'SUCCESS' THEN 1 END) AS issues
                  FROM audit_event WHERE occurred_at >= ?
                 GROUP BY action ORDER BY total DESC, action LIMIT 8
                """, (row, number) -> new ActionStat(row.getString("action"), row.getLong("total"),
                row.getLong("issues")), Timestamp.valueOf(today.minusDays(29).atStartOfDay()));

        List<RecentAlert> recentAlerts = db.query("""
                SELECT id, occurred_at, actor_name, actor_role, action, target_type, target_id, result, reason
                  FROM audit_event WHERE result IN ('FAILED', 'DENIED')
                 ORDER BY id DESC LIMIT 6
                """, (row, number) -> new RecentAlert(
                row.getLong("id"),
                row.getTimestamp("occurred_at").toLocalDateTime(),
                row.getString("actor_name"),
                row.getString("actor_role"),
                row.getString("action"),
                row.getString("target_type"),
                row.getString("target_id"),
                row.getString("result"),
                row.getString("reason")));

        AuditStats auditStats = new AuditStats(total, success, denied, failed, last7Days,
                trend, topActions, recentAlerts);
        return new Overview(LocalDateTime.now().withNano(0), staffStats,
                count("SELECT COUNT(*) FROM student_account"),
                count("SELECT COUNT(*) FROM knowledge_item WHERE published_version_id IS NOT NULL"),
                count("SELECT COUNT(*) FROM student_ticket WHERE status NOT IN ('已关闭', '已撤销')"),
                auditStats, retention.retentionDays());
    }

    private long count(String sql) {
        Long value = db.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }
}
