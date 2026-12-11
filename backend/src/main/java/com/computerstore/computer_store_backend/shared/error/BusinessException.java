package com.computerstore.computer_store_backend.shared.error;

import java.util.List;
import java.util.Objects;

/** Only pass developer-controlled, public-safe detail; never raw exception messages or input. */
public final class BusinessException extends RuntimeException {
    private final ErrorCode code;
    private final List<FieldErrorDetail> fieldErrors;

    public BusinessException(ErrorCode code, String publicDetail) {
        this(code, publicDetail, List.of());
    }

    public BusinessException(ErrorCode code, String publicDetail, List<FieldErrorDetail> fieldErrors) {
        super(Objects.requireNonNull(publicDetail, "publicDetail"));
        this.code = Objects.requireNonNull(code, "code");
        this.fieldErrors = List.copyOf(fieldErrors);
        if (code == ErrorCode.INTERNAL_ERROR) {
            throw new IllegalArgumentException("Internal failures are not business exceptions.");
        }
        if (publicDetail.isBlank()) {
            throw new IllegalArgumentException("Public detail must not be blank.");
        }
    }

    public ErrorCode code() { return code; }
    public String publicDetail() { return getMessage(); }
    public List<FieldErrorDetail> fieldErrors() { return fieldErrors; }
}
