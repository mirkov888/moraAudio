package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** T.3 hapus massal / pilih banyak (v1.66). */
public class BulkSelectTest {

    @Test public void targetsDedupePreserveOrder() {
        List<String> out = CoreLogic.bulkUninstallTargets(
                Arrays.asList("com.b", "com.a", "com.b", "com.c"),
                Collections.emptySet(), "com.mora.launcher");
        assertEquals(Arrays.asList("com.b", "com.a", "com.c"), out);
    }

    @Test public void targetsSkipSystemAndOwn() {
        List<String> out = CoreLogic.bulkUninstallTargets(
                Arrays.asList("com.android.settings", "com.a",
                        "com.mora.launcher", "com.b"),
                new HashSet<>(Arrays.asList("com.android.settings")),
                "com.mora.launcher");
        assertEquals(Arrays.asList("com.a", "com.b"), out);
    }

    @Test public void targetsAllSystemEmpty() {
        List<String> out = CoreLogic.bulkUninstallTargets(
                Arrays.asList("com.android.settings"),
                new HashSet<>(Arrays.asList("com.android.settings")),
                "com.mora.launcher");
        assertTrue(out.isEmpty());
    }

    @Test public void targetsNullAndBlankSafe() {
        assertTrue(CoreLogic.bulkUninstallTargets(
                null, null, "com.mora.launcher").isEmpty());
        assertEquals(Arrays.asList("com.a"),
                CoreLogic.bulkUninstallTargets(
                        Arrays.asList(null, "", "com.a"),
                        null, null));
    }
}
