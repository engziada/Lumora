package com.firestick.aura.launcher.manager;

import com.firestick.aura.launcher.model.IptvChannel;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class AppUsageTest {
    @Test public void sumsTrafficAcrossBucketsAndNetworksAndRanksByBothDirections() {
        Map<Integer, AppUsage.Entry> entries = new HashMap<>();
        AppUsage.add(entries, 1, 200, 2);
        AppUsage.add(entries, 2, 10, 80);
        AppUsage.add(entries, 2, 0, 140);
        AppUsage.add(entries, 3, 0, 0);
        AppUsage.Report report = new AppUsage.Report();
        AppUsage.rank(report, entries);
        assertEquals(432L, report.total);
        assertEquals(2, report.rows.size());
        assertEquals(2, report.rows.get(0).uid);
        assertEquals(220, report.rows.get(0).tx);
    }

    @Test public void trustedAdultRowsMustComeFromActualPlutoLineup() {
        IptvChannel p = FastGuide.row(FastGuide.PLUTO, "gb", "a", "Late", "", "18+", "");
        IptvChannel b = FastGuide.row(FastGuide.SAMSUNG, "us", "b", "Public", "", "News", "");
        List<IptvChannel> rows = Arrays.asList(p, b);
        assertEquals(Collections.singletonList(b), IptvRepository.restrictedPolicy(rows, false, true));
        assertEquals(rows, IptvRepository.restrictedPolicy(rows, true, true));
        assertEquals(rows, IptvRepository.restrictedPolicy(rows, false, false));
    }
}
