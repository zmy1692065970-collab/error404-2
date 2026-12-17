package com.campus.desk.platform;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 每次请求从数据库刷新工作人员会话身份（PM-P3 逐次校验）：
 * 角色 / 部门调整在下一次请求立即生效；账号被停用或删除时立即失效（会话作废，后续接口 401）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class IdentityRefreshFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(IdentityRefreshFilter.class);

    private record Row(String username, String name, String role, String departments, boolean enabled) {}

    private final JdbcTemplate db;

    IdentityRefreshFilter(JdbcTemplate db) {
        this.db = db;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null && PlatformIdentity.KIND_STAFF.equals(session.getAttribute(PlatformSession.KIND))) {
            Object id = session.getAttribute(PlatformSession.ID);
            if (id instanceof String staffId) {
                refresh(session, staffId);
            }
        }
        chain.doFilter(request, response);
    }

    private void refresh(HttpSession session, String staffId) {
        try {
            List<Row> rows = db.query("""
                    SELECT username, name, role, departments, enabled FROM staff_account WHERE id=?
                    """, (row, n) -> new Row(row.getString("username"), row.getString("name"), row.getString("role"),
                    row.getString("departments"), row.getBoolean("enabled")), staffId);
            if (rows.isEmpty() || !rows.get(0).enabled()) {
                session.invalidate();
                return;
            }
            Row row = rows.get(0);
            PlatformIdentity refreshed;
            try {
                refreshed = PlatformIdentity.staff(staffId, row.username(), row.name(),
                        PlatformRole.valueOf(row.role()), PlatformSession.departments(row.departments()));
            } catch (IllegalArgumentException unknownRole) {
                session.invalidate();
                return;
            }
            PlatformSession.signInStaff(session, refreshed);
        } catch (RuntimeException failure) {
            // 数据库暂时不可用时不放行也不误杀：保持原会话，由具体接口的事务与错误处理兜底
            log.warn("刷新工作人员会话身份失败 id={}：{}", staffId, failure.getMessage());
        }
    }
}
