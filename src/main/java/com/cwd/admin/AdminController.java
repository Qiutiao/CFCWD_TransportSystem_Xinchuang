package com.cwd.admin;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.report.ArchiveService;
import com.cwd.report.SummaryService;
import com.cwd.security.PasswordUtil;
import com.cwd.service.AuditService;
import com.cwd.service.ConfigService;
import com.cwd.util.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 段管理员功能：账号 / 车站 / 模板与设置 / 审计日志 / 手动归档
 * 内置 admin 账号不可停用、不可改角色（应急“后门”账号，操作全部留痕）
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final AuditService audit;
    private final ArchiveService archive;
    private final SummaryService summaryService;

    public AdminController(JdbcTemplate jdbc, ConfigService config, AuditService audit,
                           ArchiveService archive, SummaryService summaryService) {
        this.jdbc = jdbc;
        this.config = config;
        this.audit = audit;
        this.archive = archive;
        this.summaryService = summaryService;
    }

    private void assertAdmin(User user) {
        if (!user.isAdmin()) {
            throw new ApiException(403, "仅段管理员可执行该操作");
        }
    }

    // ---------------- 账号管理 ----------------

    @GetMapping("/users")
    public R users(@SessionAttribute("user") User user) {
        assertAdmin(user);
        return R.ok(jdbc.query(
                "SELECT u.id, u.username, u.real_name, u.role, u.station_id, s.name AS station_name, "
                        + "u.enabled, u.must_change, u.create_time FROM sys_user u "
                        + "LEFT JOIN sys_station s ON s.id = u.station_id ORDER BY u.id",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("username", rs.getString("username"));
                    m.put("realName", rs.getString("real_name"));
                    m.put("role", rs.getString("role"));
                    long sid = rs.getLong("station_id");
                    m.put("stationId", rs.wasNull() ? null : sid);
                    m.put("stationName", rs.getString("station_name"));
                    m.put("enabled", rs.getInt("enabled") == 1);
                    m.put("mustChange", rs.getInt("must_change") == 1);
                    Timestamp ct = rs.getTimestamp("create_time");
                    m.put("createTime", ct == null ? null : ct.toLocalDateTime().format(TS));
                    return m;
                }));
    }

    @PostMapping("/users")
    public R createUser(@RequestBody Map<String, Object> body, @SessionAttribute("user") User user) {
        assertAdmin(user);
        String username = str(body.get("username"));
        String password = str(body.get("password"));
        String realName = str(body.get("realName"));
        String role = str(body.get("role"));
        Long stationId = toLong(body.get("stationId"));
        if (!username.matches("[a-zA-Z0-9_]{3,32}")) {
            throw new ApiException("用户名须为 3~32 位字母/数字/下划线");
        }
        if (password.length() < 6) {
            throw new ApiException("初始密码长度至少 6 位");
        }
        validateRoleStation(role, stationId);
        if (User.ROLE_ADMIN.equals(role)) {
            throw new ApiException("不可新增段管理员账号（内置 admin 为唯一段管理员）");
        }
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE username=?", Integer.class, username);
        if (c != null && c > 0) {
            throw new ApiException("用户名已存在");
        }
        jdbc.update("INSERT INTO sys_user(username, password_hash, real_name, role, station_id, enabled, must_change) "
                        + "VALUES (?,?,?,?,?,1,1)",
                username, PasswordUtil.hash(password), realName, role, stationId);
        audit.log(user, "USER_ADMIN", "新增账号 " + username + "（" + roleLabel(role) + "）");
        return R.ok();
    }

    @PutMapping("/users/{id}")
    public R updateUser(@PathVariable long id, @RequestBody Map<String, Object> body,
                        @SessionAttribute("user") User user) {
        assertAdmin(user);
        Map<String, Object> exists = requireUser(id);
        String oldRole = String.valueOf(exists.get("role"));
        String role = str(body.get("role"));
        Long stationId = toLong(body.get("stationId"));
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        String realName = str(body.get("realName"));
        boolean builtin = "admin".equals(exists.get("username"));

        if (builtin && (!enabled || !User.ROLE_ADMIN.equals(role))) {
            throw new ApiException("内置段管理员账号不可停用、不可变更角色（应急账号）");
        }
        if (id == user.getId() && !enabled) {
            throw new ApiException("不能停用自己的账号");
        }
        if (User.ROLE_ADMIN.equals(role) && !User.ROLE_ADMIN.equals(oldRole)) {
            throw new ApiException("不可将其他账号提升为段管理员");
        }
        validateRoleStation(role, stationId);
        jdbc.update("UPDATE sys_user SET real_name=?, role=?, station_id=?, enabled=? WHERE id=?",
                realName, role, stationId, enabled ? 1 : 0, id);
        audit.log(user, "USER_ADMIN", "修改账号 " + exists.get("username") + "：角色 " + oldRole + "→" + role
                + "，" + (enabled ? "启用" : "停用"));
        return R.ok();
    }

    /** 删除账号：段管理员（含内置 admin）不可删除 */
    @DeleteMapping("/users/{id}")
    public R deleteUser(@PathVariable long id, @SessionAttribute("user") User user) {
        assertAdmin(user);
        Map<String, Object> exists = requireUser(id);
        String username = String.valueOf(exists.get("username"));
        String role = String.valueOf(exists.get("role"));
        if (User.ROLE_ADMIN.equals(role)) {
            throw new ApiException("段管理员账号不可删除");
        }
        jdbc.update("DELETE FROM sys_user WHERE id=?", id);
        audit.log(user, "USER_ADMIN", "删除账号 " + username + "（" + roleLabel(role) + "）");
        return R.ok();
    }

    /** 重置密码（即“后门”能力：可重置任何人） */
    @PutMapping("/users/{id}/reset-password")
    public R resetPassword(@PathVariable long id, @RequestBody Map<String, String> body,
                           @SessionAttribute("user") User user) {
        assertAdmin(user);
        Map<String, Object> exists = requireUser(id);
        String newPassword = body.get("newPassword");
        if (newPassword == null || newPassword.trim().length() < 6) {
            throw new ApiException("新密码长度至少 6 位");
        }
        boolean self = id == user.getId();
        jdbc.update("UPDATE sys_user SET password_hash=?, must_change=? WHERE id=?",
                PasswordUtil.hash(newPassword.trim()), self ? 0 : 1, id);
        if (self) {
            user.setMustChange(false);
        }
        audit.log(user, "USER_ADMIN", "重置账号 " + exists.get("username") + " 的密码");
        return R.ok();
    }

    private Map<String, Object> requireUser(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, username, role FROM sys_user WHERE id=?", id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "账号不存在");
        }
        return rows.get(0);
    }

    private void validateRoleStation(String role, Long stationId) {
        if (!User.ROLE_ADMIN.equals(role) && !User.ROLE_DISPATCH.equals(role) && !User.ROLE_STATION.equals(role)) {
            throw new ApiException("角色不合法");
        }
        if (User.ROLE_STATION.equals(role) && stationId == null) {
            throw new ApiException("车站账号必须绑定车站");
        }
    }

    private String roleLabel(String role) {
        switch (role == null ? "" : role) {
            case User.ROLE_ADMIN:
                return "段管理员";
            case User.ROLE_DISPATCH:
                return "调度";
            default:
                return "车站";
        }
    }

    // ---------------- 车站管理 ----------------

    @GetMapping("/stations")
    public R stations(@SessionAttribute("user") User user) {
        assertAdmin(user);
        return R.ok(jdbc.query(
                "SELECT s.id, s.code, s.name, s.sort_no, s.enabled, "
                        + "(SELECT COUNT(*) FROM sys_user u WHERE u.station_id = s.id) AS user_count "
                        + "FROM sys_station s ORDER BY s.sort_no",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("code", rs.getString("code"));
                    m.put("name", rs.getString("name"));
                    m.put("sortNo", rs.getInt("sort_no"));
                    m.put("enabled", rs.getInt("enabled") == 1);
                    m.put("userCount", rs.getInt("user_count"));
                    return m;
                }));
    }

    @PostMapping("/stations")
    public R createStation(@RequestBody Map<String, Object> body, @SessionAttribute("user") User user) {
        assertAdmin(user);
        String code = str(body.get("code"));
        String name = str(body.get("name"));
        int sortNo = body.get("sortNo") == null ? 999 : Integer.parseInt(str(body.get("sortNo")));
        if (!code.matches("[A-Za-z0-9]{1,16}")) {
            throw new ApiException("车站代码须为 1~16 位字母或数字");
        }
        if (name.isEmpty()) {
            throw new ApiException("请填写车站名称");
        }
        Integer c = jdbc.queryForObject("SELECT COUNT(*) FROM sys_station WHERE UPPER(code)=UPPER(?)",
                Integer.class, code);
        if (c != null && c > 0) {
            throw new ApiException("车站代码已存在");
        }
        jdbc.update("INSERT INTO sys_station(code, name, sort_no, enabled) VALUES (?,?,?,1)", code, name, sortNo);
        audit.log(user, "STATION_ADMIN", "新增车站 " + code + " " + name);
        return R.ok();
    }

    @PutMapping("/stations/{id}")
    public R updateStation(@PathVariable long id, @RequestBody Map<String, Object> body,
                           @SessionAttribute("user") User user) {
        assertAdmin(user);
        String name = str(body.get("name"));
        int sortNo = body.get("sortNo") == null ? 999 : Integer.parseInt(str(body.get("sortNo")));
        boolean enabled = Boolean.TRUE.equals(body.get("enabled"));
        if (name.isEmpty()) {
            throw new ApiException("请填写车站名称");
        }
        int n = jdbc.update("UPDATE sys_station SET name=?, sort_no=?, enabled=? WHERE id=?",
                name, sortNo, enabled ? 1 : 0, id);
        if (n == 0) {
            throw new ApiException(404, "车站不存在");
        }
        audit.log(user, "STATION_ADMIN", "修改车站 id=" + id + " " + name);
        return R.ok();
    }

    @DeleteMapping("/stations/{id}")
    public R deleteStation(@PathVariable long id, @SessionAttribute("user") User user) {
        assertAdmin(user);
        Integer reports = jdbc.queryForObject("SELECT COUNT(*) FROM report WHERE station_id=?",
                Integer.class, id);
        Integer archived = jdbc.queryForObject("SELECT COUNT(*) FROM report_archive WHERE station_id=?",
                Integer.class, id);
        Integer receipts = jdbc.queryForObject("SELECT COUNT(*) FROM command_receipt WHERE station_id=?",
                Integer.class, id);
        int biz = (reports == null ? 0 : reports) + (archived == null ? 0 : archived)
                + (receipts == null ? 0 : receipts);
        if (biz > 0) {
            throw new ApiException(String.format(
                    "该车站存在业务数据（报表 %d、归档 %d、签收 %d），为保证历史数据完整不能删除，请改为“停用”",
                    reports, archived, receipts));
        }
        // 无业务数据：连同该站账号一并删除（不可逆）
        Integer users = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user WHERE station_id=?", Integer.class, id);
        jdbc.update("DELETE FROM sys_user WHERE station_id=?", id);
        jdbc.update("DELETE FROM sys_station WHERE id=?", id);
        audit.log(user, "STATION_ADMIN", "删除车站 id=" + id + "（同时删除账号 " + users + " 个）");
        return R.ok();
    }

    // ---------------- 模板与设置 ----------------

    @GetMapping("/config")
    public R config(@SessionAttribute("user") User user) {
        assertAdmin(user);
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            data.put("template", JsonUtil.MAPPER.readTree(config.getReportTemplateJson()));
        } catch (Exception e) {
            data.put("template", null);
        }
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("archiveVisibleToStation", config.isArchiveVisibleToStation());
        settings.put("lockAfterShift", config.isLockAfterShift());
        settings.put("lockGraceHours", config.getLockGraceHours());
        data.put("settings", settings);
        return R.ok(data);
    }

    @PutMapping("/config/template")
    public R saveTemplate(@RequestBody Map<String, Object> body, @SessionAttribute("user") User user) {
        assertAdmin(user);
        Object t = body.get("template");
        if (t == null || String.valueOf(t).trim().isEmpty()) {
            throw new ApiException("模板内容不能为空");
        }
        JsonNode node;
        try {
            node = t instanceof String
                    ? JsonUtil.MAPPER.readTree((String) t)
                    : JsonUtil.MAPPER.valueToTree(t);
        } catch (Exception e) {
            throw new ApiException("模板不是合法的 JSON");
        }
        JsonNode groups = node.path("groups");
        if (!groups.isArray() || groups.size() == 0) {
            throw new ApiException("模板必须包含非空的 groups 数组");
        }
        for (JsonNode g : groups) {
            if (!g.path("fields").isArray() || g.path("fields").size() == 0) {
                throw new ApiException("分组【" + g.path("label").asText() + "】缺少字段定义");
            }
            for (JsonNode f : g.path("fields")) {
                if (f.path("key").asText("").isEmpty() || f.path("label").asText("").isEmpty()) {
                    throw new ApiException("字段必须同时包含 key 与 label");
                }
            }
        }
        config.put(ConfigService.KEY_TEMPLATE, JsonUtil.toJson(node), user.getUsername());
        audit.log(user, "CONFIG_CHANGE", "更新报表字段模板（" + groups.size() + " 个分组）");
        return R.ok();
    }

    @PutMapping("/config/settings")
    public R saveSettings(@RequestBody Map<String, Object> body, @SessionAttribute("user") User user) {
        assertAdmin(user);
        Object visible = body.get("archiveVisibleToStation");
        Object lock = body.get("lockAfterShift");
        Object grace = body.get("lockGraceHours");
        if (visible != null) {
            config.put(ConfigService.KEY_ARCHIVE_VISIBLE, String.valueOf(Boolean.TRUE.equals(visible)),
                    user.getUsername());
        }
        if (lock != null) {
            config.put(ConfigService.KEY_LOCK_AFTER_SHIFT, String.valueOf(Boolean.TRUE.equals(lock)),
                    user.getUsername());
        }
        if (grace != null) {
            int g = Integer.parseInt(str(grace));
            if (g < 0 || g > 72) {
                throw new ApiException("交班宽限小时数须在 0~72 之间");
            }
            config.put(ConfigService.KEY_LOCK_GRACE_HOURS, String.valueOf(g), user.getUsername());
        }
        audit.log(user, "CONFIG_CHANGE", "更新系统设置：" + body);
        return R.ok();
    }

    /** 手动执行归档 */
    @PostMapping("/archive-run")
    public R archiveRun(@SessionAttribute("user") User user) {
        assertAdmin(user);
        int moved = archive.runArchive();
        return R.ok(moved);
    }

    /** 手动触发一次班次汇总自动保存（定时任务在每天 06:00 / 18:00 自动执行） */
    @PostMapping("/summary-auto-save")
    public R summaryAutoSave(@RequestBody(required = false) Map<String, String> body,
                             @SessionAttribute("user") User user) {
        assertAdmin(user);
        String date = body == null ? null : body.get("date");
        String shift = body == null ? null : body.get("shift");
        if (date == null || date.isEmpty() || shift == null || shift.isEmpty()) {
            throw new ApiException("请提供 date 与 shift");
        }
        LocalDate d;
        try {
            d = LocalDate.parse(date);
        } catch (Exception e) {
            throw new ApiException("日期格式不正确");
        }
        return R.ok(summaryService.autoSave(d, shift));
    }

    // ---------------- 审计日志 ----------------

    @GetMapping("/logs")
    public R logs(@RequestParam(required = false) String username,
                  @RequestParam(required = false) String action,
                  @RequestParam(required = false) String from,
                  @RequestParam(required = false) String to,
                  @RequestParam(defaultValue = "1") int page,
                  @RequestParam(defaultValue = "20") int size,
                  @SessionAttribute("user") User user) {
        assertAdmin(user);
        if (size > 100) {
            size = 100;
        }
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (username != null && !username.trim().isEmpty()) {
            where.append(" AND username LIKE ?");
            args.add("%" + username.trim() + "%");
        }
        if (action != null && !action.trim().isEmpty()) {
            where.append(" AND action=?");
            args.add(action.trim());
        }
        if (from != null && !from.isEmpty()) {
            where.append(" AND op_time >= ?");
            args.add(from + " 00:00:00");
        }
        if (to != null && !to.isEmpty()) {
            where.append(" AND op_time <= ?");
            args.add(to + " 23:59:59");
        }
        Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM sys_log" + where, Integer.class, args.toArray());
        int offset = (page - 1) * size;
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT id, op_time, username, action, detail, ip FROM sys_log" + where
                        + " ORDER BY op_time DESC LIMIT " + size + " OFFSET " + offset,
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    Timestamp t = rs.getTimestamp("op_time");
                    m.put("opTime", t == null ? null : t.toLocalDateTime().format(TS));
                    m.put("username", rs.getString("username"));
                    m.put("action", rs.getString("action"));
                    m.put("detail", rs.getString("detail"));
                    m.put("ip", rs.getString("ip"));
                    return m;
                }, args.toArray());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total == null ? 0 : total);
        result.put("rows", rows);
        return R.ok(result);
    }

    // ---------------- 工具 ----------------

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private Long toLong(Object o) {
        if (o == null || String.valueOf(o).trim().isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            throw new ApiException("数字参数不合法：" + o);
        }
    }
}
