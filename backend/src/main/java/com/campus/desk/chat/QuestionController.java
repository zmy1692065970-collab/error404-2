package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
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
                  List<String> choices) {}
    private final ChatResolver resolver;
    private final JdbcTemplate db;
    private final SimpleJdbcInsert insert;
    private final ObjectMapper json;

    QuestionController(ChatResolver resolver, JdbcTemplate db, ObjectMapper json) {
        this.resolver = resolver;
        this.db = db;
        this.json = json;
        this.insert = new SimpleJdbcInsert(db).withTableName("student_question").usingGeneratedKeyColumns("id");
    }

    private record Prepared(String student, String text, String context) {}

    /** 同步校验归属与输入：未登录 401、文本非法 400、回复对象不存在 404。 */
    private Prepared prepare(HttpSession session, Question input) {
        String student = StudentSession.student(session);
        String text = StudentSession.requiredText(input.text());
        String context = null;
        if (input.replyTo() != null) {
            var parent = db.query("SELECT context_question FROM student_question WHERE id=? AND student=?",
                    (row, n) -> row.getString(1), input.replyTo(), student);
            if (parent.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            context = parent.get(0);
        }
        return new Prepared(student, text, context);
    }

    @PostMapping
    Answer ask(HttpSession session, @RequestBody Question input) {
        Prepared prepared = prepare(session, input);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var result = resolver.resolve(prepared.text(), prepared.context(), now);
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
                var result = resolver.resolve(prepared.text(), prepared.context(), now,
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
                .addValue("answered_at", Timestamp.from(now)).addValue("context_question", result.contextQuestion())
                .addValue("choices", choices);
        long id = insert.executeAndReturnKey(values).longValue();
        return new Answer(id, text, result.answer(), source, result.kind(), evidence, now, result.contextQuestion(), null, null, result.choices());
    }

    @GetMapping
    List<Answer> history(HttpSession session) {
        return db.query("SELECT * FROM student_question WHERE student=? ORDER BY id DESC",
                (row, n) -> snapshot(row), StudentSession.student(session));
    }

    private static Answer snapshot(ResultSet row) throws SQLException {
        String title = row.getString("source_title");
        String answer = row.getString("answer");
        var evidence = title == null ? null : new Evidence(title, row.getString("source_version"), row.getString("source_scope"), answer);
        String rawChoices = row.getString("choices");
        List<String> choices = rawChoices == null || rawChoices.isBlank() ? List.of() : List.of(rawChoices.split("\\|"));
        return new Answer(row.getLong("id"), row.getString("question"), answer, row.getString("citation"), row.getString("kind"),
                evidence, row.getTimestamp("answered_at").toInstant(), row.getString("context_question"),
                row.getString("feedback"), row.getString("feedback_detail"), choices);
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
