package lab.wallet.web;

import lab.wallet.domain.ReconResult;
import lab.wallet.domain.Settlement;
import lab.wallet.domain.Wallet;
import lab.wallet.domain.WalletTx;
import lab.wallet.service.WalletService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 돈이 움직이는 요청(충전·사용·환불)은 Idempotency-Key 헤더를 필수로 받는다.
 * 클라이언트가 타임아웃으로 같은 요청을 다시 보내도 한 번만 처리된다.
 */
@RestController
@RequestMapping("/api")
public class WalletController {

    private final WalletService service;

    public WalletController(WalletService service) {
        this.service = service;
    }

    public record OpenRequest(String userId) {}
    public record AmountRequest(long amount, String merchantId) {}

    @PostMapping("/wallets")
    public Wallet open(@RequestBody OpenRequest req) {
        return service.openWallet(req.userId());
    }

    @GetMapping("/wallets/{walletId}")
    public Wallet get(@PathVariable long walletId) {
        return service.getWallet(walletId);
    }

    @PostMapping("/wallets/{walletId}/charge")
    public WalletTx charge(@PathVariable long walletId,
                           @RequestHeader("Idempotency-Key") String key,
                           @RequestBody AmountRequest req) {
        return service.charge(walletId, req.amount(), key);
    }

    @PostMapping("/wallets/{walletId}/use")
    public WalletTx use(@PathVariable long walletId,
                        @RequestHeader("Idempotency-Key") String key,
                        @RequestBody AmountRequest req) {
        return service.use(walletId, req.amount(), req.merchantId(), key);
    }

    @PostMapping("/tx/{originTxId}/refund")
    public WalletTx refund(@PathVariable long originTxId,
                           @RequestHeader("Idempotency-Key") String key,
                           @RequestBody AmountRequest req) {
        return service.refund(originTxId, req.amount(), key);
    }

    @PostMapping("/settlements/{date}")
    public List<Settlement> settle(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.settle(date);
    }

    @GetMapping("/reconcile/{date}")
    public List<ReconResult> reconcile(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.reconcile(date);
    }
}
