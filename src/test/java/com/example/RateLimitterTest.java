package com.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RateLimitterTest {

    /** テスト用の固定基準時刻。実時刻に依存しない。 */
    private static final long T0 = 1_000_000L;
    private static final long MINUTE = 60_000L;

    @Test
    void allowAccessTest() {
        // 10回目まではアクセスが許可されること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
    }

    @Test
    void denyAccessTest() {
        // 10回目まではアクセスが許可され、11回目はアクセスが拒否されること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        assertFalse(limitter.allowAccess("127.0.0.1", T0));
    }

    @Test
    void allowAccessFromTwoOrMoreAddressTest() {
        // 複数のアドレスからアクセスした場合に、別々にアクセス回数がカウントされること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.2", T0));
        }
    }

    @Test
    void denyAccessFromTwoOrMoreAddressTest() {
        // 複数のアドレスからアクセスした場合に、別々にアクセス回数の許可・拒否が判定されること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        assertFalse(limitter.allowAccess("127.0.0.1", T0));
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.2", T0));
        }
        assertFalse(limitter.allowAccess("127.0.0.2", T0));
    }

    @Test
    void oldAccessRemoveTest() {
        // タイムウィンドウが過ぎたアクセスは削除されること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        // 渡されたアクセス元以外からのアクセスも、タイムウィンドウが過ぎたら削除されること
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.2", T0));
        }
        assertTrue(limitter.allowAccess("127.0.0.1", T0 + MINUTE + 1));
        // 古いアクセスはキューから削除され、残るのは直前の1件だけであること
        assertEquals(1, limitter.accessList.size());
        // 空になったSetもMapから削除されること
        assertNull(limitter.accessMap.get("127.0.0.2"));
    }

    @Test
    void setLimitTest() {
        // タイムウィンドウとアクセス回数上限をコンストラクタで指定できること
        RateLimitter limitter = new RateLimitter(1000, 3);
        for (int i = 0; i < 3; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        assertFalse(limitter.allowAccess("127.0.0.1", T0));
        // ちょうど1ウィンドウ前のアクセスはまだカウントされること
        assertFalse(limitter.allowAccess("127.0.0.1", T0 + 1000));
        assertTrue(limitter.allowAccess("127.0.0.1", T0 + 1001));
    }

    @Test
    void exactWindowBoundaryIsStillCounted() {
        // ウィンドウ境界ちょうどのアクセスはまだカウントされ、1ミリ秒過ぎると外れること
        RateLimitter limitter = new RateLimitter(1000, 1);
        assertTrue(limitter.allowAccess("127.0.0.1", T0));
        assertFalse(limitter.allowAccess("127.0.0.1", T0 + 1000));
        assertTrue(limitter.allowAccess("127.0.0.1", T0 + 1001));
    }

    @Test
    void interleavedKeysAreCountedSeparately() {
        // キーが交互に現れても、各キーのカウントは独立していること
        RateLimitter limitter = new RateLimitter(1000, 2);
        assertTrue(limitter.allowAccess("a", T0));
        assertTrue(limitter.allowAccess("b", T0));
        assertTrue(limitter.allowAccess("a", T0));
        assertTrue(limitter.allowAccess("b", T0));
        assertFalse(limitter.allowAccess("a", T0));
        assertFalse(limitter.allowAccess("b", T0));
        assertEquals(4, limitter.accessList.size());

        // aがウィンドウを抜けると、aだけが残り、空になったbはMapから消えること
        assertTrue(limitter.allowAccess("a", T0 + 1001));
        assertEquals(1, limitter.accessList.size());
        assertNull(limitter.accessMap.get("b"));

        // bのカウントは独立して継続すること
        assertTrue(limitter.allowAccess("b", T0 + 1002));
        assertTrue(limitter.allowAccess("b", T0 + 1003));
        assertFalse(limitter.allowAccess("b", T0 + 1004));
    }

    @Test
    void deniedAccessDoesNotExtendTheBlock() {
        // 拒否されたアクセスはカウントされないため、ブロック時間は延びないこと
        RateLimitter limitter = new RateLimitter(1000, 1);
        assertTrue(limitter.allowAccess("a", T0));
        assertFalse(limitter.allowAccess("a", T0 + 900));
        assertTrue(limitter.allowAccess("a", T0 + 1001));
        assertEquals(1, limitter.accessList.size());
    }

    @Test
    void defaultConstructorUsesOneMinuteAndTenAccesses() {
        // デフォルトは60秒ウィンドウ・10回上限であること
        RateLimitter limitter = new RateLimitter();
        for (int i = 0; i < 10; i++) {
            assertTrue(limitter.allowAccess("127.0.0.1", T0));
        }
        assertFalse(limitter.allowAccess("127.0.0.1", T0));
        assertFalse(limitter.allowAccess("127.0.0.1", T0 + MINUTE));
        assertTrue(limitter.allowAccess("127.0.0.1", T0 + MINUTE + 1));
    }
}
