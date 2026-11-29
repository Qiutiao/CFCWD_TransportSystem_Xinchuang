package com.cwd.report;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.service.AuditService;
import com.cwd.util.WebIO;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

import javax.servlet.http.HttpServletResponse;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Map;

/**
 * 现在车报表接口
 */
@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;
    private final ExcelExportService excel;
    private final AuditService audit;

    public ReportController(ReportService reportService, ExcelExportService excel, AuditService audit) {
        this.reportService = reportService;
        this.excel = excel;
        this.audit = audit;
    }

    @GetMapping
    public R list(@RequestParam(required = false) String from,
                  @RequestParam(required = false) String to,
                  @RequestParam(required = false) Long stationId,
                  @RequestParam(required = false) String shift,
                  @RequestParam(defaultValue = "false") boolean archive,
                  @SessionAttribute("user") User user) {
        return R.ok(reportService.list(from, to, stationId, shift, archive, user));
    }

    /** 上一班的交班结存数据（前端按模板 carryFrom 字段带入） */
    @GetMapping("/prev")
    public R prev(@RequestParam String reportDate,
                  @RequestParam String shift,
                  @RequestParam(required = false) Long stationId,
                  @SessionAttribute("user") User user) {
        return R.ok(reportService.prev(reportDate, shift, stationId, user));
    }

    @PostMapping
    public R save(@RequestBody Map<String, Object> body, @SessionAttribute("user") User user) {
        return R.ok(reportService.save(body, user));
    }

    @DeleteMapping("/{id}")
    public R delete(@PathVariable long id,
                    @RequestParam(defaultValue = "false") boolean archive,
                    @SessionAttribute("user") User user) {
        reportService.delete(id, archive, user);
        return R.ok();
    }

    /** 单条报表导出（操作栏“导出”按钮） */
    @GetMapping("/{id}/export")
    public void exportOne(@PathVariable long id,
                          @RequestParam(defaultValue = "false") boolean archive,
                          @SessionAttribute("user") User user,
                          HttpServletResponse response) throws Exception {
        Map<String, Object> row = reportService.one(id, archive);
        audit.log(user, "EXPORT", "导出单条报表：" + row.get("stationName") + " " + row.get("reportDate")
                + " " + row.get("shift"));
        byte[] bytes = excel.buildReportsWorkbook(java.util.Collections.singletonList(row), false);
        WebIO.responseXlsx(response, bytes,
                "报表_" + row.get("stationName") + "_" + row.get("reportDate") + "_" + row.get("shift") + ".xlsx");
    }

    /** 导出 Excel：mode=DETAIL 明细 / SUMMARY 按日班汇总 */
    @GetMapping("/export")
    public void export(@RequestParam String from,
                       @RequestParam String to,
                       @RequestParam(required = false) Long stationId,
                       @RequestParam(required = false) String shift,
                       @RequestParam(defaultValue = "false") boolean archive,
                       @RequestParam(defaultValue = "DETAIL") String mode,
                       @SessionAttribute("user") User user,
                       HttpServletResponse response) throws Exception {
        Object rows = reportService.list(from, to, stationId, shift, archive, user);
        audit.log(user, "EXPORT", "导出现在车报表（" + ("SUMMARY".equals(mode) ? "汇总" : "明细")
                + "）" + from + "~" + to + (archive ? " [归档]" : ""));
        byte[] bytes = excel.buildReportsWorkbook(rows, "SUMMARY".equals(mode));
        WebIO.responseXlsx(response, bytes,
                ("SUMMARY".equals(mode) ? "现在车报表汇总_" : "现在车报表_") + from + "_" + to + (archive ? "_归档" : "") + ".xlsx");
    }
}
