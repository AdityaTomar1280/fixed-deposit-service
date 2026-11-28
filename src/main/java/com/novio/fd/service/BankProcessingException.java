package com.novio.fd.service;

public class BankProcessingException extends RuntimeException {

    private final String transactionRef;

    public BankProcessingException(String transactionRef, String message) {
        super(message);
        this.transactionRef = transactionRef;
    }

    public String getTransactionRef() {
        return transactionRef;
    }
}
