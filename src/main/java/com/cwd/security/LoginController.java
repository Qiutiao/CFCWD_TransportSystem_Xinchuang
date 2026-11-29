package com.cwd.security;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.service.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import java.util.Map;

/**
 * 登录 / 登出 / 会话信息 / 修改密码
 */
@RestController
@RequestMapping("/api/auth")
public class LoginController {

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public LoginController(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @PostMapping("/login")
    public R login(@RequestBody Map<String, String> body, HttpServletRequest request) {
        String username = body.get("username") == null ? "" : body.get("username").trim();
        String password = body.get("password") == null ? "" : body.get("password");
        if (username.isEmpty() || password.isEmpty()) {
            throw new ApiException("请输入用户名和密码");
        }
        Map<String, Object> row = null;
        try {
            row = jdbc.queryForMap(
                    "SELECT u.id, u.username, u.password_hash, u.real_name, u.role, u.station_id, u.must_change, u.enabled, "
                            + "s.name AS station_name FROM sys_user u LEFT JOIN sys_station s ON s.id = u.station_id "
                            + "WHERE u.username = ?", username);
        } catch (Exception e) {
            // 未找到
        }
        if (row == null || !PasswordUtil.verify(password, String.valueOf(row.get("password_hash")))) {
            audit.log(username, "LOGIN_FAIL", "登录失败（用户名或密码错误）");
            throw new ApiException("用户名或密码错误");
        }
        if (((Number) row.get("enabled")).intValue() == 0) {
            audit.log(username, "LOGIN_FAIL", "登录失败（账号已停用）");
            throw new ApiException("该账号已停用，请联系段管理员");
        }
        User user = toUser(row);

        // 防会话固定：登录成功后重建会话
        HttpSession old = request.getSession(false);
        if (old != null) {
            old.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute("user", user);

        audit.log(user, "LOGIN", "登录成功");
        return R.ok(user);
    }

    @PostMapping("/logout")
    public R logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Object u = session == null ? null : session.getAttribute("user");
        if (u instanceof User) {
            audit.log((User) u, "LOGOUT", "退出登录");
        }
        if (session != null) {
            session.invalidate();
        }
        return R.ok();
    }

    @GetMapping("/me")
    public R me(@SessionAttribute(value = "user", required = false) User user) {
        if (user == null) {
            throw new ApiException(401, "NOT_LOGIN", "未登录");
        }
        return R.ok(user);
    }

    @PostMapping("/change-password")
    public R changePassword(@RequestBody Map<String, String> body,
                            @SessionAttribute("user") User user) {
        String oldPwd = body.get("oldPassword");
        String newPwd = body.get("newPassword");
        if (newPwd == null || newPwd.trim().length() < 6) {
            throw new ApiException("新密码长度至少 6 位");
        }
        String stored = jdbc.queryForObject("SELECT password_hash FROM sys_user WHERE id=?", String.class, user.getId());
        if (stored == null || !PasswordUtil.verify(oldPwd == null ? "" : oldPwd, stored)) {
            throw new ApiException("原密码不正确");
        }
        jdbc.update("UPDATE sys_user SET password_hash=?, must_change=0 WHERE id=?", PasswordUtil.hash(newPwd.trim()),
                user.getId());
        user.setMustChange(false);
        audit.log(user, "PWD_CHANGE", "修改密码");
        return R.ok();
    }

    private User toUser(Map<String, Object> row) {
        User u = new User();
        u.setId(((Number) row.get("id")).longValue());
        u.setUsername(String.valueOf(row.get("username")));
        u.setRealName((String) row.get("real_name"));
        u.setRole(String.valueOf(row.get("role")));
        Object sid = row.get("station_id");
        u.setStationId(sid == null ? null : ((Number) sid).longValue());
        u.setStationName((String) row.get("station_name"));
        u.setMustChange(((Number) row.get("must_change")).intValue() == 1);
        return u;
    }
}
