package com.cwd.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每日 02:30 自动归档
 */
@Component
public class ArchiveJob {

    private static final Logger log = LoggerFactory.getLogger(ArchiveJob.class);

    private final ArchiveService archiveService;

    public ArchiveJob(ArchiveService archiveService) {
        this.archiveService = archiveService;
    }

    @Scheduled(cron = "0 30 2 * * ?")
    public void run() {
        try {
            int moved = archiveService.runArchive();
            log.info("自动归档完成，迁移 {} 条报表", moved);
        } catch (Exception e) {
            log.error("自动归档失败", e);
        }
    }
}
