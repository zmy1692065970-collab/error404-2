package com.campus.desk.platform;

import java.time.Instant;

/** 学生本人维护的身份信息；只用于对话中的背景理解与个人问题答复，不是知识库依据。 */
public record StudentProfile(String student, String name, String studentNo, String gender, String grade,
                             String major, String college, String education, Instant updatedAt) {
    public static StudentProfile empty(String student) {
        return new StudentProfile(student, null, null, null, null, null, null, null, null);
    }

    public boolean isEmpty() {
        return blank(name) && blank(studentNo) && blank(gender) && blank(grade)
                && blank(major) && blank(college) && blank(education);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
