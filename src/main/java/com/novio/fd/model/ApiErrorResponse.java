package com.novio.fd.model;

import java.util.List;

public record ApiErrorResponse(
        String reasonCode,
        String message,
        RejectType rejectType,
        String transactionRef,
        List<FieldErrorDetail> errors
) {
}
