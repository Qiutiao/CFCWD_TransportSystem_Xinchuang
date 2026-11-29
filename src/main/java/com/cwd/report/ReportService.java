package com.cwd.report;

import com.cwd.common.ApiException;
import com.cwd.common.User;
import com.cwd.service.AuditService;
import com.cwd.service.ConfigService;
import com.cwd.util.Dates;
import com.cwd.util.JsonUtil;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 现在车报表：在线查询（1 年）、归档查询、录入/修改（交班锁定）、上一班接班数据
 * 后端只做通用存取，字段含义由前端按模板（sys_config）解释 —— 改字段不动本类
 */
@Service
public class ReportService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_RANGE_DAYS = 400;

    private final JdbcTemplate jdbc;
    private final ConfigService config;
    private final AuditService audit;

    public ReportService(JdbcTemplate jdbc, ConfigService config, AuditService audit) {
        this.jdbc = jdbc;
        this.config = config;
        this.audit = audit;
    }

    /**
     * 查询报表（archive=false 在线表，true 归档表）
     * 车站账号强制只能查本站，且看不到“全段汇总”；归档查询受“归档本站可查”开关控制
     */
    public List<Map<String, Object>> list(String from, String to, Long stationId, String shift,
                                          boolean archive, User user) {
        if (user.isStation()) {
            stationId = user.getStationId();
            if (archive && !config.isArchiveVisibleToStation()) {
                throw new ApiException(403, "归档查询未对车站账号开放（由段管理员控制）");
            }
        }
        LocalDate[] range = normalizeRange(from, to);
        String table = archive ? "report_archive" : "report";

        StringBuilder sql = new StringBuilder(
                "SELECT r.id, r.station_id, s.name AS station_name, r.report_date, r.shift, r.report_data, "
                        + "r.changed_keys, r.update_by, r.create_time, r.update_time FROM " + table
                        + " r LEFT JOIN sys_station s ON s.id = r.station_id WHERE r.report_date BETWEEN ? AND ?");
        List<Object> args = new ArrayList<>();
        args.add(java.sql.Date.valueOf(range[0]));
        args.add(java.sql.Date.valueOf(range[1]));
        if (user.isStation()) {
            // 车站账号只能看本站（全段汇总已独立到 report_summary，不在此池）
            sql.append(" AND r.station_id=?");
            args.add(stationId);
        } else if (stationId != null) {
            if (stationId == 0L) {
                throw new ApiException("全段汇总报表已独立统计，请到「汇总填报」页面查看");
            }
            sql.append(" AND r.station_id=?");
            args.add(stationId);
        }
        if (shift != null && !shift.isEmpty()) {
            if (!Dates.SHIFT_DAY.equals(shift) && !Dates.SHIFT_NIGHT.equals(shift)) {
                throw new ApiException("班次参数不合法");
            }
            sql.append(" AND r.shift=?");
            args.add(shift);
        }
        sql.append(" ORDER BY r.report_date DESC, r.station_id, r.shift");
        return jdbc.query(sql.toString(), this::mapRow, args.toArray());
    }

    private Map<String, Object> mapRow(ResultSet rs, int i) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        long sid = rs.getLong("station_id");
        m.put("id", rs.getLong("id"));
        m.put("stationId", sid);
        String name = rs.getString("station_name");
        m.put("stationName", name != null ? name : (sid == 0 ? "全段汇总" : String.valueOf(sid)));
        m.put("summary", sid == 0);
        java.sql.Date d = rs.getDate("report_date");
        m.put("reportDate", d == null ? null : d.toString());
        m.put("shift", rs.getString("shift"));
        m.put("data", parseData(rs.getString("report_data")));
        m.put("changedKeys", parseChangedKeys(rs.getString("changed_keys")));
        m.put("updateBy", rs.getString("update_by"));
        m.put("createTime", fmt(rs.getTimestamp("create_time")));
        m.put("updateTime", fmt(rs.getTimestamp("update_time")));
        return m;
    }

    /**
     * 录入/修改（存在即覆盖）
     * - 车站账号：只能本站、只能 T-1 ~ T+1
     * - 调度/管理员：可选任意车站（stationId=0 表示“全段汇总”），同样只能 T-1 ~ T+1
     */
    @Transactional
    public Map<String, Object> save(Map<String, Object> body, User user) {
        Long stationId;
        if (user.isStation()) {
            stationId = user.getStationId();
        } else {
            Object sid = body.get("stationId");
            if (sid == null || String.valueOf(sid).isEmpty()) {
                throw new ApiException("请选择车站");
            }
            stationId = Long.parseLong(String.valueOf(sid));
            if (stationId == 0L) {
                // 0 = 全段汇总，仅调度/管理员可填
                if (!user.isAdmin() && !user.isDispatch()) {
                    throw new ApiException(403, "无权填报全段汇总报表");
                }
            } else {
                Integer cnt = jdbc.queryForObject("SELECT COUNT(*) FROM sys_station WHERE id=?", Integer.class, stationId);
                if (cnt == null || cnt == 0) {
                    throw new ApiException("车站不存在");
                }
            }
        }
        String reportDate = String.valueOf(body.get("reportDate"));
        String shift = String.valueOf(body.get("shift"));
        if (reportDate.isEmpty() || shift.isEmpty()) {
            throw new ApiException("请选择日期和班次");
        }
        LocalDate date;
        try {
            date = LocalDate.parse(reportDate);
        } catch (Exception e) {
            throw new ApiException("日期格式不正确");
        }
        if (!Dates.SHIFT_DAY.equals(shift) && !Dates.SHIFT_NIGHT.equals(shift)) {
            throw new ApiException("班次不合法");
        }
        if (stationId != 0L) {
            Integer cnt = jdbc.queryForObject("SELECT COUNT(*) FROM sys_station WHERE id=?", Integer.class, stationId);
            if (cnt == null || cnt == 0) {
                throw new ApiException("车站不存在");
            }
        }
        // 可编辑日期窗口：今天及前后各 1 天（所有角色统一）
        LocalDate today = LocalDate.now();
        if (date.isBefore(today.minusDays(1)) || date.isAfter(today.plusDays(1))) {
            throw new ApiException("只能填报/修改 " + today.minusDays(1) + " 至 " + today.plusDays(1)
                    + " 的报表（今天及前后各 1 天）");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) body.get("data");
        if (data == null) {
            data = new LinkedHashMap<>();
        }

        String json = JsonUtil.toJson(data);
        List<Map<String, Object>> oldRows = jdbc.query(
                "SELECT report_data FROM report WHERE station_id=? AND report_date=? AND shift=?",
                (rs, i) -> parseData(rs.getString("report_data")),
                stationId, java.sql.Date.valueOf(date), shift);
        List<String> changed = diffKeys(oldRows.isEmpty() ? null : oldRows.get(0), data);
        String changedJson = JsonUtil.toJson(changed);
        List<Long> existing = jdbc.queryForList(
                "SELECT id FROM report WHERE station_id=? AND report_date=? AND shift=?", Long.class,
                stationId, java.sql.Date.valueOf(date), shift);
        if (existing.isEmpty()) {
            jdbc.update("INSERT INTO report(station_id, report_date, shift, report_data, changed_keys, update_by, update_time) "
                            + "VALUES (?,?,?,?,?,?,CURRENT_TIMESTAMP)",
                    stationId, java.sql.Date.valueOf(date), shift, json, changedJson, user.getUsername());
        } else {
            jdbc.update("UPDATE report SET report_data=?, changed_keys=?, update_by=?, update_time=CURRENT_TIMESTAMP "
                            + "WHERE id=?",
                    json, changedJson, user.getUsername(), existing.get(0));
        }
        audit.log(user, "REPORT_SAVE", stationName(stationId) + " " + reportDate + " " + Dates.shiftLabel(shift)
                + " " + (existing.isEmpty() ? "新增" : "修改") + "车站运输数据日报表");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("saved", true);
        return r;
    }

    /**
     * 删除报表
     * - 段管理员：任意
     * - 车站账号：仅本站，且仅“当班”与“下一日”的报表（0–6 点夜班仍归前一日，故含前一日）
     * - 调度账号：不可删除
     */
    @Transactional
    public void delete(long id, boolean archive, User user) {
        String table = archive ? "report_archive" : "report";
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT station_id, report_date, shift FROM " + table + " WHERE id=?", id);
        if (rows.isEmpty()) {
            throw new ApiException("记录不存在或已删除");
        }
        Map<String, Object> row = rows.get(0);
        long stationId = ((Number) row.get("station_id")).longValue();
        java.sql.Date d = (java.sql.Date) row.get("report_date");
        LocalDate date = d.toLocalDate();

        if (!user.isAdmin()) {
            if (!user.isStation()) {
                throw new ApiException(403, "仅段管理员或车站账号可删除报表");
            }
            if (user.getStationId() == null || user.getStationId() != stationId) {
                throw new ApiException(403, "只能删除本站的报表");
            }
            if (archive) {
                throw new ApiException(403, "归档数据不可删除");
            }
            LocalDate today = LocalDate.now();
            boolean allowed = date.equals(today) || date.equals(today.plusDays(1));
            // 凌晨 0–6 点：前一日夜班仍在“当班”范围
            if (!allowed && LocalDateTime.now().getHour() < 6 && date.equals(today.minusDays(1))) {
                allowed = true;
            }
            if (!allowed) {
                throw new ApiException("车站账号只能删除“当班”与“下一日”的报表（当前允许 "
                        + today + " 至 " + today.plusDays(1) + "）");
            }
        }
        jdbc.update("DELETE FROM " + table + " WHERE id=?", id);
        audit.log(user, "REPORT_DELETE", (archive ? "归档" : "") + "报表记录 id=" + id
                + "（" + stationName(stationId) + " " + date + " " + Dates.shiftLabel(String.valueOf(row.get("shift"))) + "）已删除");
    }

    /** 取单条报表（用于逐条导出） */
    public Map<String, Object> one(long id, boolean archive) {
        String table = archive ? "report_archive" : "report";
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT r.id, r.station_id, s.name AS station_name, r.report_date, r.shift, r.report_data, "
                        + "r.changed_keys, r.update_by, r.create_time, r.update_time FROM " + table
                        + " r LEFT JOIN sys_station s ON s.id = r.station_id WHERE r.id=?",
                this::mapRow, id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "报表记录不存在");
        }
        return rows.get(0);
    }

    /** 上一班交班结存数据（供“带入上班结存”按钮） */
    public Map<String, Object> prev(String reportDate, String shift, Long stationId, User user) {
        if (user.isStation()) {
            stationId = user.getStationId();
        }
        if (stationId == null || reportDate == null || shift == null) {
            throw new ApiException("参数不完整");
        }
        String[] prev = Dates.prevShift(LocalDate.parse(reportDate), shift);
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT report_data FROM report WHERE station_id=? AND report_date=? AND shift=?",
                (rs, i) -> parseData(rs.getString("report_data")),
                stationId, java.sql.Date.valueOf(LocalDate.parse(prev[0])), prev[1]);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("reportDate", prev[0]);
        r.put("shift", prev[1]);
        r.put("data", rows.isEmpty() ? null : rows.get(0));
        return r;
    }

    private Map<String, Object> parseData(String json) {
        if (json == null || json.isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            return JsonUtil.MAPPER.readValue(json, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private List<String> parseChangedKeys(String json) {
        List<String> out = new ArrayList<>();
        if (json == null || json.isEmpty()) {
            return out;
        }
        try {
            JsonNode node = JsonUtil.MAPPER.readTree(json);
            if (node.isArray()) {
                for (JsonNode n : node) {
                    out.add(n.asText());
                }
            }
        } catch (Exception ignored) {
            // 旧数据没有变更记录
        }
        return out;
    }

    /** 与上次上报对比，记录本次变更的字段（首报没有旧版本，不标记“变更”） */
    private List<String> diffKeys(Map<String, Object> old, Map<String, Object> now) {
        List<String> keys = new ArrayList<>();
        if (old == null) {
            return keys;
        }
        for (Map.Entry<String, Object> e : now.entrySet()) {
            String k = e.getKey();
            if (k.startsWith("_rows")) {
                continue;
            }
            String nv = norm(e.getValue());
            String ov = norm(old.get(k));
            if (!nv.equals(ov)) {
                keys.add(k);
            }
        }
        for (String k : old.keySet()) {
            if (k.startsWith("_rows") || now.containsKey(k)) {
                continue;
            }
            if (!norm(old.get(k)).isEmpty()) {
                keys.add(k);
            }
        }
        return keys;
    }

    private String norm(Object v) {
        if (v == null) {
            return "";
        }
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
        }
        return String.valueOf(v).trim();
    }

    private String stationName(Long stationId) {
        if (stationId == null) {
            return "-";
        }
        if (stationId == 0L) {
            return "全段汇总";
        }
        try {
            return jdbc.queryForObject("SELECT name FROM sys_station WHERE id=?", String.class, stationId);
        } catch (Exception e) {
            return String.valueOf(stationId);
        }
    }

    private LocalDate[] normalizeRange(String from, String to) {
        LocalDate f;
        LocalDate t;
        try {
            t = to == null || to.isEmpty() ? LocalDate.now() : LocalDate.parse(to);
            f = from == null || from.isEmpty() ? t.minusDays(30) : LocalDate.parse(from);
        } catch (Exception e) {
            throw new ApiException("日期格式不正确（应为 yyyy-MM-dd）");
        }
        if (f.isAfter(t)) {
            LocalDate tmp = f;
            f = t;
            t = tmp;
        }
        if (t.toEpochDay() - f.toEpochDay() > MAX_RANGE_DAYS) {
            throw new ApiException("查询范围最长 " + MAX_RANGE_DAYS + " 天");
        }
        return new LocalDate[]{f, t};
    }

    private String fmt(java.sql.Timestamp ts) {
        if (ts == null) {
            return null;
        }
        return ts.toLocalDateTime().format(TS);
    }
}
