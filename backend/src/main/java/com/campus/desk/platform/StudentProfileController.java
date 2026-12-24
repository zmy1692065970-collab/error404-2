package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学生本人查看与编辑自己的身份信息（姓名、学号、性别、年级、专业、学院、学历层次）。 */
@RestController
@RequestMapping("/api/v1/student/profile")
class StudentProfileController {
    record ProfileForm(String name, String studentNo, String gender, String grade, String major,
                       String college, String education) {}

    private final StudentProfileService profiles;

    StudentProfileController(StudentProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    Map<String, Object> get(HttpSession session) {
        return view(profiles.get(StudentSession.student(session)));
    }

    @PutMapping(consumes = "application/json")
    Map<String, Object> save(HttpSession session, @RequestBody ProfileForm form) {
        String student = StudentSession.student(session);
        StudentProfile saved = profiles.save(student, form.name(), form.studentNo(), form.gender(), form.grade(),
                form.major(), form.college(), form.education());
        return view(saved);
    }

    private static Map<String, Object> view(StudentProfile profile) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("name", orEmpty(profile.name()));
        view.put("studentNo", orEmpty(profile.studentNo()));
        view.put("gender", orEmpty(profile.gender()));
        view.put("grade", orEmpty(profile.grade()));
        view.put("major", orEmpty(profile.major()));
        view.put("college", orEmpty(profile.college()));
        view.put("education", orEmpty(profile.education()));
        view.put("updatedAt", profile.updatedAt());
        return view;
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
