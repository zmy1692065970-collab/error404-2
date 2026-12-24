-- 不再内置教学示例知识条目：知识库条目由工作人员通过知识运营台新建（可导入 Word / Markdown），
-- 学校参考资料直接经 rag/ 的 /ingest 写入向量库（见 scripts/ingest_reference.py）。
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
