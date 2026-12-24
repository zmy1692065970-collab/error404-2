package com.campus.desk.tickets;

import com.campus.desk.platform.AuditService;
import com.campus.desk.platform.PlatformIdentity;
import com.campus.desk.platform.PlatformRole;
import com.campus.desk.platform.PlatformSession;
import com.campus.desk.platform.StaffAccountService;
import com.campus.desk.platform.StudentSession;
import com.campus.desk.tickets.TicketService.Detail;
import com.campus.desk.tickets.TicketService.Message;
import com.campus.desk.tickets.TicketService.Row;
import com.campus.desk.tickets.TicketService.Ticket;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/tickets")
class TicketController {
    record Submission(String text, String department, boolean consent, String requestId) {}
    record Reply(String body) {}

    private final TicketService service;
    private final AuditService audit;

    TicketController(TicketService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Ticket submit(HttpSession session, @RequestBody Submission input) {
        String studentId = StudentSession.student(session);
        PlatformIdentity student = PlatformSession.require(session);
        if (!studentId.equals(student.id())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        String text = StudentSession.requiredText(input.text());
        // 兼容仍提交旧部门简称的页面缓存：统一转换成规范全称后再入库
        List<String> requested = PlatformSession.departments(input.department());
        if (!input.consent() || requested.size() != 1
                || !StaffAccountService.DEPARTMENTS.contains(requested.get(0))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return service.create(student, text, requested.get(0), input.requestId());
    }

    /** 学生只能看到自己提交的咨询单。 */
    @GetMapping
    List<Ticket> list(HttpSession session) {
        return service.listByStudent(StudentSession.student(session));
    }

    /**
     * 人工客服工作台：只返回当前账号被授权部门的咨询单。
     * 角色与授权部门来自服务端会话，不信任客户端传入的部门参数。
     */
    @GetMapping("/staff")
    List<Ticket> staffList(HttpSession session) {
        PlatformIdentity agent = PlatformSession.requireRole(session, PlatformRole.AGENT);
        return service.listByDepartments(agent.departments());
    }

    /** 咨询单详情（学生本人或授权部门客服可见）。 */
    @GetMapping("/{id}")
    Detail detail(HttpSession session, @PathVariable String id) {
        Access access = access(session, id);
        return service.detail(access.row());
    }

    /** 发送消息：学生追问（本人）或客服回复（授权部门 AGENT），身份来自服务端会话。 */
    @PostMapping("/{id}/messages")
    Detail reply(HttpSession session, @PathVariable String id, @RequestBody Reply input) {
        Access access = access(session, id);
        return service.addMessage(access.identity(), access.row(), access.agent(), input.body());
    }

    /** 客服受理：待受理 → 处理中。 */
    @PostMapping("/{id}/accept")
    Detail accept(HttpSession session, @PathVariable String id) {
        PlatformIdentity identity = PlatformSession.require(session);
        Row row = service.row(id);
        if (!identity.hasRole(PlatformRole.AGENT)) {
            audit.denied(identity, TicketService.ACT_ACCEPTED, TicketService.TARGET, id, "非人工客服无权受理");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有人工客服可以受理咨询单");
        }
        if (!identity.handlesDepartment(row.department())) {
            audit.denied(identity, TicketService.ACT_ACCEPTED, TicketService.TARGET, id, "未授权该部门");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "没有该部门的处理权限");
        }
        return service.accept(identity, row);
    }

    /** 学生确认已解决：关闭咨询单。 */
    @PostMapping("/{id}/close")
    Detail close(HttpSession session, @PathVariable String id) {
        Access access = studentOwn(session, id);
        return service.close(access.identity(), access.row());
    }

    /** 学生对已关闭的咨询单重新开启（待受理）。 */
    @PostMapping("/{id}/reopen")
    Detail reopen(HttpSession session, @PathVariable String id) {
        Access access = studentOwn(session, id);
        return service.reopen(access.identity(), access.row());
    }

    /** 学生撤销尚未终结的咨询单。 */
    @PostMapping("/{id}/withdraw")
    Detail withdraw(HttpSession session, @PathVariable String id) {
        Access access = studentOwn(session, id);
        return service.withdraw(access.identity(), access.row());
    }

    private record Access(PlatformIdentity identity, Row row, boolean agent) {}

    /** 学生本人或授权部门的 AGENT 可访问；学生访问他人咨询单按不存在处理。 */
    private Access access(HttpSession session, String id) {
        PlatformIdentity identity = PlatformSession.require(session);
        Row row = service.row(id);
        if (identity.isStudent()) {
            if (!identity.id().equals(row.student())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            return new Access(identity, row, false);
        }
        if (!identity.hasRole(PlatformRole.AGENT)) {
            audit.denied(identity, TicketService.ACT_REPLIED, TicketService.TARGET, id, "非人工客服无权处理咨询单");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有人工客服可以处理咨询单");
        }
        if (!identity.handlesDepartment(row.department())) {
            audit.denied(identity, TicketService.ACT_REPLIED, TicketService.TARGET, id, "未授权该部门");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "没有该部门的处理权限");
        }
        return new Access(identity, row, true);
    }

    private Access studentOwn(HttpSession session, String id) {
        PlatformIdentity identity = PlatformSession.require(session);
        if (!identity.isStudent()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有提交咨询的学生本人可以操作");
        }
        Row row = service.row(id);
        if (!identity.id().equals(row.student())) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new Access(identity, row, false);
    }
}
