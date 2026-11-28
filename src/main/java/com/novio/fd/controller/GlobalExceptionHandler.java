package com.novio.fd.controller;

import com.novio.fd.model.ApiErrorResponse;
import com.novio.fd.model.FieldErrorDetail;
import com.novio.fd.model.RejectType;
import com.novio.fd.service.BankProcessingException;
import com.novio.fd.service.DepositValidationException;
import com.novio.fd.service.TransactionNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

import static com.novio.fd.controller.DepositRequestLoggingInterceptor.ATTR_OUTCOME;
import static com.novio.fd.controller.DepositRequestLoggingInterceptor.ATTR_TRANSACTION_REF;

@RestControllerAdvice(assignableTypes = DepositController.class)
public class GlobalExceptionHandler {

    @ExceptionHandler(DepositValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(
            DepositValidationException ex,
            HttpServletRequest request
    ) {
        recordErrorAttributes(request, ex.getTransactionRef(), "VALIDATION_ERROR");
        ApiErrorResponse body = new ApiErrorResponse(
                "VALIDATION_ERROR",
                ex.getMessage(),
                RejectType.HARD,
                ex.getTransactionRef(),
                ex.getErrors()
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        recordErrorAttributes(request, null, "VALIDATION_ERROR");
        ApiErrorResponse body = new ApiErrorResponse(
                "VALIDATION_ERROR",
                "Malformed JSON request body",
                RejectType.HARD,
                null,
                List.of(new FieldErrorDetail("request", "Malformed JSON request body"))
        );
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNotFound(
            TransactionNotFoundException ex,
            HttpServletRequest request
    ) {
        recordErrorAttributes(request, ex.getTransactionRef(), "NOT_FOUND");
        ApiErrorResponse body = new ApiErrorResponse(
                "NOT_FOUND",
                "Transaction not found",
                RejectType.HARD,
                ex.getTransactionRef(),
                List.of()
        );
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(body);
    }

    @ExceptionHandler(BankProcessingException.class)
    public ResponseEntity<ApiErrorResponse> handleBankUnavailable(
            BankProcessingException ex,
            HttpServletRequest request
    ) {
        recordErrorAttributes(request, ex.getTransactionRef(), "BANK_UNAVAILABLE");
        ApiErrorResponse body = new ApiErrorResponse(
                "BANK_UNAVAILABLE",
                ex.getMessage(),
                RejectType.SOFT,
                ex.getTransactionRef(),
                List.of()
        );
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }

    private void recordErrorAttributes(HttpServletRequest request, String transactionRef, String outcome) {
        if (transactionRef != null) {
            request.setAttribute(ATTR_TRANSACTION_REF, transactionRef);
        }
        request.setAttribute(ATTR_OUTCOME, outcome);
    }
}
