package com.campus.desk.tickets;

import com.campus.desk.knowledge.admin.KnowledgeAdminService;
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
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/tickets")
class TicketController {
    record Submission(String text, String department, boolean consent, boolean transferAllowed, String requestId) {}
    record Reply(String body) {}

    private final TicketService service;
    private final AuditService audit;

    private final TicketAssistant assistant;
    private final TicketKnowledgeAssistant knowledgeAssistant;
    private final KnowledgeAdminService knowledgeAdmin;

    TicketController(TicketService service, AuditService audit, TicketAssistant assistant,
                     TicketKnowledgeAssistant knowledgeAssistant, KnowledgeAdminService knowledgeAdmin) {
        this.assistant = assistant;
        this.knowledgeAssistant = knowledgeAssistant;
        this.knowledgeAdmin = knowledgeAdmin;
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
        return service.create(student, text, requested.get(0), input.requestId(), input.transferAllowed());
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
        return access.agent() ? service.agentDetail(access.row()) : service.detail(access.row());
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

    record AssistInput(String draft) {}

    @PostMapping("/{id}/assist")
    TicketAssistant.Suggestion assist(HttpSession session, @PathVariable String id, @RequestBody AssistInput input) {
        Access a = agent(session, id);
        String draft = input.draft() == null ? "" : input.draft().strip();
        if (draft.length() > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "草稿过长");
        var before = service.agentDetail(a.row());
        var suggestion = assistant.suggest(before, draft);
        // 生成可能耗时较长，重新核对部门和消息，避免使用已转交或过时的对话。
        var current = service.agentDetail(a.row());
        if (!current.ticket().equals(before.ticket())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询已有更新，请刷新后重新生成");
        }
        return suggestion;
    }

    /** 客服把已回复的咨询单交给 AI 整理为知识条目初稿（仅供编辑，不落库）。 */
    @PostMapping("/{id}/knowledge-draft")
    TicketKnowledgeAssistant.Draft knowledgeDraft(HttpSession session, @PathVariable String id) {
        Access a = agent(session, id);
        var before = service.agentDetail(a.row());
        knowledgeAssistant.requireProposable(before);
        var draft = knowledgeAssistant.draft(before);
        var current = service.agentDetail(a.row());
        if (!current.ticket().equals(before.ticket())
                || current.messages().size() != before.messages().size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "咨询已有更新，请刷新后重新生成初稿");
        }
        return draft;
    }

    record KnowledgeProposal(String title, String category, String body, String applicability,
                             String sourceTitle, LocalDate validTo) {}

    /** 客服修改完初稿后申请入知识库：进入待审核，由另一位工作人员在知识运营台审核发布。 */
    @PostMapping("/{id}/knowledge-proposal")
    KnowledgeAdminService.VersionView proposeKnowledge(HttpSession session, @PathVariable String id,
                                                       @RequestBody KnowledgeProposal input) {
        Access a = agent(session, id);
        knowledgeAssistant.requireProposable(service.agentDetail(a.row()));
        if (input == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少请求内容");
        }
        var actor = new KnowledgeAdminService.Actor(a.identity().displayName(), a.identity().role());
        var form = new KnowledgeAdminService.DraftForm(input.title(), input.category(), input.body(),
            input.applicability(), input.sourceTitle(), null, input.validTo());
        return knowledgeAdmin.proposeFromTicket(actor, form, id);
    }

    record Transfer(String department, String reason) {}
    record Priority(String priority) {}
    record Rating(Integer stars) {}
    record Consent(boolean allowed) {}

    @PostMapping("/{id}/transfer-consent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void consent(HttpSession session, @PathVariable String id, @RequestBody Consent input) {
        Access a = studentOwn(session, id);
        service.consent(a.identity(), a.row(), input.allowed());
    }

    private Access agent(HttpSession session, String id) {
        PlatformSession.requireRole(session, PlatformRole.AGENT);
        return access(session, id);
    }

    @PostMapping("/{id}/notes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void note(HttpSession session, @PathVariable String id, @RequestBody Reply input) {
        Access a = agent(session, id);
        service.note(a.identity(), a.row(), input.body());
    }

    @PostMapping("/{id}/priority")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void priority(HttpSession session, @PathVariable String id, @RequestBody Priority input) {
        Access a = agent(session, id);
        service.prioritize(a.identity(), a.row(), input.priority());
    }

    @PostMapping("/{id}/transfer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void transfer(HttpSession session, @PathVariable String id, @RequestBody Transfer input) {
        Access a = agent(session, id);
        service.transfer(a.identity(), a.row(), input.department(), input.reason());
    }

    @PostMapping("/{id}/rating")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rate(HttpSession session, @PathVariable String id, @RequestBody Rating input) {
        Access a = studentOwn(session, id);
        service.rate(a.identity(), a.row(), input.stars() == null ? 0 : input.stars());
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
