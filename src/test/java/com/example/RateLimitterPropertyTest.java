package com.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

class RateLimitterPropertyTest {

    /** 失敗を再現できるよう、乱数シードを固定する。 */
    private static final long SEED = 20261227L;
    private static final int SCENARIOS = 2000;
    /** テスト用の固定基準時刻。実時刻に依存しない。 */
    private static final long T0 = 1_000_000L;

    @Test
    void matchesOracleForNonDecreasingTimestamps() {
        for (int scenario = 0; scenario < SCENARIOS; scenario++) {
            long scenarioSeed = SEED + scenario;
            Random random = new Random(scenarioSeed);

            long window = random.nextInt(12);
            int limit = 1 + random.nextInt(4);
            int keyCount = 1 + random.nextInt(4);
            int eventCount = 1 + random.nextInt(25);
            long time = random.nextInt(5);

            RateLimitter limiter = new RateLimitter(window, limit);
            Oracle oracle = new Oracle(window, limit);

            StringBuilder trace = new StringBuilder();
            trace.append("scenarioSeed=").append(scenarioSeed)
                    .append(" window=").append(window)
                    .append(" limit=").append(limit)
                    .append(" keyCount=").append(keyCount)
                    .append('\n');

            for (int i = 0; i < eventCount; i++) {
                time += random.nextInt(4);
                String key = "k" + random.nextInt(keyCount);

                boolean expected = oracle.allow(key, time);
                boolean actual = limiter.allowAccess(key, time);

                trace.append(i).append(": allowAccess(\"").append(key)
                        .append("\", ").append(time).append(") -> ").append(actual)
                        .append(" expected=").append(expected).append('\n');

                assertEquals(expected, actual, trace.toString());
                assertEquals(oracle.retained(), limiter.accessList.size(), trace.toString());
            }
        }
    }

    @Test
    void outOfOrderTimestampIsDenied() {
        // 古い時刻の呼び出しは、上限を保つため拒否される。
        RateLimitter limiter = new RateLimitter(2, 2);
        List<String> acceptedKeys = new ArrayList<>();
        List<Long> acceptedTimes = new ArrayList<>();

        assertTrue(allow(limiter, acceptedKeys, acceptedTimes, "k", 0));
        assertTrue(allow(limiter, acceptedKeys, acceptedTimes, "k", 0));
        assertTrue(allow(limiter, acceptedKeys, acceptedTimes, "k", 3));
        assertFalse(allow(limiter, acceptedKeys, acceptedTimes, "k", 0));

        assertEquals(List.of(0L, 0L, 3L), acceptedTimes);
        assertWithinWindow(acceptedKeys, acceptedTimes, 2, 2);
    }

    @Test
    void clockStepBackIsDeniedUntilItCatchesUp() {
        // 時計が巻き戻ると、時計が最大時刻に追いつくまでアクセスは拒否される。
        // 上限には余裕があるため、拒否の理由は高水位だけになる。
        RateLimitter limiter = new RateLimitter(1000, 2);
        assertTrue(limiter.allowAccess("a", T0 + 1000));
        assertFalse(limiter.allowAccess("a", T0 + 999));
        assertFalse(limiter.allowAccess("b", T0 + 500));
        assertTrue(limiter.allowAccess("a", T0 + 2001));
        assertEquals(1, limiter.accessList.size());
    }

    @Test
    void matchesOracleWhenTimestampsGoBackwards() {
        for (int scenario = 0; scenario < SCENARIOS; scenario++) {
            long scenarioSeed = SEED + scenario;
            Random random = new Random(scenarioSeed);

            long window = 1 + random.nextInt(10);
            int limit = 1 + random.nextInt(4);
            int keyCount = 1 + random.nextInt(3);
            int eventCount = 2 + random.nextInt(20);

            long[] times = new long[eventCount];
            String[] keys = new String[eventCount];
            long time = random.nextInt(5);
            for (int i = 0; i < eventCount; i++) {
                time += random.nextInt(3);
                times[i] = time;
                keys[i] = "k" + random.nextInt(keyCount);
            }
            // 隣接する時刻を1/3の確率で入れ替え、さらに1/5の確率で時刻を巻き戻す。
            for (int i = 0; i + 1 < eventCount; i++) {
                if (random.nextInt(3) == 0) {
                    long tmp = times[i];
                    times[i] = times[i + 1];
                    times[i + 1] = tmp;
                }
            }
            for (int i = 0; i < eventCount; i++) {
                if (random.nextInt(5) == 0) {
                    times[i] -= 1 + random.nextInt((int) window + 2);
                }
            }

            RateLimitter limiter = new RateLimitter(window, limit);
            Oracle oracle = new Oracle(window, limit);

            StringBuilder trace = new StringBuilder();
            trace.append("scenarioSeed=").append(scenarioSeed)
                    .append(" window=").append(window)
                    .append(" limit=").append(limit)
                    .append(" keyCount=").append(keyCount)
                    .append('\n');

            List<String> acceptedKeys = new ArrayList<>();
            List<Long> acceptedTimes = new ArrayList<>();
            for (int i = 0; i < eventCount; i++) {
                boolean expected = oracle.allow(keys[i], times[i]);
                boolean actual = limiter.allowAccess(keys[i], times[i]);

                trace.append(i).append(": allowAccess(\"").append(keys[i])
                        .append("\", ").append(times[i]).append(") -> ").append(actual)
                        .append(" expected=").append(expected).append('\n');

                assertEquals(expected, actual, trace.toString());
                assertEquals(oracle.retained(), limiter.accessList.size(), trace.toString());

                if (actual) {
                    acceptedKeys.add(keys[i]);
                    acceptedTimes.add(times[i]);
                }
            }

            for (int i = 1; i < acceptedTimes.size(); i++) {
                assertTrue(acceptedTimes.get(i - 1) <= acceptedTimes.get(i), trace.toString());
            }
            assertWithinWindow(acceptedKeys, acceptedTimes, window, limit);
        }
    }

    private static boolean allow(RateLimitter limiter, List<String> acceptedKeys, List<Long> acceptedTimes,
            String key, long time) {
        boolean accepted = limiter.allowAccess(key, time);
        if (accepted) {
            acceptedKeys.add(key);
            acceptedTimes.add(time);
        }
        return accepted;
    }

    /**
     * キーごとに、受け入れ済みの各時刻 t が [t - window, t] に上限を超える件数を持つとき失敗する。
     */
    private static void assertWithinWindow(List<String> acceptedKeys, List<Long> acceptedTimes,
            long window, int limit) {
        for (int i = 0; i < acceptedTimes.size(); i++) {
            long t = acceptedTimes.get(i);
            long count = 0;
            for (int j = 0; j < acceptedTimes.size(); j++) {
                if (acceptedKeys.get(j).equals(acceptedKeys.get(i))
                        && acceptedTimes.get(j) >= t - window && acceptedTimes.get(j) <= t) {
                    count++;
                }
            }
            assertTrue(count <= limit, "t=" + t + " count=" + count + " limit=" + limit);
        }
    }

    /**
     * スライディングウィンドウの仕様を素直に実装した参照モデル。
     * 処理済みの最大時刻より古い時刻は拒否する。
     * 各イベントの時刻 t で、まず全キーから t - window より古い時刻を捨て、
     * その後に対象キーの保持数が上限以上なら拒否、そうでなければ時刻を追加して許可する。
     */
    private static final class Oracle {
        private final long window;
        private final int limit;
        private final Map<String, List<Long>> accepted = new HashMap<>();
        private long watermark = Long.MIN_VALUE;

        Oracle(long window, int limit) {
            this.window = window;
            this.limit = limit;
        }

        boolean allow(String key, long time) {
            if (time < watermark) {
                return false;
            }
            watermark = time;
            for (List<Long> times : accepted.values()) {
                times.removeIf(x -> x < time - window);
            }
            List<Long> times = accepted.computeIfAbsent(key, k -> new ArrayList<>());
            if (times.size() >= limit) {
                return false;
            }
            times.add(time);
            return true;
        }

        int retained() {
            int total = 0;
            for (List<Long> times : accepted.values()) {
                total += times.size();
            }
            return total;
        }
    }
}
