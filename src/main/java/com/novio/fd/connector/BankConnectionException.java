package com.novio.fd.connector;

public class BankConnectionException extends RuntimeException {

    public BankConnectionException(String message, Throwable cause) {
        super(message, cause);
    }
}
