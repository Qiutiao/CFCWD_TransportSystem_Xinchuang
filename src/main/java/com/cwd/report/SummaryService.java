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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 全段汇总报表：与各站报表完全分离（独立表 report_summary、独立接口、独立查询池）
 *
 * 汇总口径（按模板识别字段类型）：
 * - 运输表（matrix）：各站各条数据**合并为一行**——车数求和，车次/时刻/品类按车站分行列出
 * - 结存/普通数值字段：逐字段求和
 * - 文本字段：按车站分行（"站名：内容"，多个值以「、」分隔），不再用「；」串成一行
 */
@Service
public class SummaryService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ConfigService config;

    public SummaryService(JdbcTemplate jdbc, AuditService audit, ConfigService config) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.config = config;
    }

    // ==================== 模板结构解析 ====================

    /** 某班次的运输表字段结构：字段前缀 → 折叠到第 1 行 */
    private static class TplInfo {
        final List<String> bases = new ArrayList<>();       // 例如 sdc / sdk / sds / sdp / jsdc ...
        final Set<String> numericBases = new HashSet<>();
        final List<String> tableKeys = new ArrayList<>();

        /** 把 sds2 这类行号字段折叠到 sds1 */
        String mapKey(String k) {
            for (String b : bases) {
                if (k.length() > b.length() && k.startsWith(b)) {
                    String rest = k.substring(b.length());
                    boolean digits = !rest.isEmpty();
                    for (int i = 0; i < rest.length(); i++) {
                        if (!Character.isDigit(rest.charAt(i))) {
                            digits = false;
                            break;
                        }
                    }
                    if (digits) {
                        return b + "1";
                    }
                }
            }
            return k;
        }
    }

    private TplInfo tplFor(String shift) {
        TplInfo t = new TplInfo();
        try {
            JsonNode root = JsonUtil.MAPPER.readTree(config.getReportTemplateJson());
            JsonNode sh = root.path("shifts").path(shift);
            for (JsonNode sec : sh.path("sections")) {
                if (!"matrix".equals(sec.path("type").asText())) {
                    continue;
                }
                for (JsonNode tb : sec.path("tables")) {
                    t.tableKeys.add(tb.path("key").asText(""));
                    for (JsonNode col : tb.path("columns")) {
                        for (JsonNode f : col.path("fields")) {
                            String base = f.path("key").asText("").replace("{n}", "");
                            if (base.isEmpty()) {
                                continue;
                            }
                            t.bases.add(base);
                            if ("number".equals(f.path("type").asText("number"))) {
                                t.numericBases.add(base);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignore) {
            // 模板异常时退化为原样聚合
        }
        return t;
    }

    // ==================== 聚合器 ====================

    /** 逐字段聚合：数值求和；文本按车站收集（保持顺序、去重同一站重复值） */
    private static class Agg {
        private final TplInfo tpl;
        private final Map<String, Double> nums = new LinkedHashMap<>();
        private final Map<String, LinkedHashMap<String, LinkedHashSet<String>>> texts = new LinkedHashMap<>();

        Agg(TplInfo tpl) {
            this.tpl = tpl;
        }

        void add(String stationName, Map<String, Object> data) {
            if (data == null) {
                return;
            }
            for (Map.Entry<String, Object> e : data.entrySet()) {
                String k = e.getKey();
                if (k.startsWith("_")) {
                    continue;   // 行数等元数据由调用方统一处理
                }
                String target = tpl.mapKey(k);
                Object v = e.getValue();
                if (v instanceof Number) {
                    nums.merge(target, ((Number) v).doubleValue(), Double::sum);
                } else if (v instanceof String && !((String) v).trim().isEmpty()) {
                    texts.computeIfAbsent(target, x -> new LinkedHashMap<>())
                            .computeIfAbsent(stationName, x -> new LinkedHashSet<>())
                            .add(((String) v).trim());
                }
            }
        }

        Map<String, Object> result() {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, Double> e : nums.entrySet()) {
                out.put(e.getKey(), e.getValue());
            }
            for (Map.Entry<String, LinkedHashMap<String, LinkedHashSet<String>>> e : texts.entrySet()) {
                StringBuilder sb = new StringBuilder();
                for (Map.Entry<String, LinkedHashSet<String>> st : e.getValue().entrySet()) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(st.getKey()).append("：");
                    int i = 0;
                    for (String v : st.getValue()) {
                        if (i++ > 0) {
                            sb.append('、');
                        }
                        sb.append(v);
                    }
                }
                if (sb.length() > 800) {
                    sb.setLength(800);
                    sb.append("…");
                }
                out.put(e.getKey(), sb.toString());
            }
            return out;
        }
    }

    // ==================== 查询 ====================

    /** 已保存的汇总记录（手工汇总） */
    public List<Map<String, Object>> list(String from, String to, String shift) {
        LocalDate t = parseDate(to, LocalDate.now());
        LocalDate f = parseDate(from, t.minusDays(30));
        StringBuilder sql = new StringBuilder(
                "SELECT id, report_date, shift, report_data, update_by, update_time FROM report_summary "
                        + "WHERE report_date BETWEEN ? AND ?");
        List<Object> args = new ArrayList<>();
        args.add(java.sql.Date.valueOf(f));
        args.add(java.sql.Date.valueOf(t));
        if (shift != null && !shift.isEmpty()) {
            sql.append(" AND shift=?");
            args.add(shift);
        }
        sql.append(" ORDER BY report_date DESC, shift");
        return jdbc.query(sql.toString(), this::mapRow, args.toArray());
    }

    /**
     * 汇总视图（确定性展示规则，避免反复进出页面显示不一致）：
     * - 手工汇总存在且**不早于**所有车站的最后上报时间 → 展示手工汇总（即“最后一次修改的数据”）
     * - 否则（车站有新上报）→ 展示按各站实时汇总
     * 同一时刻反复进入结果始终一致；只有车站再次上传才会切换为实时汇总。
     */
    public Map<String, Object> view(String date, String shift, User user) {
        LocalDate d = parseDate(date, LocalDate.now());
        checkShift(shift);
        Map<String, Object> saved = findSaved(d, shift);
        Map<String, Object> auto = aggregate(d, shift);

        String maxSourceTime = null;
        Object srcObj = auto.get("sources");
        if (srcObj instanceof List) {
            for (Object o : (List<?>) srcObj) {
                if (o instanceof Map) {
                    Object t = ((Map<?, ?>) o).get("updateTime");
                    if (t != null) {
                        String ts = String.valueOf(t);
                        if (maxSourceTime == null || ts.compareTo(maxSourceTime) > 0) {
                            maxSourceTime = ts;
                        }
                    }
                }
            }
        }
        boolean manualNewer = saved != null && (maxSourceTime == null
                || String.valueOf(saved.get("updateTime")).compareTo(maxSourceTime) >= 0);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reportDate", d.toString());
        result.put("shift", shift);
        result.put("manual", manualNewer);              // 当前展示是否为手工汇总
        result.put("manualSaved", saved != null);       // 是否存在手工汇总（可能已被新上报覆盖显示）
        result.put("data", manualNewer ? saved.get("data") : auto.get("data"));
        result.put("manualData", saved == null ? null : saved.get("data"));
        result.put("autoData", auto.get("data"));
        result.put("sources", auto.get("sources"));
        result.put("sourcesData", auto.get("sourcesData"));
        result.put("stationCount", auto.get("stationCount"));
        if (saved != null) {
            result.put("updateBy", saved.get("updateBy"));
            result.put("updateTime", saved.get("updateTime"));
        }
        return result;
    }

    /** 按各站数据自动汇总（运输表折叠为一行；文本按车站分行） */
    public Map<String, Object> aggregate(LocalDate date, String shift) {
        TplInfo tpl = tplFor(shift);
        List<Map<String, Object>> rows = loadStationReports(java.sql.Date.valueOf(date), java.sql.Date.valueOf(date),
                shift);
        Agg agg = new Agg(tpl);
        List<Map<String, Object>> sources = new ArrayList<>();
        List<Map<String, Object>> sourcesData = new ArrayList<>();

        for (Map<String, Object> r : rows) {
            @SuppressWarnings("unchecked")
            Map<String, Object> data = (Map<String, Object>) r.get("data");
            agg.add(String.valueOf(r.get("stationName")), data);

            Map<String, Object> s = new LinkedHashMap<>();
            s.put("stationId", r.get("stationId"));
            s.put("stationName", r.get("stationName"));
            s.put("updateTime", r.get("updateTime"));
            sources.add(s);

            Map<String, Object> sd = new LinkedHashMap<>();
            sd.put("stationId", r.get("stationId"));
            sd.put("stationName", r.get("stationName"));
            sd.put("updateTime", r.get("updateTime"));
            sd.put("data", data);
            sourcesData.add(sd);
        }

        Map<String, Object> data = agg.result();
        // 运输表合并为一栏：行数固定 1
        for (String tk : tpl.tableKeys) {
            if (!tk.isEmpty()) {
                data.put("_rows_" + tk, 1);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("data", data);
        out.put("sources", sources);
        out.put("sourcesData", sourcesData);
        out.put("stationCount", rows.size());
        return out;
    }

    /**
     * 汇总查询（区间）：按日期+班次聚合，手工汇总优先，否则按各站自动汇总；
     * 每行附带数据来源车站。区间上限 92 天。
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> query(String from, String to, String shift) {
        LocalDate t = parseDate(to, LocalDate.now());
        LocalDate f = parseDate(from, t.minusDays(30));
        if (f.isAfter(t)) {
            LocalDate tmp = f;
            f = t;
            t = tmp;
        }
        if (t.toEpochDay() - f.toEpochDay() > 92) {
            throw new ApiException("查询范围最长 92 天");
        }
        boolean byShift = shift != null && !shift.trim().isEmpty();
        if (byShift) {
            checkShift(shift);
        }

        // 1) 手工汇总
        Map<String, Map<String, Object>> saved = new LinkedHashMap<>();
        StringBuilder sq = new StringBuilder(
                "SELECT report_date, shift, report_data, update_by, update_time FROM report_summary "
                        + "WHERE report_date BETWEEN ? AND ?");
        List<Object> sargs = new ArrayList<>();
        sargs.add(java.sql.Date.valueOf(f));
        sargs.add(java.sql.Date.valueOf(t));
        if (byShift) {
            sq.append(" AND shift=?");
            sargs.add(shift);
        }
        jdbc.query(sq.toString(), (rs) -> {
            java.sql.Date d = rs.getDate("report_date");
            String key = d + "|" + rs.getString("shift");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("data", parse(rs.getString("report_data")));
            m.put("updateBy", rs.getString("update_by"));
            Timestamp ut = rs.getTimestamp("update_time");
            m.put("updateTime", ut == null ? null : ut.toLocalDateTime().format(TS));
            saved.put(key, m);
        }, sargs.toArray());

        // 2) 各站报表（一次查询，内存按日期+班次聚合）
        StringBuilder rq = new StringBuilder(
                "SELECT r.report_date, r.shift, r.station_id, s.name AS station_name, r.report_data, "
                        + "r.update_by, r.update_time "
                        + "FROM report r LEFT JOIN sys_station s ON s.id = r.station_id "
                        + "WHERE r.report_date BETWEEN ? AND ? AND r.station_id <> 0");
        List<Object> rargs = new ArrayList<>();
        rargs.add(java.sql.Date.valueOf(f));
        rargs.add(java.sql.Date.valueOf(t));
        if (byShift) {
            rq.append(" AND r.shift=?");
            rargs.add(shift);
        }
        rq.append(" ORDER BY r.report_date, r.shift, s.sort_no, r.station_id");

        Map<String, Agg> aggs = new LinkedHashMap<>();
        Map<String, List<Map<String, Object>>> srcMap = new LinkedHashMap<>();
        jdbc.query(rq.toString(), (rs) -> {
            java.sql.Date d = rs.getDate("report_date");
            String sh = rs.getString("shift");
            String key = d + "|" + sh;
            Agg agg = aggs.computeIfAbsent(key, k -> new Agg(tplFor(sh)));
            String name = rs.getString("station_name");
            long sid = rs.getLong("station_id");
            String stationName = name == null ? String.valueOf(sid) : name;
            agg.add(stationName, parse(rs.getString("report_data")));

            Timestamp ut = rs.getTimestamp("update_time");
            Map<String, Object> src = new LinkedHashMap<>();
            src.put("stationId", sid);
            src.put("stationName", stationName);
            src.put("updateBy", rs.getString("update_by"));
            src.put("updateTime", ut == null ? null : ut.toLocalDateTime().format(TS));
            srcMap.computeIfAbsent(key, k -> new ArrayList<>()).add(src);
        }, rargs.toArray());

        // 3) 合并
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(aggs.keySet());
        keys.addAll(saved.keySet());

        List<Map<String, Object>> out = new ArrayList<>();
        for (String key : keys) {
            String[] parts = key.split("\\|");
            String sh = parts[1];
            Agg agg = aggs.get(key);
            Map<String, Object> autoData = agg == null ? new LinkedHashMap<>() : agg.result();
            if (agg != null) {
                for (String tk : tplFor(sh).tableKeys) {
                    if (!tk.isEmpty()) {
                        autoData.put("_rows_" + tk, 1);
                    }
                }
            }
            List<Map<String, Object>> sources = srcMap.getOrDefault(key, new ArrayList<>());
            Map<String, Object> sv = saved.get(key);
            // 与 view 保持同一规则：手工汇总不早于所有车站上报时才作为展示数据
            String maxSrc = null;
            String maxSrcBy = null;
            for (Map<String, Object> src : sources) {
                Object srcTime = src.get("updateTime");
                if (srcTime != null && (maxSrc == null || String.valueOf(srcTime).compareTo(maxSrc) > 0)) {
                    maxSrc = String.valueOf(srcTime);
                    maxSrcBy = src.get("updateBy") == null ? null : String.valueOf(src.get("updateBy"));
                }
            }
            boolean manualNewer = sv != null && (maxSrc == null
                    || String.valueOf(sv.get("updateTime")).compareTo(maxSrc) >= 0);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("reportDate", parts[0]);
            row.put("shift", sh);
            row.put("manual", manualNewer);
            row.put("manualSaved", sv != null);
            row.put("manualData", sv == null ? null : sv.get("data"));
            row.put("data", manualNewer ? sv.get("data") : autoData);
            row.put("autoData", autoData);
            row.put("sources", sources);
            row.put("stationCount", sources.size());
            // 修改人/修改时间跟随“当前展示的数据”：
            // 手工汇总取汇总记录；自动汇总取最近一次车站上报的人与时间（汇总页修改各站行也会刷新这里）
            row.put("updateBy", manualNewer ? sv.get("updateBy")
                    : (maxSrcBy != null ? maxSrcBy : (sources.isEmpty() ? null : "自动汇总")));
            row.put("updateTime", manualNewer ? sv.get("updateTime") : maxSrc);
            out.add(row);
        }
        out.sort((a, b) -> {
            int d = String.valueOf(b.get("reportDate")).compareTo(String.valueOf(a.get("reportDate")));
            if (d != 0) {
                return d;
            }
            return String.valueOf(a.get("shift")).compareTo(String.valueOf(b.get("shift")));
        });
        return out;
    }

    /** 车站报表变更（用于“数据已更新”提示） */
    public List<Map<String, Object>> changes(String date, String shift, String since) {
        LocalDate d = parseDate(date, LocalDate.now());
        checkShift(shift);
        String sinceVal = (since == null || since.trim().isEmpty())
                ? LocalDate.now().minusDays(1) + " 00:00:00" : since.trim();
        return jdbc.query(
                "SELECT r.id, r.station_id, s.name AS station_name, r.update_by, r.update_time "
                        + "FROM report r LEFT JOIN sys_station s ON s.id = r.station_id "
                        + "WHERE r.report_date=? AND r.shift=? AND r.station_id <> 0 AND r.update_time > ? "
                        + "ORDER BY r.update_time DESC",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    long sid = rs.getLong("station_id");
                    m.put("stationId", sid);
                    String name = rs.getString("station_name");
                    m.put("stationName", name == null ? String.valueOf(sid) : name);
                    m.put("updateBy", rs.getString("update_by"));
                    Timestamp t = rs.getTimestamp("update_time");
                    m.put("updateTime", t == null ? null : t.toLocalDateTime().format(TS));
                    return m;
                }, java.sql.Date.valueOf(d), shift, java.sql.Timestamp.valueOf(sinceVal));
    }

    /** 保存手工汇总（仅调度/管理员，日期范围 T-1 ~ T+1） */
    @Transactional
    public Map<String, Object> save(String date, String shift, Map<String, Object> data, User user) {
        if (!user.isAdmin() && !user.isDispatch()) {
            throw new ApiException(403, "仅调度或段管理员可修改全段汇总报表");
        }
        LocalDate d = parseDate(date, null);
        if (d == null) {
            throw new ApiException("日期格式不正确");
        }
        checkShift(shift);
        LocalDate today = LocalDate.now();
        if (d.isBefore(today.minusDays(1)) || d.isAfter(today.plusDays(1))) {
            throw new ApiException("只能填报/修改 " + today.minusDays(1) + " 至 " + today.plusDays(1)
                    + " 的汇总报表（今天及前后各 1 天）");
        }
        if (data == null) {
            data = new LinkedHashMap<>();
        }
        String json = JsonUtil.toJson(data);
        int n = jdbc.update("UPDATE report_summary SET report_data=?, update_by=?, update_time=CURRENT_TIMESTAMP "
                        + "WHERE report_date=? AND shift=?", json, user.getUsername(),
                java.sql.Date.valueOf(d), shift);
        if (n == 0) {
            jdbc.update("INSERT INTO report_summary(report_date, shift, report_data, update_by, update_time) "
                    + "VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                    java.sql.Date.valueOf(d), shift, json, user.getUsername());
        }
        audit.log(user, "SUMMARY_SAVE", "保存全段汇总报表 " + d + " " + Dates.shiftLabel(shift));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("saved", true);
        return r;
    }

    /**
     * 班次结束时自动保存汇总快照（每天 06:00 / 18:00 由定时任务调用）：
     * - 取当前各站数据实时汇总结果，写入 report_summary（同一日期+班次覆盖为最新一份）
     * - 无车站上报时不保存，避免生成空快照
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> autoSave(LocalDate date, String shift) {
        checkShift(shift);
        Map<String, Object> auto = aggregate(date, shift);
        int count = auto.get("stationCount") instanceof Number
                ? ((Number) auto.get("stationCount")).intValue() : 0;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("reportDate", date.toString());
        r.put("shift", shift);
        r.put("stationCount", count);
        if (count <= 0) {
            r.put("saved", false);
            r.put("reason", "当前班次暂无车站上报，未保存");
            return r;
        }
        Map<String, Object> data = auto.get("data") instanceof Map
                ? (Map<String, Object>) auto.get("data") : new LinkedHashMap<>();
        String json = JsonUtil.toJson(data);
        int n = jdbc.update("UPDATE report_summary SET report_data=?, update_by=?, update_time=CURRENT_TIMESTAMP "
                        + "WHERE report_date=? AND shift=?", json, "系统自动",
                java.sql.Date.valueOf(date), shift);
        if (n == 0) {
            jdbc.update("INSERT INTO report_summary(report_date, shift, report_data, update_by, update_time) "
                            + "VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                    java.sql.Date.valueOf(date), shift, json, "系统自动");
        }
        audit.log("SUMMARY_AUTO_SAVE", "自动保存全段汇总报表 " + date + " " + Dates.shiftLabel(shift)
                + "（" + count + " 站）");
        r.put("saved", true);
        return r;
    }

    // ==================== 内部工具 ====================

    private List<Map<String, Object>> loadStationReports(java.sql.Date from, java.sql.Date to, String shift) {
        StringBuilder sql = new StringBuilder(
                "SELECT r.station_id, s.name AS station_name, r.report_data, r.update_time "
                        + "FROM report r LEFT JOIN sys_station s ON s.id = r.station_id "
                        + "WHERE r.report_date BETWEEN ? AND ? AND r.station_id <> 0");
        List<Object> args = new ArrayList<>();
        args.add(from);
        args.add(to);
        if (shift != null && !shift.isEmpty()) {
            sql.append(" AND r.shift=?");
            args.add(shift);
        }
        sql.append(" ORDER BY s.sort_no, r.station_id");
        return jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            long sid = rs.getLong("station_id");
            m.put("stationId", sid);
            String name = rs.getString("station_name");
            m.put("stationName", name == null ? String.valueOf(sid) : name);
            m.put("data", parse(rs.getString("report_data")));
            Timestamp ut = rs.getTimestamp("update_time");
            m.put("updateTime", ut == null ? null : ut.toLocalDateTime().format(TS));
            return m;
        }, args.toArray());
    }

    private Map<String, Object> findSaved(LocalDate d, String shift) {
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT report_data, update_by, update_time FROM report_summary WHERE report_date=? AND shift=?",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("data", parse(rs.getString("report_data")));
                    m.put("updateBy", rs.getString("update_by"));
                    Timestamp t = rs.getTimestamp("update_time");
                    m.put("updateTime", t == null ? null : t.toLocalDateTime().format(TS));
                    return m;
                }, java.sql.Date.valueOf(d), shift);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Map<String, Object> mapRow(ResultSet rs, int i) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rs.getLong("id"));
        java.sql.Date d = rs.getDate("report_date");
        m.put("reportDate", d == null ? null : d.toString());
        m.put("shift", rs.getString("shift"));
        m.put("data", parse(rs.getString("report_data")));
        m.put("updateBy", rs.getString("update_by"));
        Timestamp t = rs.getTimestamp("update_time");
        m.put("updateTime", t == null ? null : t.toLocalDateTime().format(TS));
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String json) {
        if (json == null || json.isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            return JsonUtil.MAPPER.readValue(json, Map.class);
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private LocalDate parseDate(String s, LocalDate def) {
        if (s == null || s.trim().isEmpty()) {
            return def;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (Exception e) {
            if (def != null) {
                return def;
            }
            throw new ApiException("日期格式不正确（应为 yyyy-MM-dd）");
        }
    }

    private void checkShift(String shift) {
        if (!Dates.SHIFT_DAY.equals(shift) && !Dates.SHIFT_NIGHT.equals(shift)) {
            throw new ApiException("班次不合法");
        }
    }
}
