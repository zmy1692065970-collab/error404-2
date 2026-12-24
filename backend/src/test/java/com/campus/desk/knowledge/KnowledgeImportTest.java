package com.campus.desk.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 知识条目导入（Word / Markdown）与正文上限调整的接口行为测试。
 */
@SpringBootTest(properties = {"campus.rag.enabled=false", "campus.rag.ingest-on-startup=false"})
@AutoConfigureMockMvc
class KnowledgeImportTest {
    private static final String BASE = "/api/v1/admin/knowledge";

    @Autowired MockMvc api;
    @Autowired ObjectMapper json;

    private MockHttpSession staff() throws Exception {
        var result = api.perform(post("/api/v1/auth/staff/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("username", "staff01", "password", "staff123"))))
            .andExpect(status().isOk())
            .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    private static byte[] docx(String... paragraphs) throws Exception {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (String text : paragraphs) {
                XWPFParagraph paragraph = doc.createParagraph();
                XWPFRun run = paragraph.createRun();
                run.setText(text);
            }
            doc.write(out);
            return out.toByteArray();
        }
    }

    @Test void importsDocxAndFillsTitleAndBody() throws Exception {
        byte[] bytes = docx("校园网密码重置说明", "忘记密码后请携带校园卡到信息中心服务台办理重置，办理时间为工作日 8:30-17:00。");
        var file = new MockMultipartFile("file", "校园网密码重置指引.docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", bytes);
        api.perform(multipart(BASE + "/import").file(file).session(staff()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("校园网密码重置指引"))
            .andExpect(jsonPath("$.filename").value("校园网密码重置指引.docx"))
            .andExpect(jsonPath("$.charCount").isNumber())
            .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.containsString("信息中心服务台")));
    }

    @Test void reportsLegacyDocFailureWithActionableMessage() throws Exception {
        // 真实 .doc 为 OLE 二进制，测试里用损坏内容验证失败分支；正常 .doc 在联调时用 docs/reference 实测。
        var file = new MockMultipartFile("file", "图书馆开放时间.doc", "application/msword",
            "not a real doc".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.perform(multipart(BASE + "/import").file(file).session(staff()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("旧版 Word 文档解析失败")));
    }

    @Test void importsMarkdownAndUsesFirstHeadingAsTitle() throws Exception {
        String markdown = "# 图书馆开放时间\n\n工作日 8:00-22:00，周末 9:00-21:00。\n\n- 节假日另行通知\n";
        var file = new MockMultipartFile("file", "library.md", "text/markdown", markdown.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.perform(multipart(BASE + "/import").file(file).session(staff()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.title").value("图书馆开放时间"))
            .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.containsString("节假日另行通知")));
    }

    @Test void rejectsUnsupportedEmptyAndBrokenFiles() throws Exception {
        var session = staff();
        var txt = new MockMultipartFile("file", "notes.txt", "text/plain", "普通文本".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.perform(multipart(BASE + "/import").file(txt).session(session))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("仅支持")));

        var empty = new MockMultipartFile("file", "empty.md", "text/markdown", new byte[0]);
        api.perform(multipart(BASE + "/import").file(empty).session(session))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("请选择要导入的文件"));

        var broken = new MockMultipartFile("file", "broken.docx", "application/octet-stream", "not a real docx".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.perform(multipart(BASE + "/import").file(broken).session(session))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("解析失败")));

        var md = new MockMultipartFile("file", "a.md", "text/markdown", "# 标题\n\n正文内容足够长。".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        api.perform(multipart(BASE + "/import").file(md))
            .andExpect(status().isUnauthorized());
    }

    @Test void acceptsLongerBodyAndEnforcesNewLimit() throws Exception {
        var session = staff();
        Map<String, Object> form = new HashMap<>();
        form.put("title", "超过四千字的新条目");
        form.put("category", "其他");
        form.put("body", "一".repeat(5000));
        form.put("applicability", "各校区学生");
        form.put("sourceTitle", "校园事务服务台");
        form.put("validFrom", "2026-09-01");
        form.put("validTo", null);
        api.perform(post(BASE).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(form)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.hasLength(5000)));

        form.put("title", "超过两万字上限的条目");
        form.put("body", "二".repeat(20001));
        api.perform(post(BASE).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(form)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("正文需为 5~20000 个字符"));
    }
}
