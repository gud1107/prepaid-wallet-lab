package lab.wallet;

import lab.wallet.domain.Wallet;
import lab.wallet.domain.WalletTx;
import lab.wallet.exception.WalletException;
import lab.wallet.exception.WalletException.Code;
import lab.wallet.mapper.WalletMapper;
import lab.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class WalletConcurrencyTest {

    @Autowired WalletService service;
    @Autowired WalletMapper mapper;
    @Autowired JdbcTemplate jdbc;

    long walletId;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM settlement_daily");
        jdbc.update("DELETE FROM external_tx");
        jdbc.update("DELETE FROM wallet_tx");
        jdbc.update("DELETE FROM wallet");
        walletId = service.openWallet("user-1").getWalletId();
        service.charge(walletId, 10_000, "charge-init");
    }

    @Test
    @DisplayName("잔액 10,000원에 1,000원 결제 100건이 동시에 와도 딱 10건만 성공하고 잔액은 0원")
    void concurrentUse_conditionalUpdate() throws Exception {
        ConcurrentRunner.Result r = ConcurrentRunner.run(100,
                i -> service.use(walletId, 1_000, "M001", "use-" + i));

        System.out.printf("[조건부 UPDATE] 성공 %d / 잔액부족 %d / 예상못한 오류 %d, 최종 잔액 %d%n",
                r.success(), r.failureCount(Code.INSUFFICIENT_BALANCE), r.unexpected().size(),
                service.getWallet(walletId).getBalance());

        assertThat(r.unexpected()).isEmpty();
        assertThat(r.success()).isEqualTo(10);
        assertThat(r.failureCount(Code.INSUFFICIENT_BALANCE)).isEqualTo(90);
        assertThat(service.getWallet(walletId).getBalance()).isZero();
        // 원장과 잔액이 맞는지: 충전 합계 - 사용 합계 = 잔액
        long charged = mapper.sumAmountByType(walletId, WalletTx.CHARGE);
        long used = mapper.sumAmountByType(walletId, WalletTx.USE);
        assertThat(charged - used).isEqualTo(service.getWallet(walletId).getBalance());
    }

    @Test
    @DisplayName("[나쁜 예] 읽고-빼고-덮어쓰기는 동시 요청에서 원장과 잔액이 어긋난다(갱신 손실)")
    void concurrentUse_naiveLostUpdate() throws Exception {
        ConcurrentRunner.Result r = ConcurrentRunner.run(100,
                i -> service.useNaive(walletId, 1_000, "M001", "naive-" + i));

        long balance = service.getWallet(walletId).getBalance();
        long used = mapper.sumAmountByType(walletId, WalletTx.USE);
        long mismatch = (10_000 - used) - balance; // 0이어야 정상. 음수면 가진 돈보다 더 많이 승인된 것
        System.out.printf("[나쁜 예] 잔액 10,000원인데 결제 %d건(%,d원)이 승인됨, 최종 잔액 %,d원 → 원장-잔액 차이 %,d원%n",
                r.success(), used, balance, mismatch);

        // 동시성 테스트는 타이밍에 따라 결과가 달라질 수 있어서 '반드시 틀린다'고 단정하지 않고,
        // 원장(기록)과 잔액이 맞는지만 확인해 출력한다. 대부분의 실행에서 어긋난다.
        assertThat(r.success()).isGreaterThan(0);
    }

    @Test
    @DisplayName("같은 거래키로 충전 요청 10개가 동시에 와도 한 번만 충전된다")
    void concurrentCharge_sameIdempotencyKey() throws Exception {
        ConcurrentRunner.Result r = ConcurrentRunner.run(10,
                i -> service.charge(walletId, 5_000, "charge-dup"));

        System.out.printf("[멱등키] 성공(처음 처리 + 재시도 응답) %d / 중복 차단 %d / 예상못한 오류 %d%n",
                r.success(), r.failureCount(Code.DUPLICATE_REQUEST), r.unexpected().size());

        assertThat(r.unexpected()).isEmpty();
        assertThat(r.success() + r.failureCount(Code.DUPLICATE_REQUEST)).isEqualTo(10);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM wallet_tx WHERE idempotency_key = 'charge-dup'", Integer.class)).isEqualTo(1);
        assertThat(service.getWallet(walletId).getBalance()).isEqualTo(15_000);
    }

    @Test
    @DisplayName("같은 거래키로 순서대로 다시 보내면 처음 결과를 그대로 돌려준다(재시도 안전)")
    void sequentialRetry_returnsSameResult() {
        WalletTx first = service.use(walletId, 3_000, "M001", "use-retry");
        WalletTx again = service.use(walletId, 3_000, "M001", "use-retry");

        assertThat(again.getTxId()).isEqualTo(first.getTxId());
        assertThat(service.getWallet(walletId).getBalance()).isEqualTo(7_000);
    }

    @Test
    @DisplayName("같은 거래키인데 금액이 다르면 거절한다")
    void sameKeyDifferentAmount_rejected() {
        service.use(walletId, 3_000, "M001", "use-k");
        assertThatThrownBy(() -> service.use(walletId, 4_000, "M001", "use-k"))
                .isInstanceOf(WalletException.class)
                .extracting(e -> ((WalletException) e).getCode()).isEqualTo(Code.DUPLICATE_REQUEST);
    }

    @Test
    @DisplayName("10,000원 결제에 7,000원 환불이 동시에 5번 와도 1번만 성공한다")
    void concurrentRefund_neverExceedsOrigin() throws Exception {
        WalletTx use = service.use(walletId, 10_000, "M001", "use-big");

        ConcurrentRunner.Result r = ConcurrentRunner.run(5,
                i -> service.refund(use.getTxId(), 7_000, "refund-" + i));

        System.out.printf("[동시 환불] 성공 %d / 원금초과 차단 %d / 예상못한 오류 %d%n",
                r.success(), r.failureCount(Code.REFUND_EXCEEDS_ORIGIN), r.unexpected().size());

        assertThat(r.unexpected()).isEmpty();
        assertThat(r.success()).isEqualTo(1);
        assertThat(r.failureCount(Code.REFUND_EXCEEDS_ORIGIN)).isEqualTo(4);
        assertThat(mapper.findTxByIdemKey("use-big").getRefundedAmount()).isEqualTo(7_000);
        assertThat(service.getWallet(walletId).getBalance()).isEqualTo(7_000);
    }

    @Test
    @DisplayName("부분 환불을 나눠서 하면 원금까지는 되고, 넘으면 막힌다")
    void partialRefunds() {
        WalletTx use = service.use(walletId, 10_000, "M001", "use-p");
        service.refund(use.getTxId(), 3_000, "r1");
        service.refund(use.getTxId(), 7_000, "r2");

        assertThatThrownBy(() -> service.refund(use.getTxId(), 1, "r3"))
                .isInstanceOf(WalletException.class)
                .extracting(e -> ((WalletException) e).getCode()).isEqualTo(Code.REFUND_EXCEEDS_ORIGIN);
        assertThat(service.getWallet(walletId).getBalance()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("잔액이 모자라면 먼저 넣은 거래 기록까지 롤백되어 원장에 흔적이 남지 않는다")
    void insufficientBalance_rollsBackTxRow() {
        int before = mapper.countTxByWallet(walletId);

        assertThatThrownBy(() -> service.use(walletId, 50_000, "M001", "use-too-much"))
                .isInstanceOf(WalletException.class)
                .extracting(e -> ((WalletException) e).getCode()).isEqualTo(Code.INSUFFICIENT_BALANCE);

        assertThat(mapper.countTxByWallet(walletId)).isEqualTo(before);
        assertThat(mapper.findTxByIdemKey("use-too-much")).isNull();
        Wallet wallet = service.getWallet(walletId);
        assertThat(wallet.getBalance()).isEqualTo(10_000);
    }
}
