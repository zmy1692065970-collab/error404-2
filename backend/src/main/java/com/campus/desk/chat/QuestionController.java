package com.campus.desk.chat;

import com.campus.desk.knowledge.DemoGuides;
import com.campus.desk.platform.DemoSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/questions")
class QuestionController {
    record Question(String text) {}
    record Answer(String text, String answer, String source) {}
    private final DemoGuides guides;
    private final JdbcTemplate db;

    QuestionController(DemoGuides guides, JdbcTemplate db) {
        this.guides = guides;
        this.db = db;
    }

    @PostMapping
    Answer ask(HttpSession session, @RequestBody Question input) {
        String student = DemoSession.student(session);
        String text = DemoSession.requiredText(input.text());
        var guide = guides.find(text);
        var reply = guide == null
            ? new Answer(text, "现有示例资料还不能回答这个问题。你可以换个问法，或将问题提交给人工咨询。", null)
            : new Answer(text, guide.answer(), guide.citation());
        db.update("INSERT INTO student_question(student,question,answer,citation) VALUES (?,?,?,?)",
            student, text, reply.answer(), reply.source());
        return reply;
    }

    @GetMapping
    List<Answer> history(HttpSession session) {
        return db.query("SELECT question,answer,citation FROM student_question WHERE student=? ORDER BY id DESC",
            (row, n) -> new Answer(row.getString(1), row.getString(2), row.getString(3)), DemoSession.student(session));
    }
}
