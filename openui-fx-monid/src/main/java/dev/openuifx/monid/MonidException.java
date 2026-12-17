package dev.openuifx.monid;

/**
 * Error raised when a Monid tool invocation fails, is rate-limited, exceeds its cost cap,
 * times out, or receives invalid arguments. Messages never include API credentials.
 */
public final class MonidException extends RuntimeException {
    private final int httpStatus;
    private final String errorCode;

    public MonidException(int httpStatus, String errorCode, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    public MonidException(int httpStatus, String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    /** HTTP status from Monid or the upstream provider, or {@code 0} for client-side/transport failures. */
    public int httpStatus() {
        return httpStatus;
    }

    /** Machine-readable category such as {@code RATE_LIMITED}, {@code COST_LIMIT}, {@code NOT_FOUND}, or {@code TIMEOUT}. */
    public String errorCode() {
        return errorCode;
    }
}
