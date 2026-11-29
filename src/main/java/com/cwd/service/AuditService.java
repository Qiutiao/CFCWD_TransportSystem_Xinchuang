package com.cwd.service;

import com.cwd.common.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.servlet.http.HttpServletRequest;

/**
 * 操作审计日志（失败不影响主流程）
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final JdbcTemplate jdbc;

    public AuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(String username, String action, String detail) {
        try {
            jdbc.update("INSERT INTO sys_log(username, action, detail, ip) VALUES (?,?,?,?)",
                    username, action, cut(detail, 1000), currentIp());
        } catch (Exception e) {
            log.warn("审计日志写入失败：{}", e.getMessage());
        }
    }

    public void log(User user, String action, String detail) {
        log(user == null ? null : user.getUsername(), action, detail);
    }

    public void log(String action, String detail) {
        User u = null;
        try {
            HttpServletRequest req = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
            if (req.getSession(false) != null) {
                Object o = req.getSession(false).getAttribute("user");
                if (o instanceof User) {
                    u = (User) o;
                }
            }
        } catch (Exception ignore) {
            // 无请求上下文（定时任务等）
        }
        log(u == null ? "system" : u.getUsername(), action, detail);
    }

    private String currentIp() {
        try {
            HttpServletRequest req = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
            return cut(req.getRemoteAddr(), 64);
        } catch (Exception e) {
            return null;
        }
    }

    private String cut(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
