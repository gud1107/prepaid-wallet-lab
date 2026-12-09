package lab.wallet.web;

import lab.wallet.exception.WalletException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(WalletException.class)
    public ResponseEntity<Map<String, String>> handle(WalletException e) {
        HttpStatus status = switch (e.getCode()) {
            case WALLET_NOT_FOUND, ORIGIN_TX_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case INVALID_AMOUNT -> HttpStatus.BAD_REQUEST;
            case INSUFFICIENT_BALANCE, DUPLICATE_REQUEST, REFUND_EXCEEDS_ORIGIN -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status)
                .body(Map.of("code", e.getCode().name(), "message", e.getMessage()));
    }
}
