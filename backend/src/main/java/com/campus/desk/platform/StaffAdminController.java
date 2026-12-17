package com.campus.desk.platform;

import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 系统管理员维护工作人员账号、角色与授权部门（FR-01-05、PM-01）。
 *
 * <p>仅系统管理员可访问；角色变更与启停在下一个请求立即生效（由 {@link IdentityRefreshFilter}
 * 从数据库刷新会话身份；停用的账号下次请求即为 401）。</p>
 */
@RestController
@RequestMapping("/api/v1/platform/staff")
class StaffAdminController {

    record StaffForm(String username, String name, String role, List<String> departments,
                     String password, Boolean enabled) {}

    private final StaffAccountService service;
    private final AuditService audit;

    StaffAdminController(StaffAccountService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @GetMapping
    List<StaffAccountService.StaffView> list(HttpSession session) {
        admin(session);
        return service.list();
    }

    @GetMapping("/meta")
    Map<String, Object> meta(HttpSession session) {
        admin(session);
        return Map.of("roles", StaffAccountService.ROLES, "departments", StaffAccountService.DEPARTMENTS);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    StaffAccountService.StaffView create(@RequestBody StaffForm form, HttpSession session) {
        return service.create(admin(session), toServiceForm(form));
    }

    @PutMapping("/{id}")
    StaffAccountService.StaffView update(@PathVariable String id, @RequestBody StaffForm form, HttpSession session) {
        return service.update(admin(session), id, toServiceForm(form));
    }

    private static StaffAccountService.StaffForm toServiceForm(StaffForm form) {
        return form == null ? null : new StaffAccountService.StaffForm(form.username(), form.name(),
                form.role(), form.departments(), form.password(), form.enabled());
    }

    private PlatformIdentity admin(HttpSession session) {
        PlatformIdentity current = PlatformSession.current(session);
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录管理员账号");
        }
        if (!current.hasRole(PlatformRole.ADMIN)) {
            audit.denied(current, AuditService.ACCESS_DENIED, "STAFF_ADMIN", null,
                    "当前身份不能管理账号与角色（角色 " + current.role() + "）");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有系统管理员可以管理账号与角色");
        }
        return current;
    }
}
