package lab.wallet.domain;

import java.time.LocalDate;

public class Settlement {
    private LocalDate settleDate;
    private String merchantId;
    private long useAmount;
    private long refundAmount;
    private long netAmount;
    private int txCount;

    public LocalDate getSettleDate() { return settleDate; }
    public void setSettleDate(LocalDate settleDate) { this.settleDate = settleDate; }
    public String getMerchantId() { return merchantId; }
    public void setMerchantId(String merchantId) { this.merchantId = merchantId; }
    public long getUseAmount() { return useAmount; }
    public void setUseAmount(long useAmount) { this.useAmount = useAmount; }
    public long getRefundAmount() { return refundAmount; }
    public void setRefundAmount(long refundAmount) { this.refundAmount = refundAmount; }
    public long getNetAmount() { return netAmount; }
    public void setNetAmount(long netAmount) { this.netAmount = netAmount; }
    public int getTxCount() { return txCount; }
    public void setTxCount(int txCount) { this.txCount = txCount; }
}
