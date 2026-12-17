package com.campus.desk.chat;

import com.campus.desk.knowledge.PublishedGuides.Evidence;
import com.campus.desk.platform.StudentSession;
import jakarta.servlet.http.HttpSession;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/questions")
class QuestionController {
    record Question(String text, Long replyTo) {}
    /** detail 为 null 表示不修改已有补充说明；空字符串表示清空。 */
    record Feedback(String value, String detail) {}
    record Answer(long id, String text, String answer, String source, String kind, Evidence evidence,
                  Instant answeredAt, String contextQuestion, String feedback, String feedbackDetail) {}
    private final ChatResolver resolver;
    private final JdbcTemplate db;
    private final SimpleJdbcInsert insert;

    QuestionController(ChatResolver resolver, JdbcTemplate db) {
        this.resolver = resolver;
        this.db = db;
        this.insert = new SimpleJdbcInsert(db).withTableName("student_question").usingGeneratedKeyColumns("id");
    }

    @PostMapping
    Answer ask(HttpSession session, @RequestBody Question input) {
        String student = StudentSession.student(session);
        String text = StudentSession.requiredText(input.text());
        String context = null;
        if (input.replyTo() != null) {
            var parent = db.query("SELECT context_question FROM student_question WHERE id=? AND student=?",
                    (row, n) -> row.getString(1), input.replyTo(), student);
            if (parent.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            context = parent.get(0);
        }
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
        var result = resolver.resolve(text, context, now);
        Evidence evidence = result.evidence();
        String source = evidence == null ? null : evidence.title() + " · " + evidence.version();
        var values = new MapSqlParameterSource().addValue("student", student).addValue("question", text)
                .addValue("answer", result.answer()).addValue("citation", source).addValue("kind", result.kind())
                .addValue("source_title", evidence == null ? null : evidence.title())
                .addValue("source_version", evidence == null ? null : evidence.version())
                .addValue("source_scope", evidence == null ? null : evidence.scope())
                .addValue("answered_at", Timestamp.from(now)).addValue("context_question", result.contextQuestion());
        long id = insert.executeAndReturnKey(values).longValue();
        return new Answer(id, text, result.answer(), source, result.kind(), evidence, now, result.contextQuestion(), null, null);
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
        return new Answer(row.getLong("id"), row.getString("question"), answer, row.getString("citation"), row.getString("kind"),
                evidence, row.getTimestamp("answered_at").toInstant(), row.getString("context_question"),
                row.getString("feedback"), row.getString("feedback_detail"));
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
