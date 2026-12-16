package com.campus.desk.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 审计写入入口（成员 A 平台与权限；FR-10、BR-15）。
 *
 * <ul>
 *   <li>成功的重要操作：由调用方在其业务事务内调用 {@code record / recordBy}，
 *       JDBC 写入与业务共用同一事务，审计失败则业务整体回滚（BR-15）。</li>
 *   <li>登录失败 / 越权拒绝：业务尚未发生，用 {@code recordLoginFailure / denied} 独立写入，
 *       写入失败只记录本地日志，不把拒绝改成允许（ADR-10）。</li>
 * </ul>
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
    public static final String LOGIN_FAILED = "LOGIN_FAILED";
    public static final String LOGOUT = "LOGOUT";
    public static final String REGISTER = "STUDENT_REGISTERED";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";

    public static final String RESULT_SUCCESS = "SUCCESS";
    public static final String RESULT_DENIED = "DENIED";
    public static final String RESULT_FAILED = "FAILED";

    private final JdbcTemplate db;
    private final TransactionTemplate independentTx;

    AuditService(JdbcTemplate db, PlatformTransactionManager transactionManager) {
        this.db = db;
        this.independentTx = new TransactionTemplate(transactionManager);
        this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 记录当前身份的成功操作（与调用方事务同一事务）。 */
    public void record(PlatformIdentity actor, String action, String targetType, String targetId, String result,
                       String reason) {
        insert(actor == null ? null : actor.id(), actor == null ? null : actor.displayName(),
                actor == null ? null : actor.role(), action, targetType, targetId, result, reason);
    }

    /** 记录已有身份信息的操作（成员 C 的知识流水线使用 actor 名称 / 角色）。 */
    public void recordBy(String actorName, String actorRole, String action, String targetType, String targetId,
                         String result, String reason) {
        insert(null, actorName, actorRole, action, targetType, targetId, result, reason);
    }

    public void recordLoginSuccess(PlatformIdentity identity) {
        record(identity, LOGIN_SUCCESS, "ACCOUNT", identity.id(), RESULT_SUCCESS, null);
    }

    /** 登录失败：没有已认证身份，只记录尝试的账号名；独立写入、失败不外抛。 */
    public void recordLoginFailure(String username, String reason) {
        try {
            independent(() -> insert(null, trim(username, 64), null, LOGIN_FAILED, "ACCOUNT",
                    trim(username, 64), RESULT_FAILED, reason));
        } catch (RuntimeException failure) {
            log.warn("登录失败审计写入失败 username={} reason={}", username, reason, failure);
        }
    }

    /** 越权拒绝：独立事务写入（不随业务回滚），失败只写本地兜底日志（不改变拒绝结果）。 */
    public void denied(PlatformIdentity actor, String action, String targetType, String targetId, String reason) {
        try {
            independent(() -> record(actor, action, targetType, targetId, RESULT_DENIED, reason));
        } catch (RuntimeException failure) {
            log.warn("拒绝审计写入失败 action={} target={} reason={}", action, targetId, reason, failure);
        }
    }

    public void deniedBy(String actorName, String actorRole, String action, String targetType, String targetId,
                         String reason) {
        try {
            independent(() -> recordBy(actorName, actorRole, action, targetType, targetId, RESULT_DENIED, reason));
        } catch (RuntimeException failure) {
            log.warn("拒绝审计写入失败 action={} target={} reason={}", action, targetId, reason, failure);
        }
    }

    private void independent(Runnable work) {
        independentTx.executeWithoutResult(status -> work.run());
    }

    private void insert(String actorId, String actorName, String actorRole, String action, String targetType,
                        String targetId, String result, String reason) {
        db.update("""
                INSERT INTO audit_event(occurred_at, actor_id, actor_name, actor_role, action, target_type,
                                        target_id, result, reason, request_id)
                VALUES (CURRENT_TIMESTAMP, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                trim(actorId, 36), trim(actorName, 64), trim(actorRole, 24), trim(action, 64),
                trim(targetType, 32), trim(targetId, 64), trim(result, 16), trim(reason, 300), requestId());
    }

    private static String requestId() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            Object value = servlet.getRequest().getAttribute(PlatformRequestFilter.ATTRIBUTE);
            if (value instanceof String id) {
                return trim(id, 64);
            }
        }
        return "-";
    }

    private static String trim(String value, int max) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        return text.length() <= max ? text : text.substring(0, max);
    }
}
