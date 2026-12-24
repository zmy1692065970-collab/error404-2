package com.campus.desk;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试专用的临时工作人员账号。
 *
 * <p>演示种子每个角色只保留一个账号。需要验证跨人审核或限定部门的客服时，
 * 在测试内临时创建另一个账号、用完即删，避免把额外的演示账号写进种子。</p>
 */
public final class TempStaff {
    public static final String PASSWORD = "staff123";
    private static final String PASSWORD_HASH =
            "1bbc786a7b70c91676927c631d5410177c8007938fbb19182cbb4c9559ae8bff02fd3468b04f4def0443e39ba1e11508";

    private TempStaff() {
    }

    public static String create(JdbcTemplate db, String username, String name, String role, String departments) {
        delete(db, username);
        db.update("INSERT INTO staff_account(id, username, name, password_hash, role, departments, enabled) "
                        + "VALUES (?,?,?,?,?,?,TRUE)",
                "tmp-" + username, username, name, PASSWORD_HASH, role, departments);
        return username;
    }

    public static void delete(JdbcTemplate db, String username) {
        db.update("DELETE FROM staff_account WHERE id=? AND username=?", "tmp-" + username, username);
    }
}
