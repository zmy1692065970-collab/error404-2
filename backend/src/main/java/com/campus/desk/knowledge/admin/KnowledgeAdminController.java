package com.campus.desk.knowledge.admin;

import com.campus.desk.knowledge.admin.KnowledgeAdminService.Actor;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.DraftForm;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.PageView;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.ReviewView;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.ValidForm;
import com.campus.desk.knowledge.admin.KnowledgeAdminService.VersionView;
import com.campus.desk.platform.AuditService;
import com.campus.desk.platform.PlatformIdentity;
import com.campus.desk.platform.PlatformSession;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 知识运营接口（K01~K07）。
 *
 * <p>身份来自成员 A 的统一登录会话（{@code POST /api/v1/auth/staff/login}），
 * 仅知识维护工作人员（STAFF）可进入；学生、人工客服与未登录请求会被拒绝并留下拒绝审计。
 * 操作人显示名与角色写入审计事件与审核记录，用于编辑 / 审核分离判断。</p>
 */
@RestController
@RequestMapping("/api/v1/admin/knowledge")
class KnowledgeAdminController {

    record RejectForm(String reason) {}

    /** 导入文件大小上限，与前端校验和 multipart 配置保持一致。 */
    private static final long MAX_IMPORT_BYTES = 2L * 1024 * 1024;

    private final KnowledgeAdminService service;
    private final AuditService audit;

    KnowledgeAdminController(KnowledgeAdminService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @GetMapping
    List<VersionView> list(@RequestParam(required = false) String status, HttpSession session) {
        actor(session);
        return service.list(status);
    }

    /** 分页 + 关键词筛选（知识运营台显示 1213 篇参考文档）。 */
    @GetMapping("/page")
    PageView page(@RequestParam(required = false) String status,
                  @RequestParam(required = false) String q,
                  @RequestParam(defaultValue = "0") int page,
                  @RequestParam(defaultValue = "20") int size,
                  HttpSession session) {
        actor(session);
        return service.page(status, q, page, size);
    }

    @GetMapping("/reviews")
    List<ReviewView> reviews(HttpSession session) {
        actor(session);
        return service.reviews();
    }

    @GetMapping("/meta")
    Map<String, Object> meta() {
        return Map.of("categories", List.of("校园卡", "教务", "后勤", "学生事务", "学校规章", "其他"));
    }

    /** 导入 Word（.docx/.doc）或 Markdown 文件，返回可编辑的标题和正文草稿；不直接落库。 */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Map<String, Object> importDocument(@RequestParam("file") MultipartFile file, HttpSession session) {
        actor(session);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择要导入的文件");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件不能超过 2MB");
        }
        String filename = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        KnowledgeDocumentParser.ParsedDocument parsed;
        try {
            parsed = KnowledgeDocumentParser.parse(filename, file.getBytes());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "读取文件失败，请重试");
        }
        return Map.of(
            "filename", filename,
            "title", parsed.title(),
            "body", parsed.body(),
            "charCount", parsed.body().length());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    VersionView create(@RequestBody DraftForm form, HttpSession session) {
        return service.create(actor(session), form);
    }

    @PutMapping("/{versionId}")
    VersionView update(@PathVariable String versionId, @RequestBody DraftForm form, HttpSession session) {
        return service.update(actor(session), versionId, form);
    }

    /** 调整有效期：已发布条目直接生效并同步检索；失效日期填过去会立即下架。 */
    @PutMapping("/{versionId}/validity")
    VersionView validity(@PathVariable String versionId, @RequestBody ValidForm form, HttpSession session) {
        return service.updateValidity(actor(session), versionId, form);
    }

    @PostMapping("/{versionId}/submit")
    VersionView submit(@PathVariable String versionId, HttpSession session) {
        return service.submit(actor(session), versionId);
    }

    @PostMapping("/{versionId}/withdraw")
    VersionView withdraw(@PathVariable String versionId, HttpSession session) {
        return service.withdraw(actor(session), versionId);
    }

    @PostMapping("/{versionId}/approve")
    VersionView approve(@PathVariable String versionId, HttpSession session) {
        return service.approve(actor(session), versionId);
    }

    @PostMapping("/{versionId}/reject")
    VersionView reject(@PathVariable String versionId, @RequestBody(required = false) RejectForm form,
                       HttpSession session) {
        return service.reject(actor(session), versionId, form == null ? null : form.reason());
    }

    @PostMapping("/{versionId}/offline")
    VersionView offline(@PathVariable String versionId, HttpSession session) {
        return service.offline(actor(session), versionId);
    }

    /** 演示用：立即执行一次到期下架（正式版由定时任务触发）。 */
    @PostMapping("/expire")
    Map<String, Object> expire(HttpSession session) {
        actor(session);
        return Map.of("expired", service.expireOverdue());
    }

    /** 从统一会话取当前操作人；角色不符返回 403 并记录拒绝审计。 */
    private Actor actor(HttpSession session) {
        PlatformIdentity current = PlatformSession.current(session);
        if (current == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录工作人员账号");
        }
        if (!current.knowledgeStaff()) {
            audit.denied(current, AuditService.ACCESS_DENIED, "KNOWLEDGE_ADMIN", null,
                    "当前身份不能访问知识运营台（角色 " + current.role() + "）");
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有知识维护工作人员可以访问知识运营台");
        }
        return new Actor(current.displayName(), current.role());
    }
}
