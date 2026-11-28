package com.novio.fd.client;

import com.novio.fd.connector.BankConnectionException;
import com.novio.fd.connector.BankTimeoutException;
import com.novio.fd.connector.BankUnavailableException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Optional;

@Component
public class BankHttpClient {

    private final RestClient bankRestClient;

    public BankHttpClient(RestClient bankRestClient) {
        this.bankRestClient = bankRestClient;
    }

    public Optional<BankTransactionResponse> getTransactionStatus(String transactionRef) {
        try {
            BankTransactionResponse response = bankRestClient.get()
                    .uri("/fake-bank/transactions/{transactionRef}", transactionRef)
                    .retrieve()
                    .body(BankTransactionResponse.class);
            return Optional.ofNullable(response);
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (HttpServerErrorException ex) {
            throw new BankUnavailableException("Bank returned status " + ex.getStatusCode().value(), ex);
        } catch (ResourceAccessException ex) {
            throw classifyResourceAccessException(ex);
        }
    }

    public BankCreateOutcome createFd(BankCreateFdRequest request) {
        try {
            BankTransactionResponse response = bankRestClient.post()
                    .uri("/fake-bank/fd")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(BankTransactionResponse.class);
            return BankCreateOutcome.completed(response);
        } catch (HttpClientErrorException.Conflict ex) {
            return BankCreateOutcome.duplicateTransaction();
        } catch (HttpServerErrorException ex) {
            throw new BankUnavailableException("Bank returned status " + ex.getStatusCode().value(), ex);
        } catch (ResourceAccessException ex) {
            throw classifyResourceAccessException(ex);
        }
    }

    private RuntimeException classifyResourceAccessException(ResourceAccessException ex) {
        if (isReadTimeout(ex)) {
            return new BankTimeoutException("Bank call timed out", ex);
        }
        return new BankConnectionException("Failed to connect to bank", ex);
    }

    private boolean isReadTimeout(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof SocketTimeoutException) {
                return true;
            }
            if (current instanceof HttpTimeoutException && !(current instanceof HttpConnectTimeoutException)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
