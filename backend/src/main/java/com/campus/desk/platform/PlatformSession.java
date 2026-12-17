package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 统一会话身份（成员 A 平台与权限）。
 *
 * <p>学生与工作人员（人工客服 / 知识维护 / 系统管理员）都在同一个 HttpSession 里保存最小身份信息，
 * 具体角色与部门在每次请求时从会话读取；客户端提交的角色、部门字段一律不信任。</p>
 *
 * <p>同时兼容旧的只有 {@code student} / {@code username} 两个属性的学生会话。</p>
 */
public final class PlatformSession {

    public static final String KIND = "auth.kind";
    public static final String ID = "auth.id";
    public static final String USERNAME = "auth.username";
    public static final String NAME = "auth.name";
    public static final String ROLE = "auth.role";
    public static final String DEPARTMENTS = "auth.departments";

    /** 旧版部门简写到规范全称的映射，兼容已保存的客服账号会话。 */
    private static final Map<String, String> LEGACY_DEPARTMENTS = Map.of(
            "校园卡", "校园卡服务中心",
            "教务", "教务处",
            "后勤", "后勤保障处",
            "学生事务", "学生事务中心");

    private PlatformSession() {
    }

    /** 当前登录身份；未登录返回 null。 */
    public static PlatformIdentity current(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object kind = session.getAttribute(KIND);
        if (PlatformIdentity.KIND_STUDENT.equals(kind)) {
            return PlatformIdentity.student(text(session.getAttribute(ID)), text(session.getAttribute(USERNAME)));
        }
        if (PlatformIdentity.KIND_STAFF.equals(kind)) {
            Object role = session.getAttribute(ROLE);
            if (role == null) {
                return null;
            }
            try {
                return PlatformIdentity.staff(text(session.getAttribute(ID)), text(session.getAttribute(USERNAME)),
                        text(session.getAttribute(NAME)), PlatformRole.valueOf(role.toString()),
                        departments(text(session.getAttribute(DEPARTMENTS))));
            } catch (IllegalArgumentException unknownRole) {
                return null;
            }
        }
        // 兼容旧学生会话（只有 student / username 两个属性）
        Object legacyStudent = session.getAttribute("student");
        if (legacyStudent instanceof String id) {
            return PlatformIdentity.student(id, text(session.getAttribute("username")));
        }
        return null;
    }

    /** 必须已登录，否则 401。 */
    public static PlatformIdentity require(HttpSession session) {
        PlatformIdentity identity = current(session);
        if (identity == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return identity;
    }

    /** 必须是允许的角色之一，否则 403。 */
    public static PlatformIdentity requireRole(HttpSession session, PlatformRole... allowed) {
        PlatformIdentity identity = require(session);
        if (!identity.hasRole(allowed)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "当前身份无权执行该操作");
        }
        return identity;
    }

    /** 知识运营台：仅知识维护工作人员（STAFF）。 */
    public static PlatformIdentity requireKnowledgeStaff(HttpSession session) {
        PlatformIdentity identity = require(session);
        if (!identity.knowledgeStaff()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有知识维护工作人员可以访问知识运营台");
        }
        return identity;
    }

    /**
     * 人工客服按部门处理咨询单：仅 AGENT 且被授权该部门才放行（PM-01、BR-09）。
     * 成员 D 的受理 / 答复接口调用本方法即可。
     */
    public static PlatformIdentity requireDepartment(HttpSession session, String department) {
        PlatformIdentity identity = requireRole(session, PlatformRole.AGENT);
        if (!identity.handlesDepartment(department)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "没有该部门的处理权限");
        }
        return identity;
    }

    public static void signInStudent(HttpSession session, String id, String username) {
        clear(session);
        session.setAttribute(KIND, PlatformIdentity.KIND_STUDENT);
        session.setAttribute(ID, id);
        session.setAttribute(USERNAME, username);
        // 旧模块（chat / tickets / StudentSession）仍读取这两个属性
        session.setAttribute("student", id);
        session.setAttribute("username", username);
    }

    public static void signInStaff(HttpSession session, PlatformIdentity staff) {
        clear(session);
        session.setAttribute(KIND, PlatformIdentity.KIND_STAFF);
        session.setAttribute(ID, staff.id());
        session.setAttribute(USERNAME, staff.username());
        session.setAttribute(NAME, staff.name());
        session.setAttribute(ROLE, staff.role());
        session.setAttribute(DEPARTMENTS, String.join(",", staff.departments()));
    }

    /** 清理平台身份属性；不使会话失效（注销时由调用方 invalidate）。 */
    public static void clear(HttpSession session) {
        if (session == null) {
            return;
        }
        for (String key : List.of(KIND, ID, USERNAME, NAME, ROLE, DEPARTMENTS, "student", "username")) {
            session.removeAttribute(key);
        }
    }

    public static List<String> departments(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return list;
        }
        for (String part : raw.split("[,，、\\s]+")) {
            String value = part.strip();
            if (value.isEmpty()) {
                continue;
            }
            value = LEGACY_DEPARTMENTS.getOrDefault(value, value);
            if (!list.contains(value)) {
                list.add(value);
            }
        }
        return list;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
