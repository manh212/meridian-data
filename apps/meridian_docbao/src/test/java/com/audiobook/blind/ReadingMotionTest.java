package com.audiobook.blind;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReadingMotionTest {
    @Test public void playbackAndDisplayGate() {
        assertFalse(ReadingMotion.enabled(0, false, true, false));
        assertFalse(ReadingMotion.enabled(1, true, true, false));
        assertTrue(ReadingMotion.enabled(1, false, true, false));
        assertTrue(ReadingMotion.enabled(2, true, true, false));
        assertFalse(ReadingMotion.enabled(2, false, false, false));
        assertFalse(ReadingMotion.enabled(2, false, true, true));
    }

    private boolean shake(ReadingMotion motion, long time, int level, float force) {
        assertFalse(motion.sample(time, 0, 0, 9.81f, level));
        assertFalse(motion.sample(time + 20, force, 0, 9.81f, level));
        return motion.sample(time + 120, -force, 0, 9.81f, level);
    }

    @Test public void oneReversalAndTwoSecondCooldown() {
        ReadingMotion m = new ReadingMotion();
        assertTrue(shake(m, 5000000000L, 1, 17));
        assertFalse(shake(m, 5000000800L, 1, 25));
        assertTrue(shake(m, 5000002200L, 1, 19));
    }

    @Test public void liftStepsAndStalePeaksDoNotSkip() {
        ReadingMotion m = new ReadingMotion();
        for (int t = 0; t < 2000; t += 20)
            assertFalse(m.sample(t, 1, 2, t % 500 < 250 ? 7 : 13, 0));
        assertFalse(m.sample(2020, 25, 0, 10, 1));
        assertFalse(m.sample(2040, -25, 0, 10, 1));
        assertFalse(m.sample(2520, -25, 0, 10, 1));
        m.reset();
        assertFalse(m.sample(2600, 25, 0, 10, 1));
    }

    @Test public void forceThresholdsAreOrdered() {
        assertTrue(shake(new ReadingMotion(), 0, 0, 11));
        assertFalse(shake(new ReadingMotion(), 0, 1, 11));
        assertTrue(shake(new ReadingMotion(), 0, 1, 16));
        assertFalse(shake(new ReadingMotion(), 0, 2, 16));
        assertTrue(shake(new ReadingMotion(), 0, 2, 23));
    }
}
