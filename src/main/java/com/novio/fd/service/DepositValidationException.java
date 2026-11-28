package com.novio.fd.service;

import com.novio.fd.model.FieldErrorDetail;

import java.util.List;

public class DepositValidationException extends RuntimeException {

    private final String transactionRef;
    private final List<FieldErrorDetail> errors;

    public DepositValidationException(String transactionRef, List<FieldErrorDetail> errors) {
        super("Request validation failed");
        this.transactionRef = transactionRef;
        this.errors = List.copyOf(errors);
    }

    public String getTransactionRef() {
        return transactionRef;
    }

    public List<FieldErrorDetail> getErrors() {
        return errors;
    }
}
