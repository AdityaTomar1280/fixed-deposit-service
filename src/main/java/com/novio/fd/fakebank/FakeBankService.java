package com.novio.fd.fakebank;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class FakeBankService {

    private static final BigDecimal AMOUNT_INSUFFICIENT_FUNDS = BigDecimal.valueOf(13);
    private static final BigDecimal AMOUNT_BANK_DOWN = BigDecimal.valueOf(500);
    private static final BigDecimal AMOUNT_SLOW_SUCCESS = BigDecimal.valueOf(999);
    private static final long SLOW_DELAY_MS = 5_000L;

    private final ConcurrentHashMap<String, FakeBankTransactionResponse> transactions = new ConcurrentHashMap<>();
    private final AtomicLong accountSequence = new AtomicLong(9000001000L);

    public CreateOutcome createFd(FakeBankCreateRequest request) {
        String ref = request.transactionRef();

        if (transactions.containsKey(ref)) {
            return CreateOutcome.duplicate();
        }

        if (isAmountEqual(request.amount(), AMOUNT_BANK_DOWN)) {
            return CreateOutcome.unavailable();
        }

        FakeBankTransactionResponse response;
        if (isAmountEqual(request.amount(), AMOUNT_INSUFFICIENT_FUNDS)) {
            response = FakeBankTransactionResponse.failed(ref, "INSUFFICIENT_FUNDS");
        } else {
            String fdAccountNumber = "FD" + accountSequence.incrementAndGet();
            response = FakeBankTransactionResponse.success(ref, fdAccountNumber);
        }

        FakeBankTransactionResponse existing = transactions.putIfAbsent(ref, response);
        if (existing != null) {
            return CreateOutcome.duplicate();
        }

        if (isAmountEqual(request.amount(), AMOUNT_SLOW_SUCCESS)) {
            sleepSlowResponse();
        }

        return CreateOutcome.recorded(response);
    }

    public Optional<FakeBankTransactionResponse> getTransaction(String transactionRef) {
        return Optional.ofNullable(transactions.get(transactionRef));
    }

    public void reset() {
        transactions.clear();
        accountSequence.set(9000001000L);
    }

    private boolean isAmountEqual(BigDecimal actual, BigDecimal target) {
        return actual != null && actual.compareTo(target) == 0;
    }

    private void sleepSlowResponse() {
        try {
            Thread.sleep(SLOW_DELAY_MS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    public record CreateOutcome(OutcomeType type, FakeBankTransactionResponse response) {
        public enum OutcomeType {
            RECORDED, DUPLICATE, UNAVAILABLE
        }

        public static CreateOutcome recorded(FakeBankTransactionResponse response) {
            return new CreateOutcome(OutcomeType.RECORDED, response);
        }

        public static CreateOutcome duplicate() {
            return new CreateOutcome(OutcomeType.DUPLICATE, null);
        }

        public static CreateOutcome unavailable() {
            return new CreateOutcome(OutcomeType.UNAVAILABLE, null);
        }
    }
}
