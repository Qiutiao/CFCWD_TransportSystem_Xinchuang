package com.cwd.util;

import javax.servlet.http.HttpServletResponse;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * 文件下载响应工具
 */
public final class WebIO {

    private WebIO() {
    }

    public static String encodeFilename(String s) throws UnsupportedEncodingException {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    public static void responseFile(HttpServletResponse response, byte[] bytes, String contentType,
                                    String filename, boolean inline) throws Exception {
        response.setContentType(contentType);
        response.setHeader("Content-Disposition", (inline ? "inline" : "attachment")
                + "; filename*=UTF-8''" + encodeFilename(filename));
        response.setContentLength(bytes.length);
        response.getOutputStream().write(bytes);
    }

    public static void responseXlsx(HttpServletResponse response, byte[] bytes, String filename)
            throws Exception {
        responseFile(response, bytes,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", filename, false);
    }
}
