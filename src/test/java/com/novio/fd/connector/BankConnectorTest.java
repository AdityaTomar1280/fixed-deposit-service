package com.novio.fd.connector;

import com.novio.fd.client.BankCreateFdRequest;
import com.novio.fd.client.BankCreateOutcome;
import com.novio.fd.client.BankHttpClient;
import com.novio.fd.client.BankTransactionResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class BankConnectorTest {

    private BankHttpClient bankHttpClient;
    private CircuitBreaker circuitBreaker;
    private BankConnector bankConnector;

    @BeforeEach
    void setUp() {
        bankHttpClient = mock(BankHttpClient.class);

        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(5)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(100)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(1)
                .build();
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(cbConfig);
        circuitBreaker = cbRegistry.circuitBreaker("bankApi");

        RetryConfig retryConfig = RetryConfig.custom()
                .maxAttempts(2)
                .waitDuration(Duration.ofMillis(10))
                .retryExceptions(BankConnectionException.class)
                .build();
        RetryRegistry retryRegistry = RetryRegistry.of(retryConfig);

        bankConnector = new BankConnector(bankHttpClient, cbRegistry, retryRegistry);
    }

    @Test
    void statusReadIsRetriedOnceOnConnectionFailure() {
        BankTransactionResponse expected = new BankTransactionResponse("FD123456789012345678", "SUCCESS", "FD9000001001", null);
        when(bankHttpClient.getTransactionStatus("FD123456789012345678"))
                .thenThrow(new BankConnectionException("Connection refused", new ConnectException("refused")))
                .thenReturn(Optional.of(expected));

        Optional<BankTransactionResponse> result = bankConnector.getTransactionStatus("FD123456789012345678");

        assertThat(result).contains(expected);
        verify(bankHttpClient, times(2)).getTransactionStatus("FD123456789012345678");
    }

    @Test
    void createFdIsNeverRetriedEvenOnConnectionFailureOrTimeout() {
        BankCreateFdRequest request = new BankCreateFdRequest(
                "FD123456789012345678", "CUST-1", "501234567890", BigDecimal.valueOf(25000), 12);
        when(bankHttpClient.createFd(request))
                .thenThrow(new BankConnectionException("Connection reset", new ConnectException("reset")));

        assertThatThrownBy(() -> bankConnector.createFd(request))
                .isInstanceOf(BankConnectionException.class);

        verify(bankHttpClient, times(1)).createFd(request);
        verifyNoMoreInteractions(bankHttpClient);
    }

    @Test
    void circuitBreakerOpensAfterFiveFailuresEvenWithNotFoundStatusChecks() {
        BankCreateFdRequest request = new BankCreateFdRequest(
                "FD123456789012345678", "CUST-1", "501234567890", BigDecimal.valueOf(500), 12);
        when(bankHttpClient.getTransactionStatus(any())).thenReturn(Optional.empty());
        when(bankHttpClient.createFd(any())).thenThrow(new BankUnavailableException("503"));

        for (int i = 0; i < 5; i++) {
            assertThat(bankConnector.getTransactionStatus("FD00000000000000000" + i)).isEmpty();
            assertThatThrownBy(() -> bankConnector.createFd(request))
                    .isInstanceOf(BankUnavailableException.class);
        }

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> bankConnector.getTransactionStatus("FD999999999999999999"))
                .isInstanceOf(BankUnavailableException.class);
        verify(bankHttpClient, times(5)).getTransactionStatus(any());
        verify(bankHttpClient, times(5)).createFd(any());
    }

    @Test
    void createFdSuccessAfterFourFailuresResetsStreak() {
        BankCreateFdRequest failReq = new BankCreateFdRequest(
                "FD000000000000000001", "CUST-1", "501234567890", BigDecimal.valueOf(500), 12);
        BankCreateFdRequest okReq = new BankCreateFdRequest(
                "FD000000000000000002", "CUST-1", "501234567890", BigDecimal.valueOf(25000), 12);

        when(bankHttpClient.createFd(failReq)).thenThrow(new BankUnavailableException("503"));
        when(bankHttpClient.createFd(okReq)).thenReturn(BankCreateOutcome.completed(
                new BankTransactionResponse("FD000000000000000002", "SUCCESS", "FD9000001001", null)));

        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> bankConnector.createFd(failReq)).isInstanceOf(BankUnavailableException.class);
        }
        assertThat(bankConnector.createFd(okReq).response().status()).isEqualTo("SUCCESS");
        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
