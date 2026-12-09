package lab.wallet.exception;

/**
 * 업무 예외. RuntimeException이라 @Transactional 메서드 밖으로 던져지면 자동으로 롤백된다.
 */
public class WalletException extends RuntimeException {

    public enum Code {
        WALLET_NOT_FOUND,
        INSUFFICIENT_BALANCE,
        DUPLICATE_REQUEST,
        ORIGIN_TX_NOT_FOUND,
        REFUND_EXCEEDS_ORIGIN,
        INVALID_AMOUNT
    }

    private final Code code;

    public WalletException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public Code getCode() { return code; }
}
