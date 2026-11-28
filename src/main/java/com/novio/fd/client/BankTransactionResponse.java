package com.novio.fd.client;

public record BankTransactionResponse(
        String transactionRef,
        String status,
        String fdAccountNumber,
        String reason
) {
}
