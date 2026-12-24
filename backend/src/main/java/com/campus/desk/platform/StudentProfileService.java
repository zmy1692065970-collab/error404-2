package com.campus.desk.platform;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** 学生个人资料的读取、校验与保存。 */
@Service
public class StudentProfileService {
    private static final List<String> GENDERS = List.of("", "男", "女", "其他", "保密");
    private static final List<String> EDUCATIONS = List.of("", "本科生", "研究生", "留学生", "其他");

    private final JdbcTemplate db;

    public StudentProfileService(JdbcTemplate db) {
        this.db = db;
    }

    public StudentProfile get(String student) {
        var rows = db.query("SELECT * FROM student_profile WHERE student=?",
                (row, n) -> new StudentProfile(student, row.getString("name"), row.getString("student_no"),
                        row.getString("gender"), row.getString("grade"), row.getString("major"),
                        row.getString("college"), row.getString("education"),
                        row.getTimestamp("updated_at").toInstant()), student);
        return rows.isEmpty() ? StudentProfile.empty(student) : rows.get(0);
    }

    public StudentProfile save(String student, String name, String studentNo, String gender, String grade,
                               String major, String college, String education) {
        name = text(name, 32, "姓名");
        studentNo = text(studentNo, 24, "学号");
        gender = text(gender, 8, "性别");
        grade = text(grade, 16, "年级");
        major = text(major, 40, "专业");
        college = text(college, 40, "学院");
        education = text(education, 16, "学历层次");
        if (!studentNo.isEmpty() && !studentNo.matches("[A-Za-z0-9-]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "学号只能包含字母、数字和短横线");
        }
        if (!GENDERS.contains(gender)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择正确的性别");
        }
        if (!EDUCATIONS.contains(education)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "学历层次只能选择本科生、研究生、留学生或其他");
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        int updated = db.update("UPDATE student_profile SET name=?, student_no=?, gender=?, grade=?, major=?, college=?, education=?, updated_at=? WHERE student=?",
                nullIfEmpty(name), nullIfEmpty(studentNo), nullIfEmpty(gender), nullIfEmpty(grade), nullIfEmpty(major),
                nullIfEmpty(college), nullIfEmpty(education), Timestamp.from(now), student);
        if (updated == 0) {
            db.update("INSERT INTO student_profile(student, name, student_no, gender, grade, major, college, education, updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                    student, nullIfEmpty(name), nullIfEmpty(studentNo), nullIfEmpty(gender), nullIfEmpty(grade),
                    nullIfEmpty(major), nullIfEmpty(college), nullIfEmpty(education), Timestamp.from(now));
        }
        return get(student);
    }

    private static String text(String value, int max, String label) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "不能超过 " + max + " 个字符");
        }
        return trimmed;
    }

    private static String nullIfEmpty(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
