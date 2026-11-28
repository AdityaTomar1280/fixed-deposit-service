package com.novio.fd.service;

import org.springframework.stereotype.Component;

@Component
public class AccountMasker {

    private static final int VISIBLE_DIGITS = 4;

    public String mask(String sourceAccount) {
        if (sourceAccount == null || sourceAccount.isEmpty()) {
            return null;
        }
        if (sourceAccount.length() <= VISIBLE_DIGITS) {
            return "X".repeat(sourceAccount.length());
        }
        int maskedLength = sourceAccount.length() - VISIBLE_DIGITS;
        return "X".repeat(maskedLength) + sourceAccount.substring(maskedLength);
    }
}
