package com.campus.desk.knowledge;

import java.time.LocalDate;

/** 知识版本快照（只读投影，供问答与入库使用）。 */
public record KnowledgeVersion(
    String id,
    String itemId,
    String title,
    String category,
    String versionNo,
    String status,
    String body,
    String applicability,
    String sourceTitle,
    LocalDate validFrom,
    LocalDate validTo) {

    /** 学生端展示的来源标签，例如“知识库 · 校园卡挂失与补卡 · v1.0”。 */
    public String citationLabel() {
        return "知识库 · " + title + " · " + versionNo;
    }
}
