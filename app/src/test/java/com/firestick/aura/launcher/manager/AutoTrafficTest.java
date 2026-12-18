package com.firestick.aura.launcher.manager;

import org.junit.Test;
import static org.junit.Assert.*;

public class AutoTrafficTest {
    @Test public void guidePlaybackRequiresEveryCondition() {
        for (int flags = 0; flags < 32; flags++) {
            assertEquals("flags " + flags, flags == 7, AutoTraffic.allowGuidePreview(
                    (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0,
                    (flags & 8) != 0, (flags & 16) != 0));
        }
    }

    @Test public void guideTimeoutSurvivesRefocusAndNeverRunsNegative() {
        assertEquals(120000L, AutoTraffic.guideRemaining(100, 100));
        assertEquals(1L, AutoTraffic.guideRemaining(100, 120099));
        assertEquals(0L, AutoTraffic.guideRemaining(100, 120100));
        assertEquals(0L, AutoTraffic.guideRemaining(100, 200100));
    }

    @Test public void previewLimitIsFifteenSeconds() {
        assertEquals(15000, AutoTraffic.PREVIEW_MS);
    }
}
