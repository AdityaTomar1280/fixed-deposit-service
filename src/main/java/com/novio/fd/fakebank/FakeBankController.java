package com.novio.fd.fakebank;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/fake-bank")
public class FakeBankController {

    private final FakeBankService fakeBankService;

    public FakeBankController(FakeBankService fakeBankService) {
        this.fakeBankService = fakeBankService;
    }

    @PostMapping("/fd")
    public ResponseEntity<?> createFd(@RequestBody FakeBankCreateRequest request) {
        FakeBankService.CreateOutcome outcome = fakeBankService.createFd(request);
        return switch (outcome.type()) {
            case RECORDED -> ResponseEntity.ok(outcome.response());
            case DUPLICATE -> ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new FakeBankErrorResponse("DUPLICATE_TRANSACTION"));
            case UNAVAILABLE -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new FakeBankErrorResponse("SERVICE_UNAVAILABLE"));
        };
    }

    @GetMapping("/transactions/{transactionRef}")
    public ResponseEntity<?> getTransaction(@PathVariable String transactionRef) {
        return fakeBankService.getTransaction(transactionRef)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(new FakeBankErrorResponse("NOT_FOUND")));
    }
}
