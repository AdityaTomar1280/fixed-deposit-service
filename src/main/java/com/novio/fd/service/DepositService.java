package com.novio.fd.service;

import com.novio.fd.client.BankCreateFdRequest;
import com.novio.fd.client.BankCreateOutcome;
import com.novio.fd.client.BankTransactionResponse;
import com.novio.fd.connector.BankConnectionException;
import com.novio.fd.connector.BankConnector;
import com.novio.fd.connector.BankTimeoutException;
import com.novio.fd.connector.BankUnavailableException;
import com.novio.fd.model.CreateDepositRequest;
import com.novio.fd.model.DepositResponse;
import com.novio.fd.model.DepositStatus;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class DepositService {

    private static final String BANK_UNAVAILABLE_MESSAGE = "Bank system is unavailable";

    private final DepositRequestValidator validator;
    private final TransactionRefGenerator transactionRefGenerator;
    private final AccountMasker accountMasker;
    private final BankConnector bankConnector;

    public DepositService(
            DepositRequestValidator validator,
            TransactionRefGenerator transactionRefGenerator,
            AccountMasker accountMasker,
            BankConnector bankConnector
    ) {
        this.validator = validator;
        this.transactionRefGenerator = transactionRefGenerator;
        this.accountMasker = accountMasker;
        this.bankConnector = bankConnector;
    }

    public DepositResult createDeposit(String clientId, String idempotencyKey, CreateDepositRequest request) {
        validator.validate(clientId, idempotencyKey, request);

        String transactionRef = transactionRefGenerator.generate(clientId, idempotencyKey);
        String maskedAccount = accountMasker.mask(request.sourceAccount());

        Optional<BankTransactionResponse> existing = lookupStatusSafely(transactionRef);
        if (existing.isPresent()) {
            return new DepositResult(HttpStatus.OK, mapBankResponse(existing.get(), maskedAccount));
        }

        BankCreateFdRequest bankRequest = new BankCreateFdRequest(
                transactionRef,
                request.customerRef(),
                request.sourceAccount(),
                request.amount(),
                request.tenureMonths()
        );

        try {
            BankCreateOutcome outcome = bankConnector.createFd(bankRequest);
            if (outcome.duplicate()) {
                return handleConcurrentDuplicate(transactionRef, maskedAccount);
            }
            return new DepositResult(HttpStatus.OK, mapBankResponse(outcome.response(), maskedAccount));
        } catch (BankTimeoutException ex) {
            DepositResponse pending = new DepositResponse(
                    transactionRef,
                    DepositStatus.PENDING,
                    null,
                    null,
                    maskedAccount
            );
            return new DepositResult(HttpStatus.ACCEPTED, pending);
        } catch (BankUnavailableException | BankConnectionException ex) {
            throw new BankProcessingException(transactionRef, BANK_UNAVAILABLE_MESSAGE);
        }
    }

    public DepositResponse getDepositStatus(String transactionRef) {
        Optional<BankTransactionResponse> existing = lookupStatusSafely(transactionRef);
        BankTransactionResponse tx = existing.orElseThrow(() -> new TransactionNotFoundException(transactionRef));
        return mapBankResponse(tx, null);
    }

    private Optional<BankTransactionResponse> lookupStatusSafely(String transactionRef) {
        try {
            return bankConnector.getTransactionStatus(transactionRef);
        } catch (BankTimeoutException | BankUnavailableException | BankConnectionException ex) {
            throw new BankProcessingException(transactionRef, BANK_UNAVAILABLE_MESSAGE);
        }
    }

    private DepositResult handleConcurrentDuplicate(String transactionRef, String maskedAccount) {
        try {
            Optional<BankTransactionResponse> resolved = bankConnector.getTransactionStatus(transactionRef);
            if (resolved.isPresent()) {
                return new DepositResult(HttpStatus.OK, mapBankResponse(resolved.get(), maskedAccount));
            }
        } catch (BankTimeoutException | BankUnavailableException | BankConnectionException ignored) {
            // Fall through to PENDING so the caller can poll status safely.
        }
        DepositResponse pending = new DepositResponse(
                transactionRef,
                DepositStatus.PENDING,
                null,
                null,
                maskedAccount
        );
        return new DepositResult(HttpStatus.ACCEPTED, pending);
    }

    private DepositResponse mapBankResponse(BankTransactionResponse tx, String maskedSourceAccount) {
        DepositStatus status = "SUCCESS".equalsIgnoreCase(tx.status())
                ? DepositStatus.SUCCESS
                : DepositStatus.FAILED;
        String fdAccountNumber = status == DepositStatus.SUCCESS ? tx.fdAccountNumber() : null;
        String reasonCode = status == DepositStatus.FAILED ? tx.reason() : null;
        return new DepositResponse(tx.transactionRef(), status, fdAccountNumber, reasonCode, maskedSourceAccount);
    }

    public record DepositResult(HttpStatus httpStatus, DepositResponse response) {
    }
}
