package com.novio.fd.client;

public record BankCreateOutcome(boolean duplicate, BankTransactionResponse response) {

    public static BankCreateOutcome completed(BankTransactionResponse response) {
        return new BankCreateOutcome(false, response);
    }

    public static BankCreateOutcome duplicateTransaction() {
        return new BankCreateOutcome(true, null);
    }
}
