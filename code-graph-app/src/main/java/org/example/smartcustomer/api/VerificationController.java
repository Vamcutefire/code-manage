package org.example.smartcustomer.api;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.example.smartcustomer.service.L1VerificationService;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

/**
 * 文档验证接口。
 *
 *  - POST /api/verify/l1    L1 静态引用验证
 *  - GET  /api/verify/stats 验证服务符号表统计
 */
@Slf4j
@RestController
@RequestMapping("/api/verify")
public class VerificationController {

    private final L1VerificationService l1Service;

    public VerificationController(L1VerificationService l1Service) {
        this.l1Service = l1Service;
    }

    @Data
    public static class VerifyRequest {
        /** 待验证的文字内容（文档/Jira描述/操作手册） */
        private String text;
    }

    /**
     * L1 静态引用验证。
     * 自动提取文字中的 API路由/配置项/类名/方法名/表名/文件路径，
     * 逐项验证是否在代码库中存在。
     */
    @PostMapping("/l1")
    public L1VerificationService.VerificationReport verifyL1(@RequestBody VerifyRequest req) {
        log.info("L1 验证请求, 文本长度: {}", req.getText() == null ? 0 : req.getText().length());
        return l1Service.verify(req.getText());
    }

    /**
     * 验证服务符号表统计。
     */
    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return l1Service.getStats();
    }
}
