package lab.wallet;

import lab.wallet.domain.ReconResult;
import lab.wallet.domain.Settlement;
import lab.wallet.domain.WalletTx;
import lab.wallet.service.WalletService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class SettlementReconTest {

    @Autowired WalletService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;

    LocalDate today;
    long walletId;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM settlement_daily");
        jdbc.update("DELETE FROM external_tx");
        jdbc.update("DELETE FROM wallet_tx");
        jdbc.update("DELETE FROM wallet");
        today = LocalDate.now(clock);
        walletId = service.openWallet("user-s").getWalletId();
        service.charge(walletId, 100_000, "c1");

        // 가맹점 A: 30,000 + 20,000 사용, 그중 5,000 환불 / 가맹점 B: 10,000 사용
        WalletTx a1 = service.use(walletId, 30_000, "MERCHANT-A", "a1");
        service.use(walletId, 20_000, "MERCHANT-A", "a2");
        service.use(walletId, 10_000, "MERCHANT-B", "b1");
        service.refund(a1.getTxId(), 5_000, "a1-r1");
    }

    @Test
    @DisplayName("가맹점별로 사용-환불을 집계하고, 두 번 돌려도 결과가 같다")
    void settle_isRerunnable() {
        List<Settlement> first = service.settle(today);
        List<Settlement> second = service.settle(today);

        Map<String, Settlement> byMerchant = second.stream()
                .collect(Collectors.toMap(Settlement::getMerchantId, s -> s));

        assertThat(second).hasSize(first.size()).hasSize(2);
        assertThat(byMerchant.get("MERCHANT-A").getUseAmount()).isEqualTo(50_000);
        assertThat(byMerchant.get("MERCHANT-A").getRefundAmount()).isEqualTo(5_000);
        assertThat(byMerchant.get("MERCHANT-A").getNetAmount()).isEqualTo(45_000);
        assertThat(byMerchant.get("MERCHANT-A").getTxCount()).isEqualTo(3);
        assertThat(byMerchant.get("MERCHANT-B").getNetAmount()).isEqualTo(10_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM settlement_daily", Integer.class)).isEqualTo(2);
    }

    @Test
    @DisplayName("외부 내역과 맞춰 보면 누락·초과·금액불일치 3가지를 정확히 찾아낸다")
    void reconcile_findsThreeKindsOfMismatch() {
        // 외부(PG/가맹점)에서 받은 내역: a1·a1-r1은 정상, a2는 금액이 다름, b1은 빠짐, x9는 우리한테 없음
        service.loadExternalTx("a1", "USE", 30_000, today);
        service.loadExternalTx("a1-r1", "REFUND", 5_000, today);
        service.loadExternalTx("a2", "USE", 19_000, today);
        service.loadExternalTx("x9", "USE", 7_000, today);

        List<ReconResult> results = service.reconcile(today);
        results.forEach(r -> System.out.printf("[대사] %-16s %-6s 내부=%s 외부=%s%n",
                r.getResultType(), r.getIdempotencyKey(), r.getInternalAmount(), r.getExternalAmount()));

        Map<String, String> typeByKey = results.stream()
                .collect(Collectors.toMap(ReconResult::getIdempotencyKey, ReconResult::getResultType));

        assertThat(results).hasSize(3);
        assertThat(typeByKey).containsEntry("a2", "AMOUNT_MISMATCH")
                .containsEntry("b1", "ONLY_INTERNAL")
                .containsEntry("x9", "ONLY_EXTERNAL");
    }
}
