package com.novio.fd.controller;

import com.novio.fd.model.CreateDepositRequest;
import com.novio.fd.model.DepositResponse;
import com.novio.fd.model.DepositStatus;
import com.novio.fd.service.DepositService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.novio.fd.controller.DepositRequestLoggingInterceptor.ATTR_MASKED_ACCOUNT;
import static com.novio.fd.controller.DepositRequestLoggingInterceptor.ATTR_OUTCOME;
import static com.novio.fd.controller.DepositRequestLoggingInterceptor.ATTR_TRANSACTION_REF;

@RestController
@RequestMapping("/v1/deposits")
public class DepositController {

    private final DepositService depositService;

    public DepositController(DepositService depositService) {
        this.depositService = depositService;
    }

    @PostMapping
    public ResponseEntity<DepositResponse> createDeposit(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(value = "X-Client-Id", required = false) String clientId,
            @RequestBody(required = false) CreateDepositRequest request,
            HttpServletRequest servletRequest
    ) {
        DepositService.DepositResult result = depositService.createDeposit(clientId, idempotencyKey, request);
        recordSuccessAttributes(servletRequest, result.response());
        return ResponseEntity.status(result.httpStatus()).body(result.response());
    }

    @GetMapping("/{transactionRef}")
    public ResponseEntity<DepositResponse> getDepositStatus(
            @PathVariable String transactionRef,
            HttpServletRequest servletRequest
    ) {
        DepositResponse response = depositService.getDepositStatus(transactionRef);
        recordSuccessAttributes(servletRequest, response);
        return ResponseEntity.ok(response);
    }

    private void recordSuccessAttributes(HttpServletRequest servletRequest, DepositResponse response) {
        servletRequest.setAttribute(ATTR_TRANSACTION_REF, response.transactionRef());
        String outcome = response.status() == DepositStatus.FAILED && response.reasonCode() != null
                ? response.status().name() + ":" + response.reasonCode()
                : response.status().name();
        servletRequest.setAttribute(ATTR_OUTCOME, outcome);
        if (response.maskedSourceAccount() != null) {
            servletRequest.setAttribute(ATTR_MASKED_ACCOUNT, response.maskedSourceAccount());
        }
    }
}
