package com.campus.desk.platform;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 演示学生账号（studemo1 / pass1234）。
 *
 * <p>按“不存在才创建”的方式初始化，不覆盖已有账号（避免改变既有账号 id 导致历史问答归属丢失）；
 * 账号与口令仅用于本地教学演示，真实环境请删除。工作人员演示账号由 {@code data.sql} 的种子提供。</p>
 */
@Component
class DemoStudentSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoStudentSeeder.class);

    private final JdbcTemplate db;

    DemoStudentSeeder(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    public void run(ApplicationArguments args) {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM student_account WHERE username='studemo1'",
                Integer.class);
        if (count != null && count > 0) {
            return;
        }
        Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
        db.update("INSERT INTO student_account(id, username, password_hash) VALUES (?,?,?)",
                "s-studemo1", "studemo1", passwords.encode("pass1234"));
        log.info("【教学模拟】已创建演示学生账号 studemo1 / pass1234（仅本地演示）");
    }
}
