package lab.wallet.domain;

/**
 * 대사 결과 한 줄.
 * ONLY_INTERNAL: 우리 원장에만 있음 / ONLY_EXTERNAL: 외부 내역에만 있음 / AMOUNT_MISMATCH: 둘 다 있는데 금액이 다름
 */
public class ReconResult {
    private String resultType;
    private String idempotencyKey;
    private Long internalAmount;
    private Long externalAmount;

    public String getResultType() { return resultType; }
    public void setResultType(String resultType) { this.resultType = resultType; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public Long getInternalAmount() { return internalAmount; }
    public void setInternalAmount(Long internalAmount) { this.internalAmount = internalAmount; }
    public Long getExternalAmount() { return externalAmount; }
    public void setExternalAmount(Long externalAmount) { this.externalAmount = externalAmount; }
}
