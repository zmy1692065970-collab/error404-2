package com.campus.desk.knowledge;

import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 主代码中不再保留任何“教学示例”夹具。
 *
 * <p>学生端规则主题（校园卡、在读证明、报修、学生证）在知识运营台接入真实已发布资料前返回空列表，
 * {@code ChatResolver} 会据此转入 RAG 语义检索兜底；检索无依据时回答“资料不足”并引导转人工，
 * 不会出现教学示例内容。</p>
 */
@Service
public class EmptyPublishedGuides implements PublishedGuides {
    @Override
    public List<Evidence> forTopic(String topic, Instant at) {
        return List.of();
    }
}
