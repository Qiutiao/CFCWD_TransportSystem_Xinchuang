package com.cwd.command;

import com.cwd.common.ApiException;
import com.cwd.common.R;
import com.cwd.common.User;
import com.cwd.report.ExcelExportService;
import com.cwd.service.AuditService;
import com.cwd.util.WebIO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.SessionAttribute;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 命令签收接口
 */
@RestController
@RequestMapping("/api/commands")
public class CommandController {

    private static final String CT_DOC = "application/msword";
    private static final String CT_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String CT_XLS = "application/vnd.ms-excel";
    private static final String CT_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String CT_PDF = "application/pdf";

    private final CommandService commandService;
    private final ExcelExportService excel;
    private final AuditService audit;

    public CommandController(CommandService commandService, ExcelExportService excel, AuditService audit) {
        this.commandService = commandService;
        this.excel = excel;
        this.audit = audit;
    }

    /** 上传命令（调度/管理员），stationIds 为下发车站 id 逗号串；files 支持多个附件、任意格式 */
    @PostMapping
    public R upload(@RequestParam String title,
                    @RequestParam(required = false) String docNo,
                    @RequestParam(required = false) String sourceUnit,
                    @RequestParam(required = false) String cmdDate,
                    @RequestParam(required = false) String remark,
                    @RequestParam("stationIds") String stationIds,
                    @RequestParam(value = "files", required = false) List<MultipartFile> files,
                    @RequestParam(value = "file", required = false) MultipartFile[] legacyFiles,
                    @SessionAttribute("user") User user) {
        if (!user.isDispatch() && !user.isAdmin()) {
            throw new ApiException(403, "仅调度或段管理员可上传命令");
        }
        List<Long> targets = new ArrayList<>();
        for (String s : stationIds.split(",")) {
            if (!s.trim().isEmpty()) {
                try {
                    targets.add(Long.parseLong(s.trim()));
                } catch (NumberFormatException e) {
                    throw new ApiException("下发车站参数不合法");
                }
            }
        }
        List<MultipartFile> all = new ArrayList<>();
        if (files != null) {
            all.addAll(files);
        }
        if (legacyFiles != null) {
            for (MultipartFile f : legacyFiles) {
                if (f != null) {
                    all.add(f);
                }
            }
        }
        return R.ok(commandService.upload(title, docNo, sourceUnit, cmdDate, remark, all, targets, user));
    }

    /** 命令列表（车站含本人签收状态；mine=unsigned 仅待签，用于弹窗与红点） */
    @GetMapping
    public R list(@RequestParam(required = false) String from,
                  @RequestParam(required = false) String to,
                  @RequestParam(required = false) String keyword,
                  @RequestParam(required = false) String mine,
                  @SessionAttribute("user") User user) {
        return R.ok(commandService.list(from, to, keyword, mine, user));
    }

    @GetMapping("/{id}")
    public R detail(@PathVariable long id, @SessionAttribute("user") User user) {
        return R.ok(commandService.detail(id, user));
    }

    /** 签收清单（督办，调度/管理员） */
    @GetMapping("/{id}/receipts")
    public R receipts(@PathVariable long id, @SessionAttribute("user") User user) {
        return R.ok(commandService.receipts(id, user));
    }

    /** 车站签收（签收人由用户手工填写） */
    @PostMapping("/{id}/sign")
    public R sign(@PathVariable long id, @RequestBody Map<String, String> body,
                  @SessionAttribute("user") User user) {
        return R.ok(commandService.sign(id, body.get("signUser"), user));
    }

    /** 附件下载（兼容旧接口，取第一个附件）；inline=true 时浏览器内打开 */
    @GetMapping("/{id}/file")
    public void file(@PathVariable long id,
                     @RequestParam(defaultValue = "false") boolean inline,
                     @SessionAttribute("user") User user,
                     HttpServletResponse response) throws Exception {
        commandService.assertCanAccess(id, user);
        File f = commandService.loadFirstFile(id);
        writeFile(response, f, commandService.firstFileName(id), inline);
    }

    /** 指定附件下载（支持一条命令多个附件、任意格式） */
    @GetMapping("/{id}/files/{fileId}")
    public void oneFile(@PathVariable long id,
                        @PathVariable long fileId,
                        @RequestParam(defaultValue = "false") boolean inline,
                        @SessionAttribute("user") User user,
                        HttpServletResponse response) throws Exception {
        commandService.assertCanAccess(id, user);
        File f = commandService.loadFile(id, fileId);
        writeFile(response, f, commandService.fileName(id, fileId), inline);
    }

    private void writeFile(HttpServletResponse response, File f, String name, boolean inline) throws Exception {
        String ext = name.lastIndexOf('.') < 0 ? "" : name.substring(name.lastIndexOf('.') + 1).toLowerCase();
        String ct;
        switch (ext) {
            case "pdf":
                ct = CT_PDF;
                break;
            case "doc":
                ct = CT_DOC;
                break;
            case "docx":
                ct = CT_DOCX;
                break;
            case "xls":
                ct = CT_XLS;
                break;
            case "xlsx":
                ct = CT_XLSX;
                break;
            case "png":
                ct = "image/png";
                break;
            case "jpg":
            case "jpeg":
                ct = "image/jpeg";
                break;
            case "gif":
                ct = "image/gif";
                break;
            case "txt":
                ct = "text/plain;charset=UTF-8";
                break;
            default:
                // odf / zip / rar / 7z 等一律按二进制下载，避免浏览器误解析
                ct = "application/octet-stream";
        }
        // 仅 pdf / 图片 允许内联预览，其余强制下载
        boolean canInline = inline && ("application/pdf".equals(ct) || ct.startsWith("image/"));
        WebIO.responseFile(response, Files.readAllBytes(f.toPath()), ct, name, canInline);
    }

    /** 签收情况导出 Excel（调度/管理员） */
    @GetMapping("/{id}/receipts/export")
    public void receiptsExport(@PathVariable long id,
                               @SessionAttribute("user") User user,
                               HttpServletResponse response) throws Exception {
        if (!user.isDispatch() && !user.isAdmin()) {
            throw new ApiException(403, "仅调度或段管理员可导出签收情况");
        }
        Map<String, Object> cmd = commandService.detail(id, user);
        List<Map<String, Object>> receipts = commandService.receipts(id, user);
        audit.log(user, "EXPORT", "导出命令【" + cmd.get("title") + "】签收情况");
        byte[] bytes = excel.buildReceiptsWorkbook(cmd, receipts);
        WebIO.responseXlsx(response, bytes, "签收情况_" + cmd.get("title") + ".xlsx");
    }
}
