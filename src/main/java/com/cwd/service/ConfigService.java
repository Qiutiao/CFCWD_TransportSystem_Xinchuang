package com.cwd.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 系统配置（sys_config 表）：报表模板、锁定策略、归档可见开关
 */
@Service
public class ConfigService {

    public static final String KEY_TEMPLATE = "report.template";
    public static final String KEY_LOCK_AFTER_SHIFT = "report.lockAfterShift";
    public static final String KEY_LOCK_GRACE_HOURS = "report.lockGraceHours";
    public static final String KEY_ARCHIVE_VISIBLE = "archive.visibleToStation";

    private final JdbcTemplate jdbc;

    public ConfigService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String get(String key, String defaultValue) {
        try {
            String v = jdbc.queryForObject("SELECT cfg_value FROM sys_config WHERE cfg_key=?", String.class, key);
            return v == null || v.isEmpty() ? defaultValue : v;
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public void put(String key, String value, String updater) {
        int n = jdbc.update("UPDATE sys_config SET cfg_value=?, updater=?, update_time=CURRENT_TIMESTAMP WHERE cfg_key=?",
                value, updater, key);
        if (n == 0) {
            jdbc.update("INSERT INTO sys_config(cfg_key, cfg_value, updater, update_time) VALUES (?,?,?,CURRENT_TIMESTAMP)",
                    key, value, updater);
        }
    }

    public boolean getBool(String key, boolean defaultValue) {
        String v = get(key, null);
        return v == null ? defaultValue : "true".equalsIgnoreCase(v.trim());
    }

    public int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(get(key, String.valueOf(defaultValue)).trim());
        } catch (Exception e) {
            return defaultValue;
        }
    }

    public String getReportTemplateJson() {
        return get(KEY_TEMPLATE, "{}");
    }

    public boolean isArchiveVisibleToStation() {
        return getBool(KEY_ARCHIVE_VISIBLE, true);
    }

    public boolean isLockAfterShift() {
        return getBool(KEY_LOCK_AFTER_SHIFT, true);
    }

    public int getLockGraceHours() {
        return getInt(KEY_LOCK_GRACE_HOURS, 2);
    }
}
