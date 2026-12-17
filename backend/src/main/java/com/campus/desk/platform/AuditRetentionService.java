package com.campus.desk.platform;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 审计事件保留与清理（BR-16 候选值 180 天，S4）。
 *
 * <p>每天定时清理过期审计事件，并追加一条 {@code AUDIT_RETENTION_CLEANED} 记录说明清理时间与条数。
 * 保留天数可配置（{@code campus.audit.retention-days}）；真实政策确认前该值仅为候选值。
 * 清理失败只记日志，不影响新增审计与业务。</p>
 */
@Service
public class AuditRetentionService {

    private static final Logger log = LoggerFactory.getLogger(AuditRetentionService.class);

    private final JdbcTemplate db;
    private final AuditService audit;
    private final long retentionDays;

    AuditRetentionService(JdbcTemplate db, AuditService audit,
                          @Value("${campus.audit.retention-days:180}") long retentionDays) {
        this.db = db;
        this.audit = audit;
        this.retentionDays = Math.max(1, retentionDays);
    }

    public long retentionDays() {
        return retentionDays;
    }

    /** 每天 03:30 清理过期审计事件（cron 可配置）。 */
    @Scheduled(cron = "${campus.audit.cleanup-cron:0 30 3 * * *}")
    public void scheduledCleanup() {
        try {
            int removed = cleanup();
            if (removed > 0) {
                log.info("审计保留清理完成：保留 {} 天，清理 {} 条", retentionDays, removed);
            }
        } catch (RuntimeException failure) {
            log.warn("审计保留清理失败：{}", failure.getMessage());
        }
    }

    /** 清理早于保留期的审计事件，返回删除条数；管理员演示接口与定时任务共用。 */
    public int cleanup() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        int removed = db.update("DELETE FROM audit_event WHERE occurred_at < ?", Timestamp.valueOf(cutoff));
        audit.recordBy("system", "SYSTEM", "AUDIT_RETENTION_CLEANED", "AUDIT_EVENT", null,
                AuditService.RESULT_SUCCESS,
                "removed=" + removed + "; retentionDays=" + retentionDays + "; cutoff=" + cutoff.withNano(0));
        return removed;
    }
}
