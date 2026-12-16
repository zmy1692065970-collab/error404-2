package com.campus.desk.platform;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 当前登录身份（会话中保存的最小信息）。
 *
 * <p>{@code kind} 只有两种：{@code STUDENT}（学生）与 {@code STAFF}（工作人员端账号，
 * 含人工客服、知识维护、系统管理员，具体职责看 {@code role}）。</p>
 */
public record PlatformIdentity(String kind, String id, String username, String name, String role,
                               List<String> departments) {

    public static final String KIND_STUDENT = "STUDENT";
    public static final String KIND_STAFF = "STAFF";

    public PlatformIdentity {
        departments = departments == null ? List.of() : List.copyOf(departments);
    }

    public static PlatformIdentity student(String id, String username) {
        return new PlatformIdentity(KIND_STUDENT, id, username, username, PlatformRole.STUDENT.name(), List.of());
    }

    public static PlatformIdentity staff(String id, String username, String name, PlatformRole role,
                                         List<String> departments) {
        return new PlatformIdentity(KIND_STAFF, id, username, name, role.name(), departments);
    }

    public boolean isStudent() {
        return KIND_STUDENT.equals(kind);
    }

    public PlatformRole roleValue() {
        return PlatformRole.valueOf(role);
    }

    public boolean hasRole(PlatformRole... allowed) {
        if (allowed == null) {
            return false;
        }
        for (PlatformRole candidate : allowed) {
            if (candidate.name().equals(role)) {
                return true;
            }
        }
        return false;
    }

    public boolean knowledgeStaff() {
        return KIND_STAFF.equals(kind) && roleValue().knowledgeStaff();
    }

    /** 是否被授权处理该部门的咨询单（人工客服按部门范围）。 */
    public boolean handlesDepartment(String department) {
        return department != null && departments.contains(department);
    }

    public String displayName() {
        return name == null || name.isBlank() ? username : name;
    }

    public Map<String, Object> toView() {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("kind", kind);
        view.put("id", id);
        view.put("username", username);
        view.put("name", displayName());
        view.put("role", role);
        view.put("departments", departments);
        return view;
    }
}
