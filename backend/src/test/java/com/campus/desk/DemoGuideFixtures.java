package com.campus.desk;

import com.campus.desk.knowledge.PublishedGuides;
import com.campus.desk.knowledge.PublishedGuides.Evidence;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 测试专用夹具：保留旧的“教学示例”资料，使规则主题相关的既有流程测试（ChatFlowTest、
 * StudentFlowTest）不依赖真实知识库或 RAG 侧车。主代码不再包含这些示例内容。
 */
@TestConfiguration
public class DemoGuideFixtures {
    private record Entry(String topic, Evidence evidence) {}

    private static Entry example(String topic, String title, String scope, String body) {
        return new Entry(topic, new Evidence("教学示例 · " + title, "v1.0", scope, body));
    }

    private static final List<Entry> PUBLISHED = List.of(
        example("CARD_LOSS", "校园卡挂失指南", "各校区学生", "先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。"),
        example("ENROLLMENT", "在读证明申请指引", "各校区学生", "进入教务服务入口，找到在读证明申请。核对个人信息，选择证明用途，再按页面提示提交。"),
        example("REPAIR", "宿舍报修说明", "各校区学生", "在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象。提交后保留报修编号，用于查询进度。"),
        example("STUDENT_ID", "学生证补办指南", "各校区学生", "先联系所在院系的学生事务窗口登记遗失情况，再核对补办材料、照片要求和领取方式。"),
        example("CARD_DESK", "东校区补卡指引", "东校区", "教学示例中，东校区学生向东区学生服务中心的校园卡窗口咨询补办。"),
        example("CARD_DESK", "西校区补卡指引", "西校区", "教学示例中，西校区学生先在西区综合服务台登记补卡需求。")
    );

    @Bean
    @Primary
    PublishedGuides demoGuides() {
        return (topic, at) -> PUBLISHED.stream().filter(entry -> entry.topic().equals(topic))
            .map(Entry::evidence).toList();
    }
}
