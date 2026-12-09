package lab.wallet;

import lab.wallet.exception.WalletException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

/**
 * 스레드 N개를 출발선(startLatch)에 세워 두고 한 번에 출발시킨다.
 * 화면에서 버튼을 연타하거나, 여러 서버가 같은 지갑을 동시에 건드리는 상황을 흉내 낸다.
 */
public final class ConcurrentRunner {

    public record Result(int success, Map<WalletException.Code, Integer> failures, List<Throwable> unexpected) {
        public int failureCount(WalletException.Code code) {
            return failures.getOrDefault(code, 0);
        }
    }

    private ConcurrentRunner() {}

    public static Result run(int threads, IntConsumer task) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        Map<WalletException.Code, Integer> failures = new ConcurrentHashMap<>();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < threads; i++) {
            final int n = i;
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    task.accept(n);
                    success.incrementAndGet();
                } catch (WalletException e) {
                    failures.merge(e.getCode(), 1, Integer::sum);
                } catch (Throwable t) {
                    unexpected.add(t);
                } finally {
                    done.countDown();
                }
            });
        }
        ready.await();
        start.countDown();
        if (!done.await(60, TimeUnit.SECONDS)) {
            throw new IllegalStateException("시간 안에 끝나지 않았습니다");
        }
        pool.shutdown();
        return new Result(success.get(), Map.copyOf(failures), List.copyOf(unexpected));
    }
}
