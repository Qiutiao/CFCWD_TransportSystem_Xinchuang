package com.cwd.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 每天 06:00 / 18:00 自动保存一份全段汇总报表：
 * - 18:00 保存当日白班（DAY）汇总
 * - 06:00 保存前一日夜班（NIGHT）汇总（夜班归属开始日）
 * 数据取自各站实时汇总，写入 report_summary（同一日期+班次覆盖为一份）。
 */
@Component
public class SummaryAutoSaveJob {

    private static final Logger log = LoggerFactory.getLogger(SummaryAutoSaveJob.class);

    private final SummaryService summaryService;

    public SummaryAutoSaveJob(SummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @Scheduled(cron = "0 0 6,18 * * ?")
    public void run() {
        LocalDateTime now = LocalDateTime.now();
        LocalDate date;
        String shift;
        if (now.getHour() == 6) {
            date = now.toLocalDate().minusDays(1);
            shift = "NIGHT";
        } else {
            date = now.toLocalDate();
            shift = "DAY";
        }
        try {
            Map<String, Object> r = summaryService.autoSave(date, shift);
            log.info("汇总自动保存 {} {}：{}", date, shift, r);
        } catch (Exception e) {
            log.error("汇总自动保存失败：{} {}", date, shift, e);
        }
    }
}
