package com.novio.fd.connector;

import com.novio.fd.client.BankCreateFdRequest;
import com.novio.fd.client.BankCreateOutcome;
import com.novio.fd.client.BankHttpClient;
import com.novio.fd.client.BankTransactionResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Component
public class BankConnector {

    private static final String CIRCUIT_BREAKER_NAME = "bankApi";
    private static final String STATUS_RETRY_NAME = "bankStatusRead";

    private final BankHttpClient bankHttpClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry statusReadRetry;

    public BankConnector(
            BankHttpClient bankHttpClient,
            CircuitBreakerRegistry circuitBreakerRegistry,
            RetryRegistry retryRegistry
    ) {
        this.bankHttpClient = bankHttpClient;
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER_NAME);
        this.statusReadRetry = retryRegistry.retry(STATUS_RETRY_NAME);
    }

    public Optional<BankTransactionResponse> getTransactionStatus(String transactionRef) {
        if (!circuitBreaker.tryAcquirePermission()) {
            throw new BankUnavailableException("Bank circuit breaker is open");
        }
        long startNanos = System.nanoTime();
        try {
            Supplier<Optional<BankTransactionResponse>> retryableRead =
                    Retry.decorateSupplier(statusReadRetry, () -> bankHttpClient.getTransactionStatus(transactionRef));
            Optional<BankTransactionResponse> result = retryableRead.get();
            long elapsedNanos = System.nanoTime() - startNanos;
            if (result.isPresent()) {
                circuitBreaker.onSuccess(elapsedNanos, TimeUnit.NANOSECONDS);
            } else {
                // 404 NOT_FOUND is a valid non-existence signal, not a bank health failure or recovery.
                circuitBreaker.releasePermission();
            }
            return result;
        } catch (RuntimeException ex) {
            long elapsedNanos = System.nanoTime() - startNanos;
            circuitBreaker.onError(elapsedNanos, TimeUnit.NANOSECONDS, ex);
            throw ex;
        }
    }

    public BankCreateOutcome createFd(BankCreateFdRequest request) {
        if (!circuitBreaker.tryAcquirePermission()) {
            throw new BankUnavailableException("Bank circuit breaker is open");
        }
        long startNanos = System.nanoTime();
        try {
            // Never retry createFd automatically because it moves money.
            BankCreateOutcome outcome = bankHttpClient.createFd(request);
            long elapsedNanos = System.nanoTime() - startNanos;
            circuitBreaker.onSuccess(elapsedNanos, TimeUnit.NANOSECONDS);
            return outcome;
        } catch (RuntimeException ex) {
            long elapsedNanos = System.nanoTime() - startNanos;
            circuitBreaker.onError(elapsedNanos, TimeUnit.NANOSECONDS, ex);
            throw ex;
        }
    }
}
