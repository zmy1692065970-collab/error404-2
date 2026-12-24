package com.campus.desk.chat;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 问答卡片会话：根问题建立会话；追问或补充信息把有效期顺延；默认 30 分钟无新消息自动结束，
 * 用户也可以手动点"对话结束"立即结束。
 */
@Component
class QuestionConversationService {
    static final String ACTIVE = "ACTIVE";
    static final String ENDED = "ENDED";
    static final String REASON_USER = "USER";
    static final String REASON_EXPIRED = "EXPIRED";
    static final Duration TTL = Duration.ofMinutes(30);
    static final String ENDED_MESSAGE = "对话已结束，请重新提问。";

    record Conversation(long id, String student, String status, Instant createdAt, Instant updatedAt,
                        Instant expiresAt, Instant endedAt, String endReason) {}

    private final JdbcTemplate db;

    QuestionConversationService(JdbcTemplate db) {
        this.db = db;
    }

    Conversation start(long id, String student, Instant now) {
        Instant expiresAt = now.plus(TTL);
        db.update("INSERT INTO question_conversation(id, student, status, created_at, updated_at, expires_at) VALUES (?,?,?,?,?,?)",
                id, student, ACTIVE, Timestamp.from(now), Timestamp.from(now), Timestamp.from(expiresAt));
        return new Conversation(id, student, ACTIVE, now, now, expiresAt, null, null);
    }

    Conversation find(long id, String student) {
        var rows = db.query("SELECT * FROM question_conversation WHERE id=? AND student=?",
                (row, n) -> map(row), id, student);
        return rows.isEmpty() ? null : rows.get(0);
    }

    Conversation requireActive(long id, String student, Instant now) {
        expireDue(now);
        Conversation conversation = find(id, student);
        if (conversation == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ENDED_MESSAGE);
        }
        if (!ACTIVE.equals(conversation.status()) || !conversation.expiresAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ENDED_MESSAGE);
        }
        return conversation;
    }

    Conversation touch(long id, String student, Instant now) {
        Instant expiresAt = now.plus(TTL);
        db.update("UPDATE question_conversation SET updated_at=?, expires_at=? WHERE id=? AND student=? AND status='ACTIVE'",
                Timestamp.from(now), Timestamp.from(expiresAt), id, student);
        return find(id, student);
    }

    Conversation end(long id, String student, Instant now) {
        expireDue(now);
        Conversation conversation = find(id, student);
        if (conversation == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (ACTIVE.equals(conversation.status())) {
            db.update("UPDATE question_conversation SET status='ENDED', ended_at=?, end_reason=? WHERE id=? AND student=? AND status='ACTIVE'",
                    Timestamp.from(now), REASON_USER, id, student);
            conversation = find(id, student);
        }
        return conversation;
    }

    void expireDue(Instant now) {
        db.update("UPDATE question_conversation SET status='ENDED', ended_at=expires_at, end_reason=? WHERE status='ACTIVE' AND expires_at <= ?",
                REASON_EXPIRED, Timestamp.from(now));
    }

    Map<Long, Conversation> byStudent(String student) {
        Map<Long, Conversation> result = new HashMap<>();
        db.query("SELECT * FROM question_conversation WHERE student=?", row -> {
            Conversation conversation = map(row);
            result.put(conversation.id(), conversation);
        }, student);
        return result;
    }

    @Scheduled(fixedDelay = 60000)
    void expireScheduled() {
        expireDue(Instant.now());
    }

    private static Conversation map(ResultSet row) throws SQLException {
        Timestamp endedAt = row.getTimestamp("ended_at");
        return new Conversation(row.getLong("id"), row.getString("student"), row.getString("status"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(),
                row.getTimestamp("expires_at").toInstant(), endedAt == null ? null : endedAt.toInstant(),
                row.getString("end_reason"));
    }
}
