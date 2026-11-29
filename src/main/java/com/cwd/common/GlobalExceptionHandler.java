package com.cwd.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<R> handleApi(ApiException e) {
        return ResponseEntity.status(e.getStatus()).body(R.fail(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<R> handleUploadSize(MaxUploadSizeExceededException e) {
        return ResponseEntity.status(400).body(R.fail("附件大小超出限制（最大 60MB）"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<R> handleOther(Exception e) {
        log.error("未处理异常", e);
        return ResponseEntity.status(500).body(R.fail("系统异常，请联系管理员（详见服务端日志）"));
    }
}
