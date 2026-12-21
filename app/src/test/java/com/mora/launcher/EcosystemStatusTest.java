package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** N3 (v1.85): kernel/modul status + backup ecosystemStatus. */
public class EcosystemStatusTest {

    @Test
    public void kernelLabelParsesProcVersion() {
        assertEquals("4.14.357-reforge · Android 16",
                EcosystemStatus.kernelLabel(
                        "Linux version 4.14.357-reforge (gcc) #1",
                        "ignored", "16"));
        assertEquals("5.10 · Android 16",
                EcosystemStatus.kernelLabel(null, "5.10", "16"));
        assertEquals("tidak tersedia · Android 16",
                EcosystemStatus.kernelLabel("", null, "16"));
    }

    @Test
    public void moduleStatusFindsByNameAndReportsId() {
        java.util.List<String[]> mods = Arrays.asList(
                new String[]{"privacy_shield", "Mora Privacy Shield",
                        "v3.11.3", "Mora", "0", "0"},
                new String[]{"mora_audio_suite", "Mora Audio Suite",
                        "3.29.1", "Mora", "1", "0"});
        assertEquals("Mora Privacy Shield v3.11.3 · id privacy_shield · aktif",
                EcosystemStatus.moduleStatus(mods, "shield"));
        assertTrue(EcosystemStatus.moduleStatus(mods, "audio")
                .endsWith("· nonaktif"));
        assertNull(EcosystemStatus.moduleStatus(mods, "network"));
        assertNull(EcosystemStatus.moduleStatus(
                Collections.<String[]>emptyList(), "shield"));
    }

    @Test
    public void ecosystemStatusBackup() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\necosystemStatus=b:true\n");
        assertNull(r.error);
        assertEquals(Boolean.TRUE, r.parsed.get("ecosystemStatus"));
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\necosystemStatus=i:1\n").error);
        // Backup lama tanpa kunci ini tetap diterima.
        assertNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error);
    }
}
