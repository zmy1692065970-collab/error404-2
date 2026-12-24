package com.campus.desk.knowledge;

import java.time.Instant;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * 演示用“教学示例”问答夹具（6 条规则主题）。
 *
 * <p>仅在 {@code campus.demo-data.teaching-guides-enabled=true} 时启用（本地演示默认开启，
 * 自动化测试的 application.properties 覆盖主配置、不会启用本 Bean，测试使用 DemoGuideFixtures）。
 * 规则主题命中时直接引用教学示例；四条教学示例资料的 sourceId 指向恢复的 K-01~K-04 已发布版本，
 * 学生端点击来源可打开查看原文。</p>
 */
@Component
@Primary
@ConditionalOnProperty(name = "campus.demo-data.teaching-guides-enabled", havingValue = "true")
class DemoTeachingGuides implements PublishedGuides {

    private record Entry(String topic, Evidence evidence) {}

    private static Entry example(String topic, String title, String scope, String body, String sourceId) {
        return new Entry(topic, new Evidence("教学示例 · " + title, "v1.0", scope, body, sourceId));
    }

    private static final List<Entry> PUBLISHED = List.of(
        example("CARD_LOSS", "校园卡挂失指南", "各校区学生",
            "先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。",
            "v-card-1"),
        example("ENROLLMENT", "在读证明申请指引", "各校区学生",
            "进入教务服务入口，找到在读证明申请。核对个人信息，选择证明用途，再按页面提示提交。",
            "v-academic-1"),
        example("REPAIR", "宿舍报修说明", "各校区学生",
            "在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象。提交后保留报修编号，用于查询进度。",
            "v-logistics-1"),
        example("STUDENT_ID", "学生证补办指南", "各校区学生",
            "先联系所在院系的学生事务窗口登记遗失情况，再核对补办材料、照片要求和领取方式。",
            "v-student-1"),
        example("CARD_DESK", "东校区补卡指引", "东校区",
            "教学示例中，东校区学生向东区学生服务中心的校园卡窗口咨询补办。", null),
        example("CARD_DESK", "西校区补卡指引", "西校区",
            "教学示例中，西校区学生先在西区综合服务台登记补卡需求。", null)
    );

    @Override
    public List<Evidence> forTopic(String topic, Instant at) {
        return PUBLISHED.stream().filter(entry -> entry.topic().equals(topic))
            .map(Entry::evidence).toList();
    }
}
