package com.cwd.command;

import com.cwd.common.ApiException;
import com.cwd.common.User;
import com.cwd.service.AuditService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 命令签收：上传（选择性下发）→ 车站弹窗签收 → 调度/管理员督办
 */
@Service
public class CommandService {

    private static final int MAX_FILES = 20;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    @Value("${app.upload-dir}")
    private String uploadDir;

    public CommandService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** 上传命令并下发到选定车站（支持多个附件、任意文件格式） */
    @Transactional
    public Map<String, Object> upload(String title, String docNo, String sourceUnit, String cmdDate,
                                      String remark, List<MultipartFile> files, List<Long> stationIds, User user) {
        if (title == null || title.trim().isEmpty()) {
            throw new ApiException("请填写命令标题");
        }
        if (stationIds == null || stationIds.isEmpty()) {
            throw new ApiException("请至少选择一个下发车站");
        }
        if (files == null || files.isEmpty()) {
            throw new ApiException("请至少上传一个附件");
        }
        if (files.size() > MAX_FILES) {
            throw new ApiException("单条命令最多上传 " + MAX_FILES + " 个附件");
        }
        List<MultipartFile> valid = new ArrayList<>();
        for (MultipartFile f : files) {
            if (f != null && !f.isEmpty()) {
                valid.add(f);
            }
        }
        if (valid.isEmpty()) {
            throw new ApiException("上传的附件为空");
        }
        LocalDate date = null;
        if (cmdDate != null && !cmdDate.isEmpty()) {
            try {
                date = LocalDate.parse(cmdDate);
            } catch (Exception e) {
                throw new ApiException("命令日期格式不正确");
            }
        }

        // 目标车站校验
        Set<Long> targets = new HashSet<>(stationIds);
        for (Long sid : targets) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, name, enabled FROM sys_station WHERE id=?", sid);
            if (rows.isEmpty()) {
                throw new ApiException("所选车站不存在（id=" + sid + "）");
            }
            if (((Number) rows.get(0).get("enabled")).intValue() == 0) {
                throw new ApiException("车站“" + rows.get(0).get("name") + "”已停用，不能下发");
            }
        }

        // 附件落盘：uploadDir/yyyyMM/uuid.ext（不限制扩展名，文件名仅用于展示）
        String month = MONTH.format(LocalDateTime.now());
        Path base = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path dir = base.resolve(month);
        List<String[]> stored = new ArrayList<>(); // [origName, relPath, size]
        try {
            Files.createDirectories(dir);
            for (MultipartFile f : valid) {
                String original = f.getOriginalFilename() == null ? "未命名文件" : f.getOriginalFilename();
                // 仅取文件名部分，防止路径穿越
                int slash = Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\'));
                if (slash >= 0) {
                    original = original.substring(slash + 1);
                }
                String ext = ext(original);
                String name = UUID.randomUUID().toString().replace("-", "") + (ext.isEmpty() ? "" : "." + ext);
                f.transferTo(dir.resolve(name).toFile());
                stored.add(new String[]{trimTo(original, 255), month + "/" + name, String.valueOf(f.getSize())});
            }
        } catch (Exception e) {
            throw new ApiException("附件保存失败：" + e.getMessage());
        }

        final LocalDate cmdDateVal = date;
        final List<String[]> storedVal = stored;
        String fileNameSummary = stored.get(0)[0] + (stored.size() > 1 ? " 等" + stored.size() + "个" : "");
        KeyHolder kh = new GeneratedKeyHolder();
        String sql = "INSERT INTO command(title, doc_no, source_unit, cmd_date, file_name, stored_path, "
                + "file_size, remark, upload_by, upload_time) VALUES (?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)";
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, title.trim());
            ps.setString(2, trimTo(docNo, 100));
            ps.setString(3, trimTo(sourceUnit, 100));
            ps.setDate(4, cmdDateVal == null ? null : java.sql.Date.valueOf(cmdDateVal));
            ps.setString(5, fileNameSummary);
            ps.setString(6, storedVal.get(0)[1]);
            ps.setLong(7, Long.parseLong(storedVal.get(0)[2]));
            ps.setString(8, trimTo(remark, 500));
            ps.setString(9, user.getUsername());
            return ps;
        }, kh);
        // H2/金仓的 RETURN_GENERATED_KEYS 返回列名大小写不一致，按列名忽略大小写取 id；
        // 取不到时兜底取第一个数值列，避免因驱动差异导致上传失败
        long commandId = 0;
        Map<String, Object> keys = kh.getKeys();
        if (keys != null) {
            for (Map.Entry<String, Object> e : keys.entrySet()) {
                if ("id".equalsIgnoreCase(e.getKey()) && e.getValue() instanceof Number) {
                    commandId = ((Number) e.getValue()).longValue();
                    break;
                }
            }
            if (commandId == 0) {
                for (Object v : keys.values()) {
                    if (v instanceof Number) {
                        commandId = ((Number) v).longValue();
                        break;
                    }
                }
            }
        }
        if (commandId == 0) {
            throw new ApiException("命令保存失败（未能取得主键）");
        }
        int sort = 0;
        for (String[] s : stored) {
            jdbc.update("INSERT INTO command_file(command_id, file_name, stored_path, file_size, sort_no) "
                    + "VALUES (?,?,?,?,?)", commandId, s[0], s[1], Long.parseLong(s[2]), sort++);
        }

        for (Long sid : targets) {
            jdbc.update("INSERT INTO command_receipt(command_id, station_id) VALUES (?,?)", commandId, sid);
        }
        audit.log(user, "CMD_UPLOAD", "上传命令【" + title.trim() + "】并下发 " + targets.size() + " 个车站");

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", commandId);
        r.put("targetCount", targets.size());
        return r;
    }

    /** 命令列表：车站账号附带本人签收状态（mine=unsigned 只看待签），调度/管理员附带签收进度 */
    public List<Map<String, Object>> list(String from, String to, String keyword, String mine, User user) {
        StringBuilder sql = new StringBuilder();
        List<Object> args = new ArrayList<>();
        if (user.isStation()) {
            sql.append("SELECT c.id, c.title, c.doc_no, c.source_unit, c.cmd_date, c.file_name, c.file_size, "
                    + "c.remark, c.upload_by, c.upload_time, r.sign_time AS my_sign_time, r.sign_user AS my_sign_user, "
                    + "r.remark AS my_remark, r.id AS my_receipt_id "
                    + "FROM command c JOIN command_receipt r ON r.command_id = c.id AND r.station_id = ? WHERE 1=1");
            args.add(user.getStationId());
        } else {
            sql.append("SELECT c.id, c.title, c.doc_no, c.source_unit, c.cmd_date, c.file_name, c.file_size, "
                    + "c.remark, c.upload_by, c.upload_time, "
                    + "(SELECT COUNT(*) FROM command_receipt x WHERE x.command_id = c.id) AS target_count, "
                    + "(SELECT COUNT(*) FROM command_receipt x WHERE x.command_id = c.id AND x.sign_time IS NOT NULL) AS signed_count "
                    + "FROM command c WHERE 1=1");
        }
        if (from != null && !from.isEmpty()) {
            sql.append(" AND c.upload_time >= ?");
            args.add(from + " 00:00:00");
        }
        if (to != null && !to.isEmpty()) {
            sql.append(" AND c.upload_time <= ?");
            args.add(to + " 23:59:59");
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            sql.append(" AND (UPPER(c.title) LIKE ? OR UPPER(c.doc_no) LIKE ?)");
            String like = "%" + keyword.trim().toUpperCase() + "%";
            args.add(like);
            args.add(like);
        }
        if (user.isStation() && "unsigned".equals(mine)) {
            sql.append(" AND r.sign_time IS NULL");
        }
        sql.append(" ORDER BY c.id DESC LIMIT 500");
        List<Map<String, Object>> rows = jdbc.query(sql.toString(), (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getLong("id"));
            m.put("title", rs.getString("title"));
            m.put("docNo", rs.getString("doc_no"));
            m.put("sourceUnit", rs.getString("source_unit"));
            java.sql.Date d = rs.getDate("cmd_date");
            m.put("cmdDate", d == null ? null : d.toString());
            m.put("fileName", rs.getString("file_name"));
            m.put("fileSize", rs.getLong("file_size"));
            m.put("remark", rs.getString("remark"));
            m.put("uploadBy", rs.getString("upload_by"));
            Timestamp ut = rs.getTimestamp("upload_time");
            m.put("uploadTime", ut == null ? null : ut.toLocalDateTime().format(TS));
            if (user.isStation()) {
                Timestamp st = rs.getTimestamp("my_sign_time");
                m.put("mySigned", st != null);
                m.put("mySignTime", st == null ? null : st.toLocalDateTime().format(TS));
                m.put("myRemark", rs.getString("my_remark"));
            } else {
                m.put("targetCount", rs.getInt("target_count"));
                m.put("signedCount", rs.getInt("signed_count"));
            }
            return m;
        }, args.toArray());
        // 附件清单（每条命令可能多个附件）
        for (Map<String, Object> row : rows) {
            row.put("files", files(((Number) row.get("id")).longValue()));
        }
        return rows;
    }

    /** 某条命令的附件清单 */
    public List<Map<String, Object>> files(long commandId) {
        return jdbc.query(
                "SELECT id, file_name, file_size, sort_no FROM command_file WHERE command_id=? ORDER BY sort_no, id",
                (rs, i) -> {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("id", rs.getLong("id"));
                    f.put("fileName", rs.getString("file_name"));
                    f.put("fileSize", rs.getLong("file_size"));
                    f.put("path", "/api/commands/" + commandId + "/files/" + rs.getLong("id"));
                    return f;
                }, commandId);
    }

    public Map<String, Object> detail(long id, User user) {
        Map<String, Object> cmd = findOne(id);
        cmd.put("files", files(id));
        if (user.isStation()) {
            List<Map<String, Object>> mine = jdbc.queryForList(
                    "SELECT sign_time, sign_user, remark FROM command_receipt WHERE command_id=? AND station_id=?",
                    id, user.getStationId());
            cmd.put("mySigned", !mine.isEmpty() && mine.get(0).get("sign_time") != null);
            cmd.put("myReceipt", mine.isEmpty() ? null : mine.get(0));
        }
        return cmd;
    }

    /** 签收清单（督办），仅调度/管理员 */
    public List<Map<String, Object>> receipts(long id, User user) {
        if (user.isStation()) {
            throw new ApiException(403, "车站账号无权查看签收清单");
        }
        return jdbc.query("SELECT s.name AS station_name, s.code AS station_code, r.sign_user, r.sign_time, r.remark "
                        + "FROM command_receipt r JOIN sys_station s ON s.id = r.station_id "
                        + "WHERE r.command_id = ? ORDER BY s.sort_no",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("stationName", rs.getString("station_name"));
                    m.put("stationCode", rs.getString("station_code"));
                    m.put("signUser", rs.getString("sign_user"));
                    Timestamp st = rs.getTimestamp("sign_time");
                    m.put("signTime", st == null ? null : st.toLocalDateTime().format(TS));
                    m.put("signed", st != null);
                    m.put("remark", rs.getString("remark"));
                    return m;
                }, id);
    }

    /** 车站签收：签收人由用户手工填写（不设备注） */
    @Transactional
    public Map<String, Object> sign(long id, String signUser, User user) {
        if (!user.isStation() || user.getStationId() == null) {
            throw new ApiException(403, "仅车站账号签收命令");
        }
        String signer = signUser == null ? "" : signUser.trim();
        if (signer.isEmpty()) {
            throw new ApiException("请填写签收人");
        }
        if (signer.length() > 32) {
            throw new ApiException("签收人姓名过长（最多 32 字）");
        }
        int n = jdbc.update("UPDATE command_receipt SET sign_user=?, sign_time=CURRENT_TIMESTAMP, remark=NULL "
                        + "WHERE command_id=? AND station_id=? AND sign_time IS NULL",
                signer, id, user.getStationId());
        if (n == 0) {
            Integer exists = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM command_receipt WHERE command_id=? AND station_id=?",
                    Integer.class, id, user.getStationId());
            if (exists != null && exists > 0) {
                throw new ApiException("该命令本站已签收过，无需重复签收");
            }
            throw new ApiException("该命令未下发到本站");
        }
        String title = jdbc.queryForObject("SELECT title FROM command WHERE id=?", String.class, id);
        audit.log(user, "CMD_SIGN", "签收命令【" + title + "】（" + user.getStationName() + "，签收人：" + signer + "）");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("signed", true);
        return r;
    }

    /** 附件访问权限：车站账号仅可访问下发到本站的命令 */
    public void assertCanAccess(long id, User user) {
        if (user.isStation()) {
            Integer c = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM command_receipt WHERE command_id=? AND station_id=?",
                    Integer.class, id, user.getStationId());
            if (c == null || c == 0) {
                throw new ApiException(403, "该命令未下发到本站，无权查看附件");
            }
        }
    }

    /** 读取某个附件文件（校验归属） */
    public File loadFile(long commandId, long fileId) {
        Map<String, Object> f = fileRow(commandId, fileId);
        String rel = (String) f.get("stored_path");
        Path p = Paths.get(uploadDir).toAbsolutePath().normalize().resolve(rel);
        File file = p.toFile();
        if (!file.exists() || !file.isFile()) {
            throw new ApiException(404, "附件文件在服务器上不存在，请联系管理员检查存储目录");
        }
        return file;
    }

    public String fileName(long commandId, long fileId) {
        return (String) fileRow(commandId, fileId).get("file_name");
    }

    private Map<String, Object> fileRow(long commandId, long fileId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, file_name, stored_path FROM command_file WHERE id=? AND command_id=?",
                fileId, commandId);
        if (rows.isEmpty()) {
            throw new ApiException(404, "附件不存在");
        }
        return rows.get(0);
    }

    /** 兼容旧接口：取该命令的第一个附件 */
    public File loadFirstFile(long commandId) {
        List<Map<String, Object>> fs = files(commandId);
        if (fs.isEmpty()) {
            throw new ApiException(404, "该命令没有附件");
        }
        return loadFile(commandId, ((Number) fs.get(0).get("id")).longValue());
    }

    public String firstFileName(long commandId) {
        List<Map<String, Object>> fs = files(commandId);
        if (fs.isEmpty()) {
            return "附件";
        }
        return (String) fs.get(0).get("fileName");
    }

    private Map<String, Object> findOne(long id) {
        List<Map<String, Object>> rows = jdbc.query(
                "SELECT id, title, doc_no, source_unit, cmd_date, file_name, stored_path, file_size, remark, "
                        + "upload_by, upload_time FROM command WHERE id=?",
                (rs, i) -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", rs.getLong("id"));
                    m.put("title", rs.getString("title"));
                    m.put("docNo", rs.getString("doc_no"));
                    m.put("sourceUnit", rs.getString("source_unit"));
                    java.sql.Date d = rs.getDate("cmd_date");
                    m.put("cmdDate", d == null ? null : d.toString());
                    m.put("fileName", rs.getString("file_name"));
                    m.put("storedPath", rs.getString("stored_path"));
                    m.put("fileSize", rs.getLong("file_size"));
                    m.put("remark", rs.getString("remark"));
                    m.put("uploadBy", rs.getString("upload_by"));
                    Timestamp ut = rs.getTimestamp("upload_time");
                    m.put("uploadTime", ut == null ? null : ut.toLocalDateTime().format(TS));
                    return m;
                }, id);
        if (rows.isEmpty()) {
            throw new ApiException(404, "命令不存在");
        }
        return rows.get(0);
    }

    private String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase();
    }

    private String trimTo(String s, int max) {
        if (s == null) {
            return null;
        }
        s = s.trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}
