package lab.wallet.domain;

public class Wallet {
    private Long walletId;
    private String userId;
    private long balance;

    public Wallet() {}

    public Wallet(String userId, long balance) {
        this.userId = userId;
        this.balance = balance;
    }

    public Long getWalletId() { return walletId; }
    public void setWalletId(Long walletId) { this.walletId = walletId; }
    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public long getBalance() { return balance; }
    public void setBalance(long balance) { this.balance = balance; }
}
