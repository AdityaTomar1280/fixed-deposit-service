package com.novio.fd.connector;

public class BankTimeoutException extends RuntimeException {

    public BankTimeoutException(String message, Throwable cause) {
        super(message, cause);
    }
}
