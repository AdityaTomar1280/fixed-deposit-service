package com.novio.fd.service;

import com.novio.fd.config.DepositValidationProperties;
import com.novio.fd.model.CreateDepositRequest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DepositUnitTests {

    private final TransactionRefGenerator refGenerator = new TransactionRefGenerator();
    private final AccountMasker accountMasker = new AccountMasker();
    private final DepositRequestValidator validator = new DepositRequestValidator(
            new DepositValidationProperties(BigDecimal.TEN),
            refGenerator
    );

    @Test
    void transactionRefIsDeterministicAnd20Chars() {
        String ref1 = refGenerator.generate("novio", "key-123");
        String ref2 = refGenerator.generate("novio", "key-123");
        String refOtherKey = refGenerator.generate("novio", "key-456");
        String refOtherClient = refGenerator.generate("other", "key-123");

        assertThat(ref1).hasSize(20).startsWith("FD").isEqualTo(ref2);
        assertThat(ref1).isNotEqualTo(refOtherKey);
        assertThat(ref1).isNotEqualTo(refOtherClient);
    }

    @Test
    void accountMaskerMasksAllExceptLastFourDigits() {
        assertThat(accountMasker.mask("501234567890")).isEqualTo("XXXXXXXX7890");
        assertThat(accountMasker.mask("123456789")).isEqualTo("XXXXX6789");
        assertThat(accountMasker.mask(null)).isNull();
    }

    @Test
    void validatorReturnsOneErrorPerInvalidField() {
        CreateDepositRequest invalid = new CreateDepositRequest(
                "",
                "123",
                new BigDecimal("10.50"),
                3
        );

        assertThatThrownBy(() -> validator.validate("novio", "key-1", invalid))
                .isInstanceOf(DepositValidationException.class)
                .satisfies(ex -> {
                    DepositValidationException validationEx = (DepositValidationException) ex;
                    assertThat(validationEx.getErrors()).hasSize(4);
                    assertThat(validationEx.getErrors())
                            .extracting("field")
                            .containsExactlyInAnyOrder("customerRef", "sourceAccount", "amount", "tenureMonths");
                    assertThat(validationEx.getTransactionRef()).isNotNull().hasSize(20);
                });
    }

    @Test
    void validatorRejectsAmountBelowConfiguredMinimum() {
        CreateDepositRequest belowMin = new CreateDepositRequest(
                "CUST-1",
                "501234567890",
                BigDecimal.valueOf(9),
                12
        );

        assertThatThrownBy(() -> validator.validate("novio", "key-2", belowMin))
                .isInstanceOf(DepositValidationException.class)
                .satisfies(ex -> {
                    DepositValidationException validationEx = (DepositValidationException) ex;
                    assertThat(validationEx.getErrors()).hasSize(1);
                    assertThat(validationEx.getErrors().get(0).field()).isEqualTo("amount");
                });
    }
}
