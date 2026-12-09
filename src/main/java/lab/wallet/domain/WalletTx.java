package lab.wallet.domain;

import java.time.LocalDate;

public class WalletTx {
    public static final String CHARGE = "CHARGE";
    public static final String USE = "USE";
    public static final String REFUND = "REFUND";

    private Long txId;
    private Long walletId;
    private String txType;
    private long amount;
    private String merchantId;
    private Long originTxId;
    private long refundedAmount;
    private String idempotencyKey;
    private LocalDate txDate;

    public WalletTx() {}

    public static WalletTx of(Long walletId, String txType, long amount, String merchantId,
                              Long originTxId, String idempotencyKey, LocalDate txDate) {
        WalletTx tx = new WalletTx();
        tx.walletId = walletId;
        tx.txType = txType;
        tx.amount = amount;
        tx.merchantId = merchantId;
        tx.originTxId = originTxId;
        tx.idempotencyKey = idempotencyKey;
        tx.txDate = txDate;
        return tx;
    }

    public long refundableAmount() { return amount - refundedAmount; }

    public Long getTxId() { return txId; }
    public void setTxId(Long txId) { this.txId = txId; }
    public Long getWalletId() { return walletId; }
    public void setWalletId(Long walletId) { this.walletId = walletId; }
    public String getTxType() { return txType; }
    public void setTxType(String txType) { this.txType = txType; }
    public long getAmount() { return amount; }
    public void setAmount(long amount) { this.amount = amount; }
    public String getMerchantId() { return merchantId; }
    public void setMerchantId(String merchantId) { this.merchantId = merchantId; }
    public Long getOriginTxId() { return originTxId; }
    public void setOriginTxId(Long originTxId) { this.originTxId = originTxId; }
    public long getRefundedAmount() { return refundedAmount; }
    public void setRefundedAmount(long refundedAmount) { this.refundedAmount = refundedAmount; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public LocalDate getTxDate() { return txDate; }
    public void setTxDate(LocalDate txDate) { this.txDate = txDate; }
}
