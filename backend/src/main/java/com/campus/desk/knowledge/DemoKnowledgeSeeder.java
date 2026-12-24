package com.campus.desk.knowledge;

import com.campus.desk.platform.AuditService;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 演示/测试数据：启动时把教学示例与历史演示用知识条目（K-01~K-12）幂等写回知识库。
 *
 * <p>仅在 {@code campus.demo-data.seed-enabled=true} 时执行（本地演示默认开启，自动化测试关闭）。
 * 不覆盖已有数据：按版本 id 或条目编码判断，已存在则跳过；因此工作人员后续编辑/下架/改有效期
 * 不会被重启恢复。</p>
 *
 * <p>其中 K-01~K-04 与旧 teaching 种子一致，K-05~K-12 是早期运营台演示时创建过的条目；
 * 审核流产生的版本/审核记录不在本类伪造，条目的生命周期由真实审核接口产生。</p>
 */
@Component
class DemoKnowledgeSeeder implements ApplicationRunner, Ordered {

    private static final Logger log = LoggerFactory.getLogger(DemoKnowledgeSeeder.class);

    private record Demo(String code, String itemId, String versionId, String title, String category, String owner,
                        String body, String applicability, String sourceTitle,
                        LocalDate validFrom, LocalDate validTo, String status) {}

    private static final LocalDate DEMO_FROM = LocalDate.of(2026, 9, 1);
    private static final LocalDate DEMO_TO = LocalDate.of(2027, 8, 31);

    private static final List<Demo> DEMO = List.of(
        new Demo("K-01", "k-card", "v-card-1", "校园卡挂失与补卡", "校园卡", "校园卡服务中心",
            "先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。",
            "在校学生", "教学示例指南", LocalDate.of(2025, 1, 1), LocalDate.of(2030, 12, 31), "已发布"),
        new Demo("K-02", "k-academic", "v-academic-1", "在读证明申请", "教务", "教务处",
            "进入教务服务入口，找到在读证明申请。核对个人信息，选择证明用途，再按页面提示提交。",
            "在校学生", "教学示例指南", LocalDate.of(2025, 1, 1), LocalDate.of(2030, 12, 31), "已发布"),
        new Demo("K-03", "k-logistics", "v-logistics-1", "宿舍设施报修", "后勤", "后勤保障处",
            "在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象。提交后保留报修编号，用于查询进度。",
            "在校学生", "教学示例指南", LocalDate.of(2025, 1, 1), LocalDate.of(2030, 12, 31), "已发布"),
        new Demo("K-04", "k-student", "v-student-1", "学生证补办", "学生事务", "学生事务中心",
            "先联系所在院系的学生事务窗口登记遗失情况，再核对补办材料、照片要求和领取方式。",
            "在校学生", "教学示例指南", LocalDate.of(2025, 1, 1), LocalDate.of(2030, 12, 31), "已发布"),
        new Demo("K-05", "k-demo-05", "v-demo-05-1", "快递驿站取件指引", "后勤", "后勤保障处",
            "东区快递驿站位于学生公寓3号楼一层，每日9:00-20:00开放。取件时需出示企业微信里的取件码；"
                + "快递到站后48小时内未取会自动退回寄件方，代取需登记本人学号与手机号后四位。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-06", "k-demo-06", "v-demo-06-1", "图书馆自助打印复印", "后勤", "后勤保障处",
            "图书馆一层大厅设有自助打印复印区，与图书馆同步开放 8:00-22:00。使用校园卡或企业微信扫码即可打印，"
                + "文件可先上传图书馆云打印平台，到馆后在任一台自助机输入取件码取件。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-07", "k-demo-07", "v-demo-07-1", "校园网密码重置指引", "其他", "信息中心",
            "校园网账号忘记密码时，可在学校统一身份认证平台的「忘记密码」入口自助重置：先输入学号与姓名，"
                + "再输入发送到预留手机号或校园邮箱的 6 位验证码，验证通过后设置 8-20 位、同时包含字母和数字的"
                + "新密码，重置后 5 分钟内生效。如果预留手机号已经停用，请携带校园卡到信息中心服务台"
                + "（图书馆一层东侧）现场重置，服务时间为周一至周五 8:30-17:00。重置密码不会影响已登录的设备"
                + "和校园卡余额。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-08", "k-demo-08", "v-demo-08-1", "实验室门禁卡申请指引", "其他", "信息中心",
            "进入实验教学的实验室前，学生须先完成实验室安全准入考试。由实验室安全责任人汇总学生姓名、学号及"
                + "实验项目，经学院审核后交信息中心校园卡窗口开通门禁权限；权限有效期限与所选实验课程同步，"
                + "课程结束后自动失效。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-09", "k-demo-09", "v-demo-09-1", "自审规则验证条目", "其他", "知识维护专员",
            "这是一条用于验证自审拦截的测试条目，内容足够长以便通过校验。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已下架"),
        new Demo("K-10", "k-demo-10", "v-demo-10-1", "校园邮箱开通指引", "学生事务", "学生事务中心",
            "新生入校后，学校会为每位学生开通校园邮箱（学号@stu.edu.cn）。首次登录请访问邮件系统首页，"
                + "使用学号作为账号、初始密码为身份证后六位；登录后必须立即修改密码并绑定手机号。"
                + "校园邮箱用于接收选课通知、成绩单和各类官方邮件，请勿把邮箱密码告知他人。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-11", "k-demo-11", "v-demo-11-1", "图书馆研讨室预约指引", "学生事务", "图书馆",
            "图书馆三层设有研讨室，供 3-8 人小组学习讨论使用。可通过图书馆主页“空间预约”入口或馆内自助预约机"
                + "预约，每次最多 2 小时，每人每天可预约 2 次；使用前凭校园卡签到，逾期 15 分钟未签到将自动"
                + "释放。使用期间请保持安静，离开时带走个人物品并关闭设备电源。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "已发布"),
        new Demo("K-12", "k-demo-12", "v-demo-12-1", "图书馆研讨室预约指引", "学生事务", "图书馆",
            "图书馆研讨室预约须至少提前 1 天，可在图书馆主页“空间预约”入口提交申请，每次最多预约 2 小时，"
                + "每人每天最多 2 次。使用前凭校园卡签到，逾期 15 分钟未签到将自动释放。",
            "全体学生", "知识库", DEMO_FROM, DEMO_TO, "草稿")
    );

    private final JdbcTemplate db;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final boolean enabled;

    DemoKnowledgeSeeder(JdbcTemplate db, AuditService audit, TransactionTemplate tx,
                        @Value("${campus.demo-data.seed-enabled:false}") boolean enabled) {
        this.db = db;
        this.audit = audit;
        this.tx = tx;
        this.enabled = enabled;
    }

    @Override
    public int getOrder() {
        return -5;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        Set<String> versions = new HashSet<>(db.queryForList("SELECT id FROM knowledge_version", String.class));
        Set<String> codes = new HashSet<>(db.queryForList("SELECT code FROM knowledge_item", String.class));
        List<Demo> pending = DEMO.stream()
            .filter(demo -> !versions.contains(demo.versionId()) && !codes.contains(demo.code()))
            .toList();
        if (pending.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(status -> {
            for (Demo demo : pending) {
                String published = "已发布".equals(demo.status()) ? demo.versionId() : null;
                db.update("""
                    INSERT INTO knowledge_item(id, code, title, category, owner, published_version_id)
                    VALUES (?,?,?,?,?,?)
                    """, demo.itemId(), demo.code(), demo.title(), demo.category(), demo.owner(), published);
                db.update("""
                    INSERT INTO knowledge_version(id, item_id, version_no, status, body, applicability, source_title,
                                                  valid_from, valid_to)
                    VALUES (?,?,?,?,?,?,?,?,?)
                    """, demo.versionId(), demo.itemId(), "v1.0", demo.status(), demo.body(),
                    demo.applicability(), demo.sourceTitle(), demo.validFrom(), demo.validTo());
            }
        });
        audit.recordBy("system", "SYSTEM", "KNOWLEDGE_DEMO_IMPORTED", "KNOWLEDGE_VERSION", "demo",
            AuditService.RESULT_SUCCESS, "恢复演示知识条目 " + pending.size() + " 条");
        log.info("演示知识条目恢复完成：新增 {} 条", pending.size());
    }
}
