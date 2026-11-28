package com.novio.fd.fakebank;

import java.math.BigDecimal;

public record FakeBankCreateRequest(
        String transactionRef,
        String customerRef,
        String sourceAccount,
        BigDecimal amount,
        Integer tenureMonths
) {
}
