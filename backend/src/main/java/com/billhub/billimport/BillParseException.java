package com.billhub.billimport;

/**
 * 账单文件层面的解析失败（整份文件不可用），由全局异常处理映射为 422 + code。
 */
public class BillParseException extends RuntimeException {

    private final String code;

    public BillParseException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
