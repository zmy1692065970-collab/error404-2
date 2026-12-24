package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.platform.StudentProfileService;
import com.campus.desk.platform.StudentSession;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/v1/questions")
class QuestionController {
    private static final Logger log = LoggerFactory.getLogger(QuestionController.class);
    record Question(String text, Long replyTo) {}
    /** detail 为 null 表示不修改已有补充说明；空字符串表示清空。 */
    record Feedback(String value, String detail) {}
    record Answer(long id, String text, String answer, String source, String kind, Evidence evidence,
                  Instant answeredAt, String contextQuestion, String feedback, String feedbackDetail,
                  List<String> choices, Long conversationId, Long replyTo, String conversationStatus,
                  Instant conversationExpiresAt, Instant conversationEndedAt, String conversationEndReason,
                  List<Answer> turns) {}
    record ConversationView(long conversationId, String status, Instant expiresAt, Instant endedAt, String endReason) {}
    private final ChatResolver resolver;
    private final QuestionConversationService conversations;
    private final StudentProfileService profiles;
    private final JdbcTemplate db;
    private final SimpleJdbcInsert insert;
    private final ObjectMapper json;

    QuestionController(ChatResolver resolver, QuestionConversationService conversations,
                       StudentProfileService profiles, JdbcTemplate db, ObjectMapper json) {
        this.resolver = resolver;
        this.conversations = conversations;
        this.profiles = profiles;
        this.db = db;
        this.json = json;
        this.insert = new SimpleJdbcInsert(db).withTableName("student_question").usingGeneratedKeyColumns("id");
    }

    private record Prepared(String student, String text, String context, Long replyTo, Long conversationId,
                            ConversationMemory memory) {}

    /**
     * 同步校验归属与输入：未登录 401、文本非法 400、回复对象不存在 404。
     * 回复（追问/补充信息）必须挂在仍在有效期内的本人会话上；已结束或超时的会话返回 409。
     */
    private Prepared prepare(HttpSession session, Question input) {
        String student = StudentSession.student(session);
        String text = StudentSession.requiredText(input.text());
        if (input.replyTo() == null) {
            return new Prepared(student, text, null, null, null, ConversationMemory.EMPTY);
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var parent = db.query("SELECT conversation_id FROM student_question WHERE id=? AND student=?",
                (row, n) -> {
                    long value = row.getLong(1);
                    return row.wasNull() ? null : value;
                }, input.replyTo(), student);
        if (parent.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Long rootId = parent.get(0);
        if (rootId == null) throw new ResponseStatusException(HttpStatus.CONFLICT, QuestionConversationService.ENDED_MESSAGE);
        var conversation = conversations.requireActive(rootId, student, now);
        List<String> asked = db.query("SELECT question FROM student_question WHERE student=? AND conversation_id=? ORDER BY id",
                (row, n) -> row.getString(1), student, rootId);
        String context = conversationContext(asked);
        if (context == null || context.isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, QuestionConversationService.ENDED_MESSAGE);
        }
        return new Prepared(student, text, context, input.replyTo(), rootId, conversation.memory());
    }

    /**
     * 追问上下文：原问题 + 该会话里此前各轮用户输入（身份、校区等补充信息），最多保留最近 6 条、总长 900 字。
     * 这样多轮追问（如先答"我是本科生"再问"国家奖学金"）不会丢掉已经确认过的信息。
     */
    static String conversationContext(List<String> asked) {
        if (asked == null || asked.isEmpty()) return null;
        StringBuilder context = new StringBuilder(asked.get(0));
        int from = Math.max(1, asked.size() - 6);
        for (int i = from; i < asked.size(); i++) {
            String q = asked.get(i);
            if (q == null || q.isBlank()) continue;
            if (q.matches("^(谢谢|好的|好|嗯|哦|可以|行|知道了|明白了|收到|在吗)$")) continue;
            if (PersonalAssistant.isPersonalQuestion(q)) continue;
            if (context.length() + 1 + q.length() > 900) continue;
            context.append(' ').append(q);
        }
        return context.toString();
    }

    @PostMapping
    Answer ask(HttpSession session, @RequestBody Question input) {
        Prepared prepared = prepare(session, input);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var state = new ChatResolver.AskState(prepared.context(), profiles.get(prepared.student()), prepared.memory());
        var result = resolver.resolveWithState(prepared.text(), state, now, null);
        return persist(prepared, result, now);
    }

    /**
     * 流式问答（SSE）：先逐段推送 token 事件，最后推送 done 事件（完整 Answer 并已落库）。
     * 事件格式：data: {"type":"token","text":"..."} / {"type":"done","answer":{...}} / {"type":"error","message":"..."}
     */
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    ResponseEntity<StreamingResponseBody> askStream(HttpSession session, @RequestBody Question input) {
        Prepared prepared = prepare(session, input);
        StreamingResponseBody body = output -> {
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
            try {
                Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
                var state = new ChatResolver.AskState(prepared.context(), profiles.get(prepared.student()), prepared.memory());
                var result = resolver.resolveWithState(prepared.text(), state, now,
                        token -> event(writer, Map.of("type", "token", "text", token)));
                Answer answer = persist(prepared, result, now);
                event(writer, Map.of("type", "done", "answer", answer));
            } catch (Exception failure) {
                log.warn("流式问答失败: {}", failure.getMessage());
                event(writer, Map.of("type", "error", "message", "回答生成失败，请稍后重试"));
            }
        };
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM)
                .header("Cache-Control", "no-cache").body(body);
    }

    private void event(PrintWriter writer, Object payload) {
        try {
            writer.print("data: " + json.writeValueAsString(payload) + "\n\n");
            writer.flush();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("SSE 事件序列化失败", e);
        }
    }

    private Answer persist(Prepared prepared, ChatResolver.Result result, Instant now) {
        Evidence evidence = result.evidence();
        String student = prepared.student();
        String text = prepared.text();
        String source = evidence == null ? null : evidence.title() + " · " + evidence.version();
        String choices = result.choices() == null || result.choices().isEmpty() ? null : String.join("|", result.choices());
        var values = new MapSqlParameterSource().addValue("student", student).addValue("question", text)
                .addValue("answer", result.answer()).addValue("citation", source).addValue("kind", result.kind())
                .addValue("source_title", evidence == null ? null : evidence.title())
                .addValue("source_version", evidence == null ? null : evidence.version())
                .addValue("source_scope", evidence == null ? null : evidence.scope())
                .addValue("source_id", evidence == null ? null : evidence.sourceId())
                .addValue("answered_at", Timestamp.from(now)).addValue("context_question", result.contextQuestion())
                .addValue("choices", choices).addValue("conversation_id", prepared.conversationId())
                .addValue("reply_to", prepared.replyTo());
        long id = insert.executeAndReturnKey(values).longValue();
        long conversationId;
        QuestionConversationService.Conversation conversation;
        if (prepared.conversationId() == null) {
            conversationId = id;
            db.update("UPDATE student_question SET conversation_id=? WHERE id=?", conversationId, id);
            conversation = conversations.start(conversationId, student, now);
        } else {
            conversationId = prepared.conversationId();
            conversation = conversations.touch(conversationId, student, now);
        }
        // 只记在当前这一次对话上：新对话不继承，也不改动学生个人资料
        if (!PersonalAssistant.isPersonalQuestion(text)) {
            conversations.remember(conversationId, student, text);
        }
        return new Answer(id, text, result.answer(), source, result.kind(), evidence, now, result.contextQuestion(),
                null, null, result.choices(), conversationId, prepared.replyTo(), conversation.status(),
                conversation.expiresAt(), conversation.endedAt(), conversation.endReason(), List.of());
    }

    @GetMapping
    List<Answer> history(HttpSession session) {
        String student = StudentSession.student(session);
        conversations.expireDue(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        List<Stored> rows = db.query("SELECT * FROM student_question WHERE student=? ORDER BY id DESC",
                (row, n) -> snapshot(row), student);
        Map<Long, QuestionConversationService.Conversation> active = conversations.byStudent(student);
        Map<Long, Answer> roots = new LinkedHashMap<>();
        Map<Long, List<Answer>> turns = new HashMap<>();
        for (Stored row : rows) {
            long rootId = row.conversationId() != null ? row.conversationId() : row.id();
            QuestionConversationService.Conversation conversation = active.get(rootId);
            Answer answer = toAnswer(row, row.id() == rootId ? rootId : row.conversationId(), conversation, List.of());
            if (row.id() == rootId) {
                roots.put(rootId, answer);
            } else {
                turns.computeIfAbsent(rootId, key -> new ArrayList<>()).add(answer);
            }
        }
        for (var entries : turns.entrySet()) Collections.reverse(entries.getValue());
        List<Answer> result = new ArrayList<>();
        for (var entry : roots.entrySet()) {
            List<Answer> thread = turns.getOrDefault(entry.getKey(), List.of());
            result.add(withTurns(entry.getValue(), thread));
        }
        return result;
    }

    /** 手动结束会话；幂等，已结束/已超时的会话原样返回当前状态。 */
    @PostMapping("/{id}/conversation/end")
    ConversationView endConversation(@PathVariable long id, HttpSession session) {
        String student = StudentSession.student(session);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var conversation = conversations.end(id, student, now);
        return new ConversationView(conversation.id(), conversation.status(), conversation.expiresAt(),
                conversation.endedAt(), conversation.endReason());
    }

    private record Stored(long id, String text, String answer, String source, String kind, Evidence evidence,
                          Instant answeredAt, String contextQuestion, String feedback, String feedbackDetail,
                          List<String> choices, Long conversationId, Long replyTo) {}

    private static Stored snapshot(ResultSet row) throws SQLException {
        String title = row.getString("source_title");
        String answer = row.getString("answer");
        var evidence = title == null ? null : new Evidence(title, row.getString("source_version"), row.getString("source_scope"), answer,
                row.getString("source_id"));
        String rawChoices = row.getString("choices");
        List<String> choices = rawChoices == null || rawChoices.isBlank() ? List.of() : List.of(rawChoices.split("\\|"));
        long rawConversation = row.getLong("conversation_id");
        Long conversationId = row.wasNull() ? null : rawConversation;
        long rawReplyTo = row.getLong("reply_to");
        Long replyTo = row.wasNull() ? null : rawReplyTo;
        return new Stored(row.getLong("id"), row.getString("question"), answer, row.getString("citation"), row.getString("kind"),
                evidence, row.getTimestamp("answered_at").toInstant(), row.getString("context_question"),
                row.getString("feedback"), row.getString("feedback_detail"), choices, conversationId, replyTo);
    }

    private static Answer toAnswer(Stored row, Long conversationId, QuestionConversationService.Conversation conversation, List<Answer> turns) {
        return new Answer(row.id(), row.text(), row.answer(), row.source(), row.kind(), row.evidence(), row.answeredAt(),
                row.contextQuestion(), row.feedback(), row.feedbackDetail(), row.choices(), conversationId, row.replyTo(),
                conversation == null ? QuestionConversationService.ENDED : conversation.status(),
                conversation == null ? null : conversation.expiresAt(),
                conversation == null ? null : conversation.endedAt(),
                conversation == null ? null : conversation.endReason(), turns);
    }

    private static Answer withTurns(Answer answer, List<Answer> turns) {
        return new Answer(answer.id(), answer.text(), answer.answer(), answer.source(), answer.kind(), answer.evidence(),
                answer.answeredAt(), answer.contextQuestion(), answer.feedback(), answer.feedbackDetail(), answer.choices(),
                answer.conversationId(), answer.replyTo(), answer.conversationStatus(), answer.conversationExpiresAt(),
                answer.conversationEndedAt(), answer.conversationEndReason(), turns);
    }

    @PostMapping("/{id}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void feedback(@PathVariable long id, HttpSession session, @RequestBody Feedback input) {
        String student = StudentSession.student(session);
        if (input.value() == null || !List.of("HELPFUL", "INCORRECT", "INCOMPLETE").contains(input.value())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        int updated;
        if (input.detail() == null) {
            // 只修改反馈类型时保留已经写过的补充说明
            updated = db.update("UPDATE student_question SET feedback=? WHERE id=? AND student=? AND kind='ANSWERED'",
                    input.value(), id, student);
        } else {
            String detail = input.detail().strip();
            if (detail.length() > 500) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "补充说明不能超过 500 个字符");
            }
            updated = db.update("UPDATE student_question SET feedback=?, feedback_detail=? WHERE id=? AND student=? AND kind='ANSWERED'",
                    input.value(), detail.isEmpty() ? null : detail, id, student);
        }
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
