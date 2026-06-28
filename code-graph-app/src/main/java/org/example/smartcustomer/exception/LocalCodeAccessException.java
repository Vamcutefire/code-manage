package org.example.smartcustomer.exception;

public class LocalCodeAccessException extends BusinessException {

    public LocalCodeAccessException(String message) {
        super(message, "LOCAL_CODE_001");
    }

    public LocalCodeAccessException(String filePath, String reason) {
        super("代码文件 " + filePath + " 访问失败: " + reason, "LOCAL_CODE_001");
    }
}