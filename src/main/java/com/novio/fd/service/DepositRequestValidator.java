package com.novio.fd.service;

import com.novio.fd.config.DepositValidationProperties;
import com.novio.fd.model.CreateDepositRequest;
import com.novio.fd.model.FieldErrorDetail;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class DepositRequestValidator {

    private static final Pattern ACCOUNT_PATTERN = Pattern.compile("^\\d{9,18}$");
    private static final int MIN_TENURE_MONTHS = 6;
    private static final int MAX_TENURE_MONTHS = 60;

    private final DepositValidationProperties validationProperties;
    private final TransactionRefGenerator transactionRefGenerator;

    public DepositRequestValidator(
            DepositValidationProperties validationProperties,
            TransactionRefGenerator transactionRefGenerator
    ) {
        this.validationProperties = validationProperties;
        this.transactionRefGenerator = transactionRefGenerator;
    }

    public void validate(String clientId, String idempotencyKey, CreateDepositRequest request) {
        List<FieldErrorDetail> errors = new ArrayList<>();

        if (isBlank(idempotencyKey)) {
            errors.add(new FieldErrorDetail("Idempotency-Key", "Header Idempotency-Key is required"));
        }
        if (isBlank(clientId)) {
            errors.add(new FieldErrorDetail("X-Client-Id", "Header X-Client-Id is required"));
        }

        if (request == null) {
            errors.add(new FieldErrorDetail("request", "Request body is required"));
        } else {
            validateBody(request, errors);
        }

        if (!errors.isEmpty()) {
            String ref = (!isBlank(clientId) && !isBlank(idempotencyKey))
                    ? transactionRefGenerator.generate(clientId, idempotencyKey)
                    : null;
            throw new DepositValidationException(ref, errors);
        }
    }

    private void validateBody(CreateDepositRequest request, List<FieldErrorDetail> errors) {
        if (isBlank(request.customerRef())) {
            errors.add(new FieldErrorDetail("customerRef", "customerRef is required"));
        }

        if (isBlank(request.sourceAccount()) || !ACCOUNT_PATTERN.matcher(request.sourceAccount()).matches()) {
            errors.add(new FieldErrorDetail("sourceAccount", "sourceAccount must be 9 to 18 digits"));
        }

        BigDecimal minAmount = validationProperties.minAmount();
        if (request.amount() == null) {
            errors.add(new FieldErrorDetail("amount", "amount is required"));
        } else if (!isWholeNumber(request.amount()) || request.amount().compareTo(minAmount) < 0) {
            errors.add(new FieldErrorDetail("amount", "amount must be a whole number of at least " + minAmount));
        }

        if (request.tenureMonths() == null
                || request.tenureMonths() < MIN_TENURE_MONTHS
                || request.tenureMonths() > MAX_TENURE_MONTHS) {
            errors.add(new FieldErrorDetail(
                    "tenureMonths",
                    "tenureMonths must be between " + MIN_TENURE_MONTHS + " and " + MAX_TENURE_MONTHS));
        }
    }

    private boolean isWholeNumber(BigDecimal value) {
        return value.stripTrailingZeros().scale() <= 0;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
