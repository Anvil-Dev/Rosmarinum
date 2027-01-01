package dev.anvilcraft.resource.rosmarinum.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class ControlSessionTest {
    @AfterEach
    void tearDown() {
        ControlSession.resetForTest();
    }

    @Test
    void runSyntheticSupportsNestingAndRestoresAfterException() {
        assertFalse(ControlSession.isSynthetic());
        int value = ControlSession.runSynthetic(() -> {
            assertTrue(ControlSession.isSynthetic());
            assertThrows(IllegalStateException.class, () -> ControlSession.runSynthetic(() -> {
                assertTrue(ControlSession.isSynthetic());
                throw new IllegalStateException("boom");
            }));
            assertTrue(ControlSession.isSynthetic());
            return 42;
        });
        assertEquals(42, value);
        assertFalse(ControlSession.isSynthetic());

        assertThrows(RuntimeException.class, () -> ControlSession.runSynthetic((Runnable) () -> {
            assertTrue(ControlSession.isSynthetic());
            throw new RuntimeException("outer");
        }));
        assertFalse(ControlSession.isSynthetic());
    }

    @Test
    void firstSyntheticMoveSnapsWithoutFlyingFromOrigin() {
        ControlSession.onSyntheticMove(180d, 95d);
        assertTrue(ControlSession.hasCursorPosition());
        assertEquals(180d, ControlSession.renderX());
        assertEquals(95d, ControlSession.renderY());
    }

    @Test
    void advanceStepSmoothlyInterpolatesAndClampsLargeDt() {
        ControlSession.activateForTest(100d, 50d);
        ControlSession.onSyntheticMove(200d, 150d);
        ControlSession.advanceStep(10d);

        // 10s 必须被限幅到 0.1s，因此位置朝目标大幅推进但尚未一步跳至终点。
        double x = ControlSession.renderX();
        double y = ControlSession.renderY();
        assertTrue(x > 180d && x < 200d, "unexpected renderX=" + x);
        assertTrue(y > 130d && y < 150d, "unexpected renderY=" + y);
        assertTrue(ControlSession.timeSeconds() <= 0.1001f);
        assertTrue(ControlSession.visibility() > 0.35f && ControlSession.visibility() <= 1f);

        for (int i = 0; i < 20; i++) {
            ControlSession.advanceStep(0.05d);
        }
        assertEquals(200d, ControlSession.renderX());
        assertEquals(150d, ControlSession.renderY());
        assertEquals(1f, ControlSession.visibility());
    }

    @Test
    void pressPulseAndScrollPulseProgressAndReset() {
        ControlSession.activateForTest(120d, 80d);
        ControlSession.onSyntheticPress(130d, 90d);
        assertTrue(ControlSession.pulseProgress() > 0f);
        JsonObject status = ControlSession.statusJson();
        assertTrue(status.get("active").getAsBoolean());
        assertTrue(status.get("pressed").getAsBoolean());
        assertTrue(status.get("has_position").getAsBoolean());

        ControlSession.advanceStep(0.1d);
        assertTrue(ControlSession.pressAmount() > 0.9f);
        float midPulse = ControlSession.pulseProgress();
        assertTrue(midPulse > 0.1f && midPulse < 1f);

        ControlSession.onSyntheticRelease();
        for (int i = 0; i < 10; i++) {
            ControlSession.advanceStep(0.05d);
        }
        assertEquals(0f, ControlSession.pressAmount());
        assertEquals(0f, ControlSession.pulseProgress());
        assertFalse(ControlSession.statusJson().get("pressed").getAsBoolean());

        ControlSession.onSyntheticScroll(140d, 100d);
        assertEquals(1f, ControlSession.scrollPulse());
        ControlSession.advanceStep(0.1d);
        assertTrue(ControlSession.scrollPulse() > 0f && ControlSession.scrollPulse() < 1f);
        for (int i = 0; i < 10; i++) {
            ControlSession.advanceStep(0.05d);
        }
        assertEquals(0f, ControlSession.scrollPulse());
    }
}
