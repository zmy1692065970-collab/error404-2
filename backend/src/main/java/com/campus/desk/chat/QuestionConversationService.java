package com.campus.desk.chat;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(QuestionConversationService.class);
    static final String ACTIVE = "ACTIVE";
    static final String ENDED = "ENDED";
    static final String REASON_USER = "USER";
    static final String REASON_EXPIRED = "EXPIRED";
    static final Duration TTL = Duration.ofMinutes(30);
    static final String ENDED_MESSAGE = "对话已结束，请重新提问。";

    record Conversation(long id, String student, String status, Instant createdAt, Instant updatedAt,
                        Instant expiresAt, Instant endedAt, String endReason, ConversationMemory memory) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;

    QuestionConversationService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    Conversation start(long id, String student, Instant now) {
        Instant expiresAt = now.plus(TTL);
        db.update("INSERT INTO question_conversation(id, student, status, created_at, updated_at, expires_at) VALUES (?,?,?,?,?,?)",
                id, student, ACTIVE, Timestamp.from(now), Timestamp.from(now), Timestamp.from(expiresAt));
        return new Conversation(id, student, ACTIVE, now, now, expiresAt, null, null, ConversationMemory.EMPTY);
    }

    /** 只把信息记到当前这一次对话上（新对话不继承，也不改动学生个人资料）。 */
    void remember(long id, String student, String text) {
        Conversation conversation = find(id, student);
        if (conversation == null || text == null || text.isBlank()) return;
        ConversationMemory merged = conversation.memory().withText(text);
        try {
            db.update("UPDATE question_conversation SET memory=? WHERE id=? AND student=?",
                    json.writeValueAsString(merged), id, student);
        } catch (JsonProcessingException e) {
            log.warn("对话记忆序列化失败: {}", e.getMessage());
        }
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

    private Conversation map(ResultSet row) throws SQLException {
        Timestamp endedAt = row.getTimestamp("ended_at");
        return new Conversation(row.getLong("id"), row.getString("student"), row.getString("status"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(),
                row.getTimestamp("expires_at").toInstant(), endedAt == null ? null : endedAt.toInstant(),
                row.getString("end_reason"), parseMemory(row.getString("memory")));
    }

    private ConversationMemory parseMemory(String raw) {
        if (raw == null || raw.isBlank()) return ConversationMemory.EMPTY;
        try {
            ConversationMemory memory = json.readValue(raw, ConversationMemory.class);
            return memory == null ? ConversationMemory.EMPTY : memory;
        } catch (JsonProcessingException e) {
            log.warn("对话记忆解析失败，按空记忆处理: {}", e.getMessage());
            return ConversationMemory.EMPTY;
        }
    }
}
