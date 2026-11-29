package com.cwd.meta;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.service.ConfigService;
import com.cwd.util.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 前端启动引导与公共元数据
 */
@RestController
@RequestMapping("/api/meta")
public class MetaController {

    private final JdbcTemplate jdbc;
    private final ConfigService config;

    public MetaController(JdbcTemplate jdbc, ConfigService config) {
        this.jdbc = jdbc;
        this.config = config;
    }

    /** 登录后一次性拉取：用户、报表模板、车站、系统设置、待签收数 */
    @GetMapping("/app")
    public R app(@SessionAttribute("user") User user) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("user", user);
        data.put("template", parseTemplate());
        data.put("stations", stations().getData());
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("archiveVisibleToStation", config.isArchiveVisibleToStation());
        settings.put("lockAfterShift", config.isLockAfterShift());
        settings.put("lockGraceHours", config.getLockGraceHours());
        data.put("settings", settings);
        data.put("pending", pendingCount(user));
        return R.ok(data);
    }

    @GetMapping("/stations")
    public R stations() {
        return R.ok(jdbc.query(
                "SELECT id, code, name, sort_no, enabled FROM sys_station ORDER BY sort_no",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("code", rs.getString("code"));
                    m.put("name", rs.getString("name"));
                    m.put("sortNo", rs.getInt("sort_no"));
                    m.put("enabled", rs.getInt("enabled"));
                    return m;
                }));
    }

    @GetMapping("/report-template")
    public R reportTemplate() {
        return R.ok(parseTemplate());
    }

    /** 当前账号待签收命令数（用于红点与弹窗） */
    @GetMapping("/pending")
    public R pending(@SessionAttribute("user") User user) {
        return R.ok(pendingCount(user));
    }

    private int pendingCount(User user) {
        if (!user.isStation() || user.getStationId() == null) {
            return 0;
        }
        Integer c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM command_receipt r WHERE r.station_id=? AND r.sign_time IS NULL",
                Integer.class, user.getStationId());
        return c == null ? 0 : c;
    }

    private JsonNode parseTemplate() {
        try {
            return JsonUtil.MAPPER.readTree(config.getReportTemplateJson());
        } catch (Exception e) {
            throw new ApiException(500, "报表模板配置损坏，请管理员在“模板配置”中修复");
        }
    }
}
