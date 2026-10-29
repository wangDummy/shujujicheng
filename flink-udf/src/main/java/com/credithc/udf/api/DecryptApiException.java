package com.credithc.udf.api;

/** 解密 API 调用异常。 */
public class DecryptApiException extends Exception {

    private static final long serialVersionUID = 1L;

    private final boolean retryable;

    public DecryptApiException(String message) {
        this(message, true, null);
    }

    public DecryptApiException(String message, boolean retryable) {
        this(message, retryable, null);
    }

    public DecryptApiException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
