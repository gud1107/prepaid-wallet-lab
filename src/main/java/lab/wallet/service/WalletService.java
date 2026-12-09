package lab.wallet.service;

import lab.wallet.domain.ReconResult;
import lab.wallet.domain.Settlement;
import lab.wallet.domain.Wallet;
import lab.wallet.domain.WalletTx;
import lab.wallet.exception.WalletException;
import lab.wallet.exception.WalletException.Code;
import lab.wallet.mapper.WalletMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class WalletService {

    private final WalletMapper mapper;
    private final Clock clock;

    public WalletService(WalletMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional
    public Wallet openWallet(String userId) {
        Wallet wallet = new Wallet(userId, 0);
        mapper.insertWallet(wallet);
        return wallet;
    }

    @Transactional(readOnly = true)
    public Wallet getWallet(long walletId) {
        Wallet wallet = mapper.findWallet(walletId);
        if (wallet == null) {
            throw new WalletException(Code.WALLET_NOT_FOUND, "지갑이 없습니다: " + walletId);
        }
        return wallet;
    }

    /** 충전. 같은 거래키로 다시 오면 처음 결과를 그대로 돌려준다(재시도 안전). */
    @Transactional
    public WalletTx charge(long walletId, long amount, String idempotencyKey) {
        checkAmount(amount);
        WalletTx replay = findReplay(idempotencyKey, walletId, WalletTx.CHARGE, amount);
        if (replay != null) {
            return replay;
        }
        getWallet(walletId);
        WalletTx tx = WalletTx.of(walletId, WalletTx.CHARGE, amount, null, null, idempotencyKey, today());
        insertTxOnce(tx);
        mapper.increaseBalance(walletId, amount);
        return tx;
    }

    /**
     * 사용(결제). 거래 기록 → 조건부 차감 순서.
     * 차감이 0행이면 잔액 부족 예외를 던지고, @Transactional이 앞서 넣은 거래 기록까지 롤백한다.
     */
    @Transactional
    public WalletTx use(long walletId, long amount, String merchantId, String idempotencyKey) {
        checkAmount(amount);
        WalletTx replay = findReplay(idempotencyKey, walletId, WalletTx.USE, amount);
        if (replay != null) {
            return replay;
        }
        getWallet(walletId);
        WalletTx tx = WalletTx.of(walletId, WalletTx.USE, amount, merchantId, null, idempotencyKey, today());
        insertTxOnce(tx);
        int updated = mapper.decreaseBalanceIfEnough(walletId, amount);
        if (updated == 0) {
            throw new WalletException(Code.INSUFFICIENT_BALANCE, "잔액이 부족합니다");
        }
        return tx;
    }

    /**
     * 일부러 만든 나쁜 예: 잔액을 읽어서 자바에서 빼고 덮어쓴다.
     * 동시에 들어오면 서로의 차감을 덮어써서 '갱신 손실'이 난다. 테스트에서 비교용으로만 쓴다.
     */
    @Transactional
    public WalletTx useNaive(long walletId, long amount, String merchantId, String idempotencyKey) {
        checkAmount(amount);
        Wallet wallet = getWallet(walletId);
        if (wallet.getBalance() < amount) {
            throw new WalletException(Code.INSUFFICIENT_BALANCE, "잔액이 부족합니다");
        }
        WalletTx tx = WalletTx.of(walletId, WalletTx.USE, amount, merchantId, null, idempotencyKey, today());
        insertTxOnce(tx);
        mapper.overwriteBalance(walletId, wallet.getBalance() - amount);
        return tx;
    }

    /**
     * 부분 환불. 원거래 행을 FOR UPDATE로 잠근 뒤 '이미 환불한 금액 + 이번 금액 <= 원거래 금액'을 확인한다.
     * 같은 원거래에 환불이 동시에 와도 한 줄로 서서 처리되므로 원금보다 많이 돌려주지 않는다.
     */
    @Transactional
    public WalletTx refund(long originTxId, long amount, String idempotencyKey) {
        checkAmount(amount);
        WalletTx replay = mapper.findTxByIdemKey(idempotencyKey);
        if (replay != null) {
            if (!WalletTx.REFUND.equals(replay.getTxType()) || replay.getAmount() != amount
                    || !Long.valueOf(originTxId).equals(replay.getOriginTxId())) {
                throw new WalletException(Code.DUPLICATE_REQUEST, "같은 거래키로 다른 요청이 들어왔습니다");
            }
            return replay;
        }
        WalletTx origin = mapper.findTxForUpdate(originTxId);
        if (origin == null || !WalletTx.USE.equals(origin.getTxType())) {
            throw new WalletException(Code.ORIGIN_TX_NOT_FOUND, "환불할 사용 거래가 없습니다: " + originTxId);
        }
        if (amount > origin.refundableAmount()) {
            throw new WalletException(Code.REFUND_EXCEEDS_ORIGIN,
                    "환불 가능 금액(" + origin.refundableAmount() + ")을 넘었습니다");
        }
        mapper.addRefundedAmount(originTxId, amount);
        WalletTx tx = WalletTx.of(origin.getWalletId(), WalletTx.REFUND, amount, origin.getMerchantId(),
                originTxId, idempotencyKey, today());
        insertTxOnce(tx);
        mapper.increaseBalance(origin.getWalletId(), amount);
        return tx;
    }

    /** 일별 가맹점 정산. 지우고 다시 집계하므로 몇 번을 돌려도 결과가 같다. */
    @Transactional
    public List<Settlement> settle(LocalDate settleDate) {
        mapper.deleteSettlement(settleDate);
        mapper.insertSettlement(settleDate);
        return mapper.findSettlements(settleDate);
    }

    @Transactional(readOnly = true)
    public List<ReconResult> reconcile(LocalDate txDate) {
        return mapper.reconcile(txDate);
    }

    @Transactional
    public void loadExternalTx(String idempotencyKey, String txType, long amount, LocalDate txDate) {
        mapper.insertExternalTx(idempotencyKey, txType, amount, txDate);
    }

    // ---------------------------------------------------------------

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private void checkAmount(long amount) {
        if (amount <= 0) {
            throw new WalletException(Code.INVALID_AMOUNT, "금액은 0보다 커야 합니다");
        }
    }

    /** 순차 재시도는 여기서 걸러 처음 결과를 돌려준다. 같은 키인데 내용이 다르면 거절. */
    private WalletTx findReplay(String idempotencyKey, long walletId, String txType, long amount) {
        WalletTx existing = mapper.findTxByIdemKey(idempotencyKey);
        if (existing == null) {
            return null;
        }
        if (existing.getWalletId() != walletId || !txType.equals(existing.getTxType())
                || existing.getAmount() != amount) {
            throw new WalletException(Code.DUPLICATE_REQUEST, "같은 거래키로 다른 요청이 들어왔습니다");
        }
        return existing;
    }

    /**
     * 동시에 들어온 같은 거래키는 위의 조회를 둘 다 통과할 수 있다.
     * 그래서 마지막 방어선은 DB UNIQUE 제약이다. 늦게 온 쪽은 여기서 막히고 롤백된다.
     */
    private void insertTxOnce(WalletTx tx) {
        try {
            mapper.insertTx(tx);
        } catch (DuplicateKeyException e) {
            throw new WalletException(Code.DUPLICATE_REQUEST, "이미 처리 중이거나 처리된 요청입니다");
        }
    }
}
