package com.novio.fd;

import com.novio.fd.fakebank.FakeBankController;
import com.novio.fd.fakebank.FakeBankService;
import com.novio.fd.model.ApiErrorResponse;
import com.novio.fd.model.DepositResponse;
import com.novio.fd.model.DepositStatus;
import com.novio.fd.model.RejectType;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ExtendWith(OutputCaptureExtension.class)
class DepositIntegrationTest {

    private static final int TEST_PORT = findAvailablePort();
    private static final String FULL_ACCOUNT = "501234567890";
    private static final String MASKED_ACCOUNT = "XXXXXXXX7890";

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private FakeBankService fakeBankService;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @MockitoSpyBean
    private FakeBankController fakeBankController;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("server.port", () -> TEST_PORT);
        registry.add("bank.base-url", () -> "http://localhost:" + TEST_PORT);
    }

    private static int findAvailablePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to allocate ephemeral port for tests", ex);
        }
    }

    @BeforeEach
    void setUp() {
        fakeBankService.reset();
        circuitBreakerRegistry.circuitBreaker("bankApi").reset();
        clearInvocations(fakeBankController);
    }

    @Test
    void scenario1_validRequestOpensDepositAndMasksAccount(CapturedOutput output) {
        ResponseEntity<DepositResponse> response = postDeposit(
                "novio",
                "idem-scenario-1",
                validBody(25000, 12),
                DepositResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().transactionRef()).hasSize(20).startsWith("FD");
        assertThat(response.getBody().status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(response.getBody().fdAccountNumber()).isNotBlank().startsWith("FD");
        assertThat(response.getBody().reasonCode()).isNull();
        assertThat(response.getBody().maskedSourceAccount()).isEqualTo(MASKED_ACCOUNT);

        assertNoFullAccountInLogs(output, response.getBody().transactionRef(), "SUCCESS");
    }

    @Test
    void scenario2_retryWithSameKeyReturnsSameResultWithoutCallingCreateAgain() {
        ResponseEntity<DepositResponse> first = postDeposit(
                "novio",
                "idem-scenario-2",
                validBody(25000, 12),
                DepositResponse.class
        );
        ResponseEntity<DepositResponse> second = postDeposit(
                "novio",
                "idem-scenario-2",
                validBody(25000, 12),
                DepositResponse.class
        );

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isEqualTo(first.getBody());

        verify(fakeBankController, times(1)).createFd(any());
        verify(fakeBankController, times(2)).getTransaction(first.getBody().transactionRef());
    }

    @Test
    void scenario3_amount13ReturnsBusinessFailureAndRetryReturnsSameResult() {
        ResponseEntity<DepositResponse> first = postDeposit(
                "novio",
                "idem-scenario-3",
                validBody(13, 12),
                DepositResponse.class
        );
        ResponseEntity<DepositResponse> second = postDeposit(
                "novio",
                "idem-scenario-3",
                validBody(13, 12),
                DepositResponse.class
        );

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).isNotNull();
        assertThat(first.getBody().status()).isEqualTo(DepositStatus.FAILED);
        assertThat(first.getBody().reasonCode()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(first.getBody().fdAccountNumber()).isNull();
        assertThat(first.getBody().maskedSourceAccount()).isEqualTo(MASKED_ACCOUNT);

        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody()).isEqualTo(first.getBody());
        verify(fakeBankController, times(1)).createFd(any());
    }

    @Test
    void scenario4And5_slowBankTimesOutWith202PendingThenRetryResolvesViaStatusApi() {
        ResponseEntity<DepositResponse> first = postDeposit(
                "novio",
                "idem-scenario-4-5",
                validBody(999, 12),
                DepositResponse.class
        );

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(first.getBody()).isNotNull();
        assertThat(first.getBody().status()).isEqualTo(DepositStatus.PENDING);
        assertThat(first.getBody().transactionRef()).hasSize(20).startsWith("FD");
        assertThat(first.getBody().fdAccountNumber()).isNull();
        assertThat(first.getBody().maskedSourceAccount()).isEqualTo(MASKED_ACCOUNT);

        ResponseEntity<DepositResponse> retry = postDeposit(
                "novio",
                "idem-scenario-4-5",
                validBody(999, 12),
                DepositResponse.class
        );

        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody()).isNotNull();
        assertThat(retry.getBody().transactionRef()).isEqualTo(first.getBody().transactionRef());
        assertThat(retry.getBody().status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(retry.getBody().fdAccountNumber()).isNotBlank().startsWith("FD");
        assertThat(retry.getBody().maskedSourceAccount()).isEqualTo(MASKED_ACCOUNT);

        verify(fakeBankController, times(1)).createFd(any());
    }

    @Test
    void scenario6_bankDownReturns503SoftError() {
        ResponseEntity<ApiErrorResponse> response = postDeposit(
                "novio",
                "idem-scenario-6",
                validBody(500, 12),
                ApiErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().reasonCode()).isEqualTo("BANK_UNAVAILABLE");
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.SOFT);
        assertThat(response.getBody().transactionRef()).hasSize(20).startsWith("FD");
        assertThat(response.getBody().errors()).isEmpty();
    }

    @Test
    void scenario7AndBonus2_fiveFailuresOpenCircuitBreakerAndExposeActuatorState() {
        for (int i = 1; i <= 5; i++) {
            ResponseEntity<ApiErrorResponse> failResp = postDeposit(
                    "novio",
                    "idem-cb-" + i,
                    validBody(500, 12),
                    ApiErrorResponse.class
            );
            assertThat(failResp.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }

        clearInvocations(fakeBankController);

        ResponseEntity<ApiErrorResponse> shortCircuited = postDeposit(
                "novio",
                "idem-cb-6",
                validBody(25000, 12),
                ApiErrorResponse.class
        );
        assertThat(shortCircuited.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(shortCircuited.getBody()).isNotNull();
        assertThat(shortCircuited.getBody().reasonCode()).isEqualTo("BANK_UNAVAILABLE");
        assertThat(shortCircuited.getBody().rejectType()).isEqualTo(RejectType.SOFT);
        verifyNoInteractions(fakeBankController);

        ResponseEntity<Map> actuatorResp = restTemplate.getForEntity("/actuator/circuitbreakers", Map.class);
        assertThat(actuatorResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(actuatorResp.getBody()).isNotNull();
        @SuppressWarnings("unchecked")
        Map<String, Object> circuitBreakers = (Map<String, Object>) actuatorResp.getBody().get("circuitBreakers");
        @SuppressWarnings("unchecked")
        Map<String, Object> bankApi = (Map<String, Object>) circuitBreakers.get("bankApi");
        assertThat(bankApi.get("state")).isEqualTo("OPEN");
    }

    @Test
    void scenario8_invalidInputReturns400WithOneErrorPerFieldAndHardReject() {
        String body = """
                {
                  "customerRef": "CUST-1001",
                  "sourceAccount": "%s",
                  "amount": 25000,
                  "tenureMonths": 3
                }
                """.formatted(FULL_ACCOUNT);

        ResponseEntity<ApiErrorResponse> response = postDeposit(
                "novio",
                "idem-scenario-8",
                body,
                ApiErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.HARD);
        assertThat(response.getBody().errors()).hasSize(1);
        assertThat(response.getBody().errors().get(0).field()).isEqualTo("tenureMonths");
    }

    @Test
    void scenario9_missingIdempotencyKeyReturns400() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add("X-Client-Id", "novio");
        HttpEntity<String> entity = new HttpEntity<>(validBody(25000, 12), headers);

        ResponseEntity<ApiErrorResponse> response = restTemplate.exchange(
                "/v1/deposits",
                HttpMethod.POST,
                entity,
                ApiErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.HARD);
        assertThat(response.getBody().errors())
                .extracting("field")
                .containsExactly("Idempotency-Key");
    }

    @Test
    void scenario10_getDepositStatusForUnknownRefReturns404() {
        ResponseEntity<ApiErrorResponse> response = restTemplate.getForEntity(
                "/v1/deposits/FD000000000000000000",
                ApiErrorResponse.class
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().reasonCode()).isEqualTo("NOT_FOUND");
        assertThat(response.getBody().rejectType()).isEqualTo(RejectType.HARD);
        assertThat(response.getBody().transactionRef()).isEqualTo("FD000000000000000000");
    }

    @Test
    void getDepositStatusReturnsExistingSuccessDeposit() {
        ResponseEntity<DepositResponse> created = postDeposit(
                "novio",
                "idem-get-existing",
                validBody(25000, 12),
                DepositResponse.class
        );
        String ref = created.getBody().transactionRef();

        ResponseEntity<DepositResponse> statusResp = restTemplate.getForEntity(
                "/v1/deposits/" + ref,
                DepositResponse.class
        );

        assertThat(statusResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(statusResp.getBody()).isNotNull();
        assertThat(statusResp.getBody().transactionRef()).isEqualTo(ref);
        assertThat(statusResp.getBody().status()).isEqualTo(DepositStatus.SUCCESS);
        assertThat(statusResp.getBody().fdAccountNumber()).isEqualTo(created.getBody().fdAccountNumber());
    }

    @Test
    void scenario11_logsNeverContainFullSourceAccountNumber(CapturedOutput output) {
        ResponseEntity<DepositResponse> ok = postDeposit(
                "novio",
                "idem-log-check-1",
                validBody(25000, 12),
                DepositResponse.class
        );
        postDeposit("novio", "idem-log-check-2", validBody(13, 12), DepositResponse.class);
        postDeposit("novio", "idem-log-check-3", validBody(500, 12), ApiErrorResponse.class);
        postDeposit("novio", "idem-log-check-4", validBody(25000, 3), ApiErrorResponse.class);

        String logs = output.getAll();
        assertThat(logs).doesNotContain(FULL_ACCOUNT);
        assertThat(logs).contains("transactionRef=" + ok.getBody().transactionRef());
        assertThat(logs).contains("maskedAccount=" + MASKED_ACCOUNT);
        assertThat(logs).contains("durationMs=");
    }

    private void assertNoFullAccountInLogs(CapturedOutput output, String transactionRef, String expectedOutcome) {
        String logs = output.getAll();
        assertThat(logs).doesNotContain(FULL_ACCOUNT);
        assertThat(logs).contains("transactionRef=" + transactionRef);
        assertThat(logs).contains("outcome=" + expectedOutcome);
        assertThat(logs).contains("durationMs=");
        assertThat(logs).contains("maskedAccount=" + MASKED_ACCOUNT);
    }

    private <T> ResponseEntity<T> postDeposit(
            String clientId,
            String idempotencyKey,
            String body,
            Class<T> responseType
    ) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add("X-Client-Id", clientId);
        headers.add("Idempotency-Key", idempotencyKey);
        HttpEntity<String> entity = new HttpEntity<>(body, headers);
        return restTemplate.exchange("/v1/deposits", HttpMethod.POST, entity, responseType);
    }

    private String validBody(int amount, int tenureMonths) {
        return """
                {
                  "customerRef": "CUST-1001",
                  "sourceAccount": "%s",
                  "amount": %d,
                  "tenureMonths": %d
                }
                """.formatted(FULL_ACCOUNT, amount, tenureMonths);
    }
}
