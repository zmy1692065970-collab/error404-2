package com.campus.desk.knowledge.admin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.extractor.WordExtractor;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;

/**
 * 把上传的 Word / Markdown 文档解析成知识条目的草稿内容（标题 + 正文）。
 *
 * <p>支持 .docx（POI XWPF）、.doc（POI HWPF）与 .md/.markdown（UTF-8 纯文本）。
 * 标题优先取 Markdown 的首个一级标题，否则取文件名；正文统一换行、去掉控制字符并压缩多余空行。
 * 解析失败抛出 {@link IllegalArgumentException}，消息可直接展示给工作人员。</p>
 */
final class KnowledgeDocumentParser {

    /** 返回给前端的解析结果；正文长度即 charCount，保存时仍会按条目正文上限校验。 */
    record ParsedDocument(String title, String body) {}

    private static final int MAX_TITLE_CHARS = 120;

    private KnowledgeDocumentParser() {}

    static ParsedDocument parse(String filename, byte[] content) {
        String name = filename == null ? "" : filename.strip();
        String lower = name.toLowerCase(Locale.ROOT);
        String title = stripExtension(name);
        String text;

        if (lower.endsWith(".docx")) {
            try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(content))) {
                text = new XWPFWordExtractor(doc).getText();
            } catch (Exception e) {
                throw new IllegalArgumentException("Word 文档解析失败，请确认文件可以正常打开，或另存为 .docx 后重试");
            }
        } else if (lower.endsWith(".doc")) {
            try (HWPFDocument doc = new HWPFDocument(new ByteArrayInputStream(content))) {
                text = new WordExtractor(doc).getText();
            } catch (Exception e) {
                throw new IllegalArgumentException("旧版 Word 文档解析失败，请用 Word 打开后另存为 .docx 再导入");
            }
        } else if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
            try {
                text = new String(content, StandardCharsets.UTF_8);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Markdown 文件读取失败，请确认文件为 UTF-8 编码");
            }
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            String heading = firstHeading(text);
            if (heading != null) {
                title = heading;
            }
        } else {
            throw new IllegalArgumentException("仅支持 Word（.docx / .doc）或 Markdown（.md）文件");
        }

        text = normalize(text);
        title = normalizeTitle(title);
        if (title == null) {
            title = "未命名文档";
        }
        if (title.length() > MAX_TITLE_CHARS) {
            title = title.substring(0, MAX_TITLE_CHARS);
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("文档内容为空或无法提取文本");
        }
        return new ParsedDocument(title, text);
    }

    private static String firstHeading(String markdown) {
        for (String line : markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String candidate = line.strip();
            if (candidate.isEmpty()) {
                continue;
            }
            if (candidate.startsWith("#")) {
                String heading = normalizeTitle(candidate.replaceFirst("^#+\\s*", "").replaceFirst("\\s*#+$", ""));
                if (heading != null && heading.length() >= 2) {
                    return heading;
                }
            }
            return null;
        }
        return null;
    }

    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace("\r\n", "\n").replace('\r', '\n')
            .replace('\u0007', '\t').replace('\u000B', '\n').replace('\u000C', '\n')
            .replaceAll("[\\x00-\\x08\\x0E-\\x1F]", "");
        StringBuilder out = new StringBuilder(text.length());
        for (String line : text.split("\n", -1)) {
            out.append(line.strip()).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    private static String normalizeTitle(String raw) {
        if (raw == null) {
            return null;
        }
        String title = raw.replaceAll("\\s+", " ").strip();
        return title.isEmpty() ? null : title;
    }

    private static String stripExtension(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int dot = base.lastIndexOf('.');
        return dot > 0 ? base.substring(0, dot) : base;
    }
}
