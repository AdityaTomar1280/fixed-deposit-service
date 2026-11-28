package com.novio.fd.fakebank;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record FakeBankTransactionResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason
) {
    public static FakeBankTransactionResponse success(String transactionRef, String fdAccountNumber) {
        return new FakeBankTransactionResponse(transactionRef, "SUCCESS", fdAccountNumber, null);
    }

    public static FakeBankTransactionResponse failed(String transactionRef, String reason) {
        return new FakeBankTransactionResponse(transactionRef, "FAILED", null, reason);
    }
}
