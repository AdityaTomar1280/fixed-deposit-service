package com.novio.fd.model;

public record DepositResponse(
        String transactionRef,
        DepositStatus status,
        String fdAccountNumber,
        String reasonCode,
        String maskedSourceAccount
) {
}
