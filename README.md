# prepaid-wallet-lab — 선불 지갑 동시성·멱등성·정산·대사 실습

선불 지갑의 충전·사용·환불과 일별 정산·대사를 작게 구현했습니다.
**"동시에 요청이 몰려도 돈이 틀리지 않는가"** 를 테스트로 확인하는 데 목적이 있습니다.
기능을 많이 넣기보다는, 결제 원장에서 자주 생기는 사고 네 가지를 재현하고 막는 쪽에 집중했습니다.

> 학습 목적의 개인 실습 프로젝트입니다. 실서비스 코드가 아닙니다.

## 기술 스택

Java 21 · Spring Boot 3.3 · MyBatis 3 · H2(인메모리) · JUnit 5 / AssertJ

## 다룬 문제와 해결 방법

| # | 사고 상황 | 막은 방법 | 코드 위치 |
|---|---|---|---|
| 1 | 잔액 10,000원에 결제 100건이 동시에 오면 잔액보다 많이 승인된다(갱신 손실) | 잔액을 자바에서 계산해 덮어쓰지 않는다. `UPDATE … SET balance = balance - ? WHERE balance >= ?` 한 문장으로 확인과 차감을 같이 하고, 영향받은 행이 0이면 잔액 부족으로 처리한다. DB에도 `CHECK (balance >= 0)`를 걸어 둔다 | `WalletMapper.xml` `decreaseBalanceIfEnough` |
| 2 | 타임아웃이 난 클라이언트가 같은 충전 요청을 다시 보내 두 번 충전된다 | `Idempotency-Key`를 거래 원장에 `UNIQUE`로 저장한다. 순서대로 온 재시도는 먼저 조회해서 처음 결과를 돌려주고, 동시에 온 중복은 UNIQUE 제약에 걸려 롤백된다 | `WalletService.findReplay`, `insertTxOnce` |
| 3 | 같은 결제에 대한 부분 환불이 동시에 와서 원래 결제 금액보다 많이 환불된다 | 원거래 행을 `SELECT … FOR UPDATE`로 잠근 뒤 "이미 환불한 금액 + 이번 금액 ≤ 원거래 금액"을 확인한다. DB에도 `CHECK (refunded_amount <= amount)` | `WalletService.refund` |
| 4 | 잔액 부족으로 실패했는데 거래 기록만 남아 원장과 잔액이 어긋난다 | 거래 기록 → 잔액 차감을 한 `@Transactional` 안에서 하고, 실패하면 예외(RuntimeException)로 전체를 롤백한다 | `WalletService.use` |

정산·대사도 넣었습니다.

- **일별 정산**: 가맹점별로 `사용 − 환불 = 정산액`을 집계합니다. 그날 결과를 지우고 다시 넣기 때문에 **몇 번을 다시 돌려도 결과가 같습니다**(배치 재실행 안전).
- **대사**: 외부(PG·가맹점) 거래내역과 내부 원장을 거래키로 맞춰 봅니다. **우리한테만 있는 건 / 외부에만 있는 건 / 금액이 다른 건**을 SQL 한 번(`LEFT JOIN` 양방향 + `UNION ALL`)으로 뽑습니다.

## 테스트 결과

스레드 N개를 출발선(`CountDownLatch`)에 세워 두고 한 번에 출발시키는 방식으로 동시 요청을 흉내 냈습니다(`ConcurrentRunner`).

```
[조건부 UPDATE] 성공 10 / 잔액부족 90 / 예상못한 오류 0, 최종 잔액 0
[멱등키]       성공(처음 처리 + 재시도 응답) 2 / 중복 차단 8 / 예상못한 오류 0   → 원장 1건, 충전 1번만 반영
[동시 환불]    성공 1 / 원금초과 차단 4 / 예상못한 오류 0
[나쁜 예]      잔액 10,000원인데 결제 95건(95,000원)이 승인됨, 최종 잔액 0원 → 원장-잔액 차이 -85,000원
[대사]         AMOUNT_MISMATCH a2 내부=20000 외부=19000
               ONLY_INTERNAL   b1 내부=10000 외부=null
               ONLY_EXTERNAL   x9 내부=null  외부=7000

Tests run: 10, Failures: 0, Errors: 0
```

- **[나쁜 예]** 는 비교용으로 일부러 만든 "읽고 → 자바에서 빼고 → 덮어쓰기" 방식입니다(`WalletService.useNaive`). 동시 요청에서 서로의 차감을 덮어써서, 잔액이 10,000원인데 수만 원어치 결제가 승인됩니다. 몇 건이 새는지는 실행할 때마다 다릅니다(37건, 95건 등).
- **[멱등키]** 의 성공 건수(2~3)는 타이밍에 따라 바뀝니다. 먼저 끝난 요청을 본 재시도는 "처음 결과 그대로 응답"으로 성공하고, 거의 동시에 들어온 요청은 UNIQUE 제약에 막힙니다. 어느 경우든 **원장 1건, 충전 1번**은 항상 같습니다.

| 테스트 | 확인하는 것 |
|---|---|
| `concurrentUse_conditionalUpdate` | 100건 동시 결제 → 정확히 10건 성공, 잔액 0, 충전합 − 사용합 = 잔액 |
| `concurrentUse_naiveLostUpdate` | 나쁜 예에서 원장과 잔액이 어긋나는 것을 출력 |
| `concurrentCharge_sameIdempotencyKey` | 같은 키 동시 충전 10건 → 원장 1건, 잔액 1번만 증가 |
| `sequentialRetry_returnsSameResult` | 같은 키로 다시 보내면 같은 거래 ID를 돌려줌 |
| `sameKeyDifferentAmount_rejected` | 같은 키인데 금액이 다르면 거절 |
| `concurrentRefund_neverExceedsOrigin` | 10,000원 결제에 7,000원 환불 5건 동시 → 1건만 성공 |
| `partialRefunds` | 3,000 + 7,000 부분 환불은 되고, 1원 더는 막힘 |
| `insufficientBalance_rollsBackTxRow` | 잔액 부족 시 먼저 넣은 거래 기록까지 롤백 |
| `settle_isRerunnable` | 가맹점별 정산액, 두 번 돌려도 결과 같음 |
| `reconcile_findsThreeKindsOfMismatch` | 누락·초과·금액불일치 3건을 정확히 찾음 |

## 실행 방법

```bash
# JDK 21, Maven 필요
mvn test               # 테스트 실행
mvn spring-boot:run    # API 서버 실행 (localhost:8080)
```

```bash
curl -X POST localhost:8080/api/wallets -H "Content-Type: application/json" -d '{"userId":"u1"}'
curl -X POST localhost:8080/api/wallets/1/charge -H "Idempotency-Key: c-001" -H "Content-Type: application/json" -d '{"amount":10000}'
curl -X POST localhost:8080/api/wallets/1/use -H "Idempotency-Key: u-001" -H "Content-Type: application/json" -d '{"amount":3000,"merchantId":"M001"}'
curl -X POST localhost:8080/api/tx/2/refund -H "Idempotency-Key: r-001" -H "Content-Type: application/json" -d '{"amount":1000}'
curl -X POST localhost:8080/api/settlements/2026-12-10
curl localhost:8080/api/reconcile/2026-12-10
```

잔액 부족·중복 요청·환불 초과는 `409 Conflict`와 `{"code": "...", "message": "..."}`로 응답합니다.

## 왜 이렇게 했는지 (설계 메모)

- **`synchronized`를 쓰지 않은 이유**: 서버(WAS)가 2대 이상이면 JVM 안의 잠금은 다른 서버의 요청을 막지 못합니다. 모든 서버가 같이 보는 DB에서 막아야 합니다.
- **결제는 조건부 UPDATE, 환불은 FOR UPDATE로 나눈 이유**: 결제는 "잔액 ≥ 금액"이라는 조건 하나라서 UPDATE 한 문장으로 끝납니다. 환불은 원거래를 읽어서 여러 조건(원거래 종류, 남은 환불 가능액)을 확인한 뒤 두 테이블을 고쳐야 해서, 읽는 순간부터 행을 잠갔습니다.
- **낙관적 락(version 컬럼)을 쓰지 않은 이유**: 같은 지갑에 충돌이 자주 나는 상황(이벤트 결제 몰림)에서는 실패 → 재시도가 반복됩니다. 충돌이 드문 데이터(예: 회원 정보 수정)라면 낙관적 락이 더 가볍습니다.
- **멱등키를 조회 + UNIQUE 두 겹으로 둔 이유**: 조회만 하면 동시에 들어온 두 요청이 둘 다 "없음"을 보고 통과합니다. UNIQUE만 두면 순서대로 온 정상 재시도도 에러가 됩니다. 그래서 순차 재시도는 조회로 처음 결과를 돌려주고, 동시 중복은 UNIQUE로 막습니다.
- **정산을 "지우고 다시 넣기"로 한 이유**: 배치가 중간에 실패하거나 원장이 정정되면 다시 돌려야 합니다. 누적(+=) 방식은 다시 돌리면 두 배가 됩니다.

## 한계 (실서비스라면 더 필요한 것)

- H2 인메모리 DB로 검증했습니다. MySQL·PostgreSQL은 격리 수준과 잠금 방식이 달라서 같은 테스트를 다시 확인해야 합니다. 예를 들어 PostgreSQL은 UNIQUE 위반이 나면 그 트랜잭션 안에서 더 이상 쿼리를 못 합니다.
- 동시에 들어온 중복 요청은 지금은 `409 DUPLICATE_REQUEST`로 돌려보냅니다. 실서비스라면 "처리 중" 상태를 따로 두고, 끝나면 처음 결과를 돌려주는 방식이 더 친절합니다.
- 외부 PG 호출이 없습니다. 실제로는 "우리 DB는 성공, PG는 타임아웃" 같은 상태 불일치가 가장 어렵고, 이것을 잡는 게 대사입니다.
- 정산 금액에 수수료·부가세·지급 주기가 없습니다.
- 잔액이 한 행에 몰리는 구조라서 같은 지갑에 초당 요청이 아주 많으면 잠금 대기가 길어집니다.
