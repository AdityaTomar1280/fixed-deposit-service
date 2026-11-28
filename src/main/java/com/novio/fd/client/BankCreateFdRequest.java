package com.novio.fd.client;

import java.math.BigDecimal;

public record BankCreateFdRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        BigDecimal amount,
        Integer tenureMonths
) {
}
