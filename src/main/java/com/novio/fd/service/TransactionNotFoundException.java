package com.novio.fd.service;

public class TransactionNotFoundException extends RuntimeException {

    private final String transactionRef;

    public TransactionNotFoundException(String transactionRef) {
        super("Transaction not found");
        this.transactionRef = transactionRef;
    }

    public String getTransactionRef() {
        return transactionRef;
    }
}
