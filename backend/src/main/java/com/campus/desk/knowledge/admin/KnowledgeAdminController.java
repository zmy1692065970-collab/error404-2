package com.campus.desk.knowledge.admin;

import com.campus.desk.knowledge.admin.KnowledgeAdminService.Actor;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.DraftForm;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.ReviewView;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.VersionView;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 知识运营接口（K01~K07）。演示阶段用请求头 X-Admin-User / X-Admin-Role 区分编辑员与审核员，
 * 等 A 的登录与角色上线后改成从会话取身份即可。
 */
@RestController
@RequestMapping("/api/v1/admin/knowledge")
class KnowledgeAdminController {

    record RejectForm(String reason) {}

    private final KnowledgeAdminService service;

    KnowledgeAdminController(KnowledgeAdminService service) {
        this.service = service;
    }

    @GetMapping
    List<VersionView> list(@RequestParam(required = false) String status, HttpServletRequest request) {
        actor(request);
        return service.list(status);
    }

    @GetMapping("/reviews")
    List<ReviewView> reviews(HttpServletRequest request) {
        actor(request);
        return service.reviews();
    }

    @GetMapping("/meta")
    Map<String, Object> meta() {
        return Map.of("categories", List.of("校园卡", "教务", "后勤", "学生事务", "其他"));
    }

    record LoginForm(String username, String password) {}

    /** ADR-07 演示账户：编辑员负责新建与提交，审核员负责审批与下架，密码只用于演示环境。 */
    private static final Map<String, String[]> ADMIN_ACCOUNTS = Map.of(
            "editor01", new String[]{"editor123", "林编辑", "EDITOR"},
            "reviewer01", new String[]{"reviewer123", "王审核", "REVIEWER"});

    @PostMapping("/login")
    Map<String, Object> login(@RequestBody LoginForm form) {
        String username = form.username() == null ? "" : form.username().trim();
        String[] account = ADMIN_ACCOUNTS.get(username);
        if (account == null || !account[0].equals(form.password())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        }
        return Map.of("username", username, "name", account[1], "role", account[2]);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    VersionView create(@RequestBody DraftForm form, HttpServletRequest request) {
        return service.create(actor(request), form);
    }

    @PutMapping("/{versionId}")
    VersionView update(@PathVariable String versionId, @RequestBody DraftForm form, HttpServletRequest request) {
        return service.update(actor(request), versionId, form);
    }

    @PostMapping("/{versionId}/submit")
    VersionView submit(@PathVariable String versionId, HttpServletRequest request) {
        return service.submit(actor(request), versionId);
    }

    @PostMapping("/{versionId}/withdraw")
    VersionView withdraw(@PathVariable String versionId, HttpServletRequest request) {
        return service.withdraw(actor(request), versionId);
    }

    @PostMapping("/{versionId}/approve")
    VersionView approve(@PathVariable String versionId, HttpServletRequest request) {
        return service.approve(actor(request), versionId);
    }

    @PostMapping("/{versionId}/reject")
    VersionView reject(@PathVariable String versionId, @RequestBody(required = false) RejectForm form,
                       HttpServletRequest request) {
        return service.reject(actor(request), versionId, form == null ? null : form.reason());
    }

    @PostMapping("/{versionId}/offline")
    VersionView offline(@PathVariable String versionId, HttpServletRequest request) {
        return service.offline(actor(request), versionId);
    }

    /** 演示用：立即执行一次到期下架（正式版由定时任务触发）。 */
    @PostMapping("/expire")
    Map<String, Object> expire() {
        return Map.of("expired", service.expireOverdue());
    }

    private static Actor actor(HttpServletRequest request) {
        String user = decode(request.getHeader("X-Admin-User"));
        String role = request.getHeader("X-Admin-Role");
        if (user == null || user.isBlank() || role == null || role.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                "演示管理端需要 X-Admin-User 与 X-Admin-Role 请求头（EDITOR / REVIEWER）");
        }
        return new Actor(user.strip(), role.strip().toUpperCase());
    }

    /** 请求头按 ASCII 传输，中文操作人由前端 URL 编码；非法编码时按原文处理。 */
    private static String decode(String value) {
        if (value == null || !value.contains("%")) {
            return value;
        }
        try {
            return java.net.URLDecoder.decode(value, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }
}
