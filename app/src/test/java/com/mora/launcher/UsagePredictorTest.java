package com.mora.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** N4 (v1.90): blok waktu, skor prediksi, backup toggle saja. */
public class UsagePredictorTest {

    private static Calendar cal(int dow, int hour) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_WEEK, dow);
        c.set(Calendar.HOUR_OF_DAY, hour);
        return c;
    }

    @Test
    public void blocksWeekdayVsWeekend() {
        // Senin 08:00 = blok 2 hari kerja; Sabtu 08:00 = blok 8.
        assertEquals(2, UsagePredictor.blockFor(
                cal(Calendar.MONDAY, 8)));
        assertEquals(8, UsagePredictor.blockFor(
                cal(Calendar.SATURDAY, 8)));
        assertEquals(0, UsagePredictor.blockFor(
                cal(Calendar.WEDNESDAY, 0)));
        assertEquals(11, UsagePredictor.blockFor(
                cal(Calendar.SUNDAY, 23)));
    }

    @Test
    public void parseEncodeRoundTripAndRejectBad() {
        List<UsagePredictor.Entry> entries = UsagePredictor.parse(
                "com.a/.Main#0|2|5|1000;com.b/.Main#0|8|3|2000");
        assertEquals(2, entries.size());
        assertEquals(entries.size(),
                UsagePredictor.parse(
                        UsagePredictor.encode(entries)).size());
        assertTrue(UsagePredictor.parse(null).isEmpty());
        assertTrue(UsagePredictor.parse("").isEmpty());
        // Blok di luar rentang / jumlah nol / rusak dibuang.
        assertTrue(UsagePredictor.parse(
                "x|99|1|1;y|1|0|1;rusak").isEmpty());
    }

    @Test
    public void scorePrefersCurrentBlockAndRecency() {
        long now = 100L * 24 * 60 * 60 * 1000L;
        List<UsagePredictor.Entry> entries = UsagePredictor.parse(
                "pagi/.A#0|2|5|" + now
                        + ";malam/.B#0|5|5|" + now
                        + ";lama/.C#0|2|5|" + (now - 60L * 86400000L));
        double pagi = UsagePredictor.score(entries, "pagi/.A#0",
                2, now, 5, 0);
        double malam = UsagePredictor.score(entries, "malam/.B#0",
                2, now, 5, 0);
        double lama = UsagePredictor.score(entries, "lama/.C#0",
                2, now, 5, 0);
        assertTrue(pagi > malam);
        assertTrue(pagi > lama);
        // UsageStats memperkaya skor.
        assertTrue(UsagePredictor.score(entries, "malam/.B#0",
                2, now, 5, 50) > malam);
    }

    @Test
    public void rankedKeysHiddenExcluded() {
        // Tanpa data blok dan tanpa cache usage: kosong, jalur
        // lama (tersering) yang mengisi saran.
        Map<String, Integer> counts = new HashMap<>();
        counts.put("com.a/.Main#0", 10);
        assertTrue(UsagePredictor.rankedKeys(
                new FakePrefs(), counts, Collections.emptySet(),
                System.currentTimeMillis(), 8).isEmpty());
    }

    @Test
    public void backupTogglesOnlyDataNotIncluded() {
        CoreLogic.BackupParse r = CoreLogic.parseBackup(
                "# Mora Launcher backup\npredictByHour=b:true\n"
                        + "usageInsight=b:true\n");
        assertEquals(Boolean.TRUE, r.parsed.get("predictByHour"));
        assertEquals(Boolean.TRUE, r.parsed.get("usageInsight"));
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\npredictByHour=i:1\n").error);
        // Data hitungan blok tidak ikut backup: kunci asing.
        assertNotNull(CoreLogic.parseBackup(
                "# Mora Launcher backup\npredictData=s:x\n").error);
        // Backup lama tanpa kunci ini tetap diterima.
        assertTrue(CoreLogic.parseBackup(
                "# Mora Launcher backup\ncols=i:5\n").error == null);
    }

    @Test
    public void formatDuration() {
        assertEquals("<1 mnt", UsagePredictor.formatDuration(30000));
        assertEquals("45 mnt", UsagePredictor.formatDuration(45 * 60000L));
        assertEquals("2 j 05 mnt",
                UsagePredictor.formatDuration(125 * 60000L));
    }

    /** SharedPreferences palsu minimal untuk rankedKeys kosong. */
    private static final class FakePrefs
            implements android.content.SharedPreferences {
        private final Map<String, Object> map = new HashMap<>();
        public Map<String, ?> getAll() { return map; }
        public String getString(String k, String d) {
            Object v = map.get(k);
            return v instanceof String ? (String) v : d;
        }
        public java.util.Set<String> getStringSet(String k,
                java.util.Set<String> d) { return d; }
        public int getInt(String k, int d) { return d; }
        public long getLong(String k, long d) { return d; }
        public float getFloat(String k, float d) { return d; }
        public boolean getBoolean(String k, boolean d) { return d; }
        public boolean contains(String k) { return map.containsKey(k); }
        public Editor edit() { throw new UnsupportedOperationException(); }
        public void registerOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }
        public void unregisterOnSharedPreferenceChangeListener(
                OnSharedPreferenceChangeListener l) { }
    }
}
