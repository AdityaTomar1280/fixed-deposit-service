package com.novio.fd.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

@ConfigurationProperties(prefix = "deposit.validation")
public record DepositValidationProperties(BigDecimal minAmount) {
}
