package com.campus.desk.knowledge;

import com.campus.desk.platform.StudentSession;
import jakarta.servlet.http.HttpSession;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 学生点击回答下方的参考资料时，查看引用文档的全文与版本信息（只开放已发布且有效的内容）。 */
@RestController
@RequestMapping("/api/v1/knowledge/published")
class PublishedKnowledgeController {
    record Detail(String id, String itemId, String title, String category, String version, String scope,
                  String body, String sourceTitle, LocalDate validFrom, LocalDate validTo) {}

    private static final String SOURCE_PREFIX = "知识库 · ";
    private static final String NOT_AVAILABLE = "这份参考资料不存在、已下架或不在有效期内";

    private final KnowledgeVersionRepository repository;

    PublishedKnowledgeController(KnowledgeVersionRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{id}")
    Detail get(@PathVariable String id, HttpSession session) {
        StudentSession.student(session);
        return view(repository.findPublishedById(id));
    }

    /** 旧问答记录没有保存 sourceId，按来源标题与版本号查找对应资料。 */
    @GetMapping("/lookup")
    Detail lookup(@RequestParam String title, @RequestParam(required = false) String version, HttpSession session) {
        StudentSession.student(session);
        String clean = title == null ? "" : title.strip();
        if (clean.startsWith(SOURCE_PREFIX)) {
            clean = clean.substring(SOURCE_PREFIX.length());
        }
        return view(repository.findPublishedByTitle(clean, version));
    }

    private static Detail view(KnowledgeVersion version) {
        if (version == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_AVAILABLE);
        }
        return new Detail(version.id(), version.itemId(), version.title(), version.category(), version.versionNo(),
                version.applicability(), version.body(), version.sourceTitle(), version.validFrom(), version.validTo());
    }
}
