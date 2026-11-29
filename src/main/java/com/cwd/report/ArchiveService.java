package com.cwd.report;

import com.cwd.service.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 报表归档：在线可查 1 年，超期整行迁移至 report_archive（不做快照）
 * 归档数据永久保留，不做任何清理；迁移时跳过已归档记录，可重复执行
 */
@Service
public class ArchiveService {

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ArchiveService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** 归档 report_date < 今天-365天 的记录，返回迁移条数（可重复执行，幂等；历史归档永久保留） */
    @Transactional
    public int runArchive() {
        LocalDate cutoff = LocalDate.now().minusDays(365);
        // 只迁移尚未归档的记录；不再清理 report_archive，历史归档永久保留
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM report r WHERE r.report_date < ? AND NOT EXISTS ("
                        + "SELECT 1 FROM report_archive a WHERE a.station_id = r.station_id "
                        + "AND a.report_date = r.report_date AND a.shift = r.shift)",
                Integer.class, cutoff);
        jdbc.update("INSERT INTO report_archive(station_id, report_date, shift, report_data, changed_keys, "
                        + "update_by, create_time, update_time, archive_time) "
                        + "SELECT r.station_id, r.report_date, r.shift, r.report_data, r.changed_keys, r.update_by, "
                        + "r.create_time, r.update_time, CURRENT_TIMESTAMP FROM report r WHERE r.report_date < ? "
                        + "AND NOT EXISTS (SELECT 1 FROM report_archive a WHERE a.station_id = r.station_id "
                        + "AND a.report_date = r.report_date AND a.shift = r.shift)",
                cutoff);
        jdbc.update("DELETE FROM report WHERE report_date < ?", cutoff);
        int moved = count == null ? 0 : count;
        audit.log("system", "ARCHIVE_RUN", "归档完成：截止日期 " + cutoff + "，迁移 " + moved + " 条");
        return moved;
    }
}
