package lab.wallet.mapper;

import lab.wallet.domain.ReconResult;
import lab.wallet.domain.Settlement;
import lab.wallet.domain.Wallet;
import lab.wallet.domain.WalletTx;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface WalletMapper {

    // ---- 지갑 ----
    int insertWallet(Wallet wallet);

    Wallet findWallet(@Param("walletId") long walletId);

    int increaseBalance(@Param("walletId") long walletId, @Param("amount") long amount);

    /** 잔액이 충분할 때만 차감. 영향받은 행이 0이면 잔액 부족. */
    int decreaseBalanceIfEnough(@Param("walletId") long walletId, @Param("amount") long amount);

    /** 일부러 만든 '나쁜 예': 읽어 온 값으로 덮어쓰기(갱신 손실 재현용). */
    int overwriteBalance(@Param("walletId") long walletId, @Param("balance") long balance);

    // ---- 거래 원장 ----
    int insertTx(WalletTx tx);

    WalletTx findTxByIdemKey(@Param("idempotencyKey") String idempotencyKey);

    /** 원거래 행을 잠그고 읽는다(비관적 락). 같은 원거래에 대한 환불을 한 줄로 세운다. */
    WalletTx findTxForUpdate(@Param("txId") long txId);

    int addRefundedAmount(@Param("txId") long txId, @Param("amount") long amount);

    long sumAmountByType(@Param("walletId") long walletId, @Param("txType") String txType);

    int countTxByWallet(@Param("walletId") long walletId);

    // ---- 정산 ----
    int deleteSettlement(@Param("settleDate") LocalDate settleDate);

    int insertSettlement(@Param("settleDate") LocalDate settleDate);

    List<Settlement> findSettlements(@Param("settleDate") LocalDate settleDate);

    // ---- 대사 ----
    int insertExternalTx(@Param("idempotencyKey") String idempotencyKey, @Param("txType") String txType,
                         @Param("amount") long amount, @Param("txDate") LocalDate txDate);

    List<ReconResult> reconcile(@Param("txDate") LocalDate txDate);
}
