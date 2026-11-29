package com.cwd.report;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.service.AuditService;
import com.cwd.util.WebIO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;

import javax.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 全段汇总报表接口（独立于各站报表的查询池；车站账号不可访问）
 */
@RestController
@RequestMapping("/api/summary")
public class SummaryController {

    private final SummaryService summaryService;
    private final ExcelExportService excel;
    private final AuditService audit;

    public SummaryController(SummaryService summaryService, ExcelExportService excel, AuditService audit) {
        this.summaryService = summaryService;
        this.excel = excel;
        this.audit = audit;
    }

    private void assertNotStation(User user) {
        if (user.isStation()) {
            throw new ApiException(403, "车站账号无权访问全段汇总报表");
        }
    }

    /** 已保存的手工汇总记录列表 */
    @GetMapping
    public R list(@RequestParam(required = false) String from,
                  @RequestParam(required = false) String to,
                  @RequestParam(required = false) String shift,
                  @SessionAttribute("user") User user) {
        assertNotStation(user);
        return R.ok(summaryService.list(from, to, shift));
    }

    /** 汇总视图：手工汇总优先，否则按各站数据自动汇总；同时返回数据来源车站 */
    @GetMapping("/view")
    public R view(@RequestParam String date,
                  @RequestParam String shift,
                  @SessionAttribute("user") User user) {
        assertNotStation(user);
        return R.ok(summaryService.view(date, shift, user));
    }

    /** 车站报表变更（用于“数据已更新”提示） */
    @GetMapping("/changes")
    public R changes(@RequestParam String date,
                     @RequestParam String shift,
                     @RequestParam(required = false) String since,
                     @SessionAttribute("user") User user) {
        assertNotStation(user);
        return R.ok(summaryService.changes(date, shift, since));
    }

    /** 汇总查询（区间，按日期+班次聚合，含数据来源） */
    @GetMapping("/query")
    public R query(@RequestParam(required = false) String from,
                   @RequestParam(required = false) String to,
                   @RequestParam(required = false) String shift,
                   @SessionAttribute("user") User user) {
        assertNotStation(user);
        return R.ok(summaryService.query(from, to, shift));
    }

    /** 汇总导出（Excel，按班次分 sheet） */
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String from,
                       @RequestParam(required = false) String to,
                       @RequestParam(required = false) String shift,
                       @SessionAttribute("user") User user,
                       HttpServletResponse response) throws Exception {
        assertNotStation(user);
        List<Map<String, Object>> rows = summaryService.query(from, to, shift);
        List<Map<String, Object>> forExcel = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("stationName", "全段汇总");
            m.put("reportDate", r.get("reportDate"));
            m.put("shift", r.get("shift"));
            m.put("data", r.get("data"));
            // 与汇总查询列表一致：自动汇总时也显示最近一次车站上报的修改人/时间
            m.put("updateBy", r.get("updateBy"));
            m.put("updateTime", r.get("updateTime"));
            forExcel.add(m);
        }
        audit.log(user, "SUMMARY_EXPORT", "导出全段汇总报表 " + (from == null ? "" : from)
                + "~" + (to == null ? "" : to) + (shift == null ? "" : " " + shift));
        byte[] bytes = excel.buildReportsWorkbook(forExcel, false);
        String name = "全段汇总报表_" + (from == null ? "" : from) + "_" + (to == null ? "" : to)
                + (shift == null || shift.isEmpty() ? "" : "_" + shift) + ".xlsx";
        WebIO.responseXlsx(response, bytes, name);
    }

    /** 保存手工汇总 */
    @PostMapping
    public R save(@RequestBody Map<String, Object> body,
                  @SessionAttribute("user") User user) {
        String date = body.get("reportDate") == null ? null : String.valueOf(body.get("reportDate"));
        String shift = body.get("shift") == null ? null : String.valueOf(body.get("shift"));
        @SuppressWarnings("unchecked")
        Map<String, Object> data = body.get("data") instanceof Map
                ? (Map<String, Object>) body.get("data") : null;
        return R.ok(summaryService.save(date, shift, data, user));
    }
}
