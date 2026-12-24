-- 演示种子：4 条已发布知识（正文与教学示例指南一致）。
-- 用 MERGE 保证同一 JVM 内多个 Spring 上下文重复初始化时幂等（H2 内存库 DB_CLOSE_DELAY=-1）。
MERGE INTO knowledge_item (id, code, title, category, owner) KEY (id) VALUES
    ('k-card', 'K-01', '校园卡挂失与补卡', '校园卡', '校园卡服务中心');

MERGE INTO knowledge_item (id, code, title, category, owner) KEY (id) VALUES
    ('k-academic', 'K-02', '在读证明申请', '教务', '教务处');

MERGE INTO knowledge_item (id, code, title, category, owner) KEY (id) VALUES
    ('k-logistics', 'K-03', '宿舍设施报修', '后勤', '后勤保障处');

MERGE INTO knowledge_item (id, code, title, category, owner) KEY (id) VALUES
    ('k-student', 'K-04', '学生证补办', '学生事务', '学生事务中心');

MERGE INTO knowledge_version (id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) KEY (id) VALUES
    ('v-card-1', 'k-card', 'v1.0', '已发布',
     '先通过校园卡服务入口办理挂失，防止卡片继续使用。随后查看补卡说明，核对所需证件和领卡方式。',
     '在校学生', '教学示例指南', DATE '2025-01-01', DATE '2030-12-31');

MERGE INTO knowledge_version (id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) KEY (id) VALUES
    ('v-academic-1', 'k-academic', 'v1.0', '已发布',
     '进入教务服务入口，找到在读证明申请。核对个人信息，选择证明用途，再按页面提示提交。',
     '在校学生', '教学示例指南', DATE '2025-01-01', DATE '2030-12-31');

MERGE INTO knowledge_version (id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) KEY (id) VALUES
    ('v-logistics-1', 'k-logistics', 'v1.0', '已发布',
     '在后勤报修入口选择宿舍维修，填写楼栋、房间和故障现象。提交后保留报修编号，用于查询进度。',
     '在校学生', '教学示例指南', DATE '2025-01-01', DATE '2030-12-31');

MERGE INTO knowledge_version (id, item_id, version_no, status, body, applicability, source_title, valid_from, valid_to) KEY (id) VALUES
    ('v-student-1', 'k-student', 'v1.0', '已发布',
     '先联系所在院系的学生事务窗口登记遗失情况，再核对补办材料、照片要求和领取方式。',
     '在校学生', '教学示例指南', DATE '2025-01-01', DATE '2030-12-31');

-- 演示用工作人员测试账号：每个角色只保留一个账号，口令均为 staff123，仅用于本地演示。
-- STAFF 同时具备编写与审核权限（仍不能审核自己编写或提交的条目）；
-- AGENT 获授权全部四个部门，受理/回复仍只发生在被授权的部门范围内；
-- ADMIN 只管理平台与账号，不自动获得知识审核或工单处理权限。
-- 口令哈希为 PBKDF2（spring-security-crypto，与 StaffAuthController 的校验器一致）。
-- 旧版按“编写/审核”和部门拆分的种子可能残留在已有 H2 文件中；按固定 id 清理旧种子，
-- 不使用用户名模糊删除，以免误删管理员后来新建的账号。校验结束前不保留其他演示工作人员账号。
DELETE FROM staff_account WHERE id IN ('st-staff02', 'st-agent02', 'st-agent03', 'st-agent04');

MERGE INTO staff_account (id, username, name, password_hash, role, departments, enabled) KEY (username) VALUES
    ('st-staff01', 'staff01', '知识维护专员', '1bbc786a7b70c91676927c631d5410177c8007938fbb19182cbb4c9559ae8bff02fd3468b04f4def0443e39ba1e11508',
     'STAFF', '', TRUE);

MERGE INTO staff_account (id, username, name, password_hash, role, departments, enabled) KEY (username) VALUES
    ('st-agent01', 'agent01', '人工客服专员', '1bbc786a7b70c91676927c631d5410177c8007938fbb19182cbb4c9559ae8bff02fd3468b04f4def0443e39ba1e11508',
     'AGENT', '教务处,学生事务中心,后勤保障处,校园卡服务中心', TRUE);

MERGE INTO staff_account (id, username, name, password_hash, role, departments, enabled) KEY (username) VALUES
    ('st-admin01', 'admin01', '系统管理员', '1bbc786a7b70c91676927c631d5410177c8007938fbb19182cbb4c9559ae8bff02fd3468b04f4def0443e39ba1e11508',
     'ADMIN', '', TRUE);
