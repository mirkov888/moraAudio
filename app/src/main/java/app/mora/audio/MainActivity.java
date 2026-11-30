// Mora Audio Suite - made by Mora & Claude Code
package app.mora.audio;

import android.app.Activity;
import android.media.AudioManager;
import android.media.AudioDeviceInfo;
import android.media.AudioPlaybackConfiguration;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Mora Audio: a root app that drives the Mora Audio Suite module (same scripts the module WebUI uses). */
public class MainActivity extends Activity {
    private static final int BG = 0xFF0B0F14;
    private static final int CARD = 0xFF141A22;
    private static final int CARD2 = 0xFF1B232D;
    private static final int TEXT = 0xFFEAF0F6;
    private static final int MUTED = 0xFF8794A3;
    private static final int ACCENT = 0xFF3DD6C6;
    private static final int ACCENT2 = 0xFF7C9CFF;
    private static final int BAD = 0xFFFF6B6B;
    private static final int OK = 0xFF5BD68A;
    private static final int WARN = 0xFFFFC857;

    private static final String[] MODES = {"audiophile", "movie", "power_saver"};
    private static final String[] MODE_TITLES = {"Musik", "Film", "Hemat"};
    private static final String[] MODE_DESC = {
        "Hi-Res jernih untuk musik dan DAC/IEM.",
        "Dialog jelas dan ruang suara lebih luas.",
        "Efek ringan, hemat baterai."};
    private static final String[] TAB_NAMES = {"Beranda", "Suara", "Tuning", "Sistem"};

    // AutoEQ starter corrections (Harman-ish), 10-band at 31/62/125/250/500/1k/2k/4k/8k/16k Hz.
    // name, preamp dB, then 10 band values. Same dataset as the module WebUI.
    private static final String[][] AUTOEQ = {
        {"Moondrop Aria", "-3", "1.5 1 0.5 0 0 0.5 1 1.5 2 2.5"},
        {"Moondrop Chu II", "-4", "-2 -2.5 -2 -1 0 0.5 1 1 0.5 1"},
        {"Moondrop May", "-3", "-1 -1 -0.5 0 0 0 0.5 1 1 1.5"},
        {"Truthear Hexa", "-3", "2 1.5 0.5 0 0 0 0.5 0.5 1 1.5"},
        {"Truthear Zero (Red)", "-4", "-3 -3.5 -2.5 -1 0 0.5 1 1.5 1.5 2"},
        {"Truthear Nova", "-3", "-1 -1 -0.5 0 0 0 0.5 1 1.5 2"},
        {"7Hz Salnotes Zero", "-4", "1 0.5 0 0 -0.5 -1 -1.5 -2 -1 0"},
        {"7Hz Timeless", "-3", "1.5 1 0 0 0 0 0.5 1 1 1"},
        {"Tangzu Wan'er", "-3", "-0.5 -0.5 0 0 0 0.5 1 1.5 2 2"},
        {"Tangzu Nezha", "-3", "-1 -1 -0.5 0 0 0 0.5 0.5 1 1.5"},
        {"KZ ZSN Pro X", "-5", "-3 -3 -2 -1 0 -0.5 -2 -3 -2 -1"},
        {"KZ EDX Pro", "-5", "-2 -2 -1 0 0 -0.5 -1.5 -2.5 -2 -1"},
        {"CCA CRA", "-4", "0 -0.5 -0.5 0 0 -0.5 -1.5 -2.5 -2 -0.5"},
        {"CCA Trio", "-3", "-1 -1 -0.5 0 0 0 0.5 0.5 0.5 1"},
        {"Simgot EW200", "-4", "0.5 0 0 0 -0.5 -1 -1.5 -2 -1.5 -0.5"},
        {"Kiwi Ears Cadenza", "-3", "-1 -1 -0.5 0 0 0 0.5 1 1 1.5"},
        {"Final E500", "-3", "1 0.5 0 0 0 0.5 1 1 0.5 1"},
        {"Sony MDR-EX15", "-4", "-2 -2 -1 0 0 0.5 1 1.5 2 2"},
        {"Sony WH-1000XM4", "-5", "-3 -3.5 -3 -2 -0.5 0.5 1.5 2 2.5 3"},
        {"Sony WH-1000XM5", "-4", "-2 -2.5 -2 -1 0 0.5 1 1.5 2 2.5"},
        {"Sennheiser HD600", "-4", "4 3 1.5 0.5 0 -0.5 -1.5 -0.5 1 2"},
        {"Sennheiser HD650", "-4", "3.5 2.5 1 0 0 0 -0.5 0.5 1.5 2"},
        {"Beyerdynamic DT770 Pro", "-5", "-1 -1.5 -1 0 0.5 1 0.5 -1 -3 -2"},
        {"Audio-Technica ATH-M50x", "-4", "-1 -1.5 -1 0 0 0 0.5 -0.5 -1.5 -1"},
        {"AirPods Pro 2", "-3", "-0.5 -0.5 0 0 0 0 0.5 0.5 1 1.5"},
        {"Samsung Galaxy Buds2 Pro", "-3", "-1 -1 -0.5 0 0 0 0.5 0.5 1 1.5"},
        {"Sony WF-1000XM5", "-4", "-2 -2 -1.5 -0.5 0 0.5 1 1.5 2 2"},
        {"Soundcore Liberty 4 NC", "-4", "-2.5 -2.5 -1.5 -0.5 0 0.5 1 1.5 1.5 2"}
    };
    private static final String[] ROUTES = {"speaker", "wired", "bt", "usb"};
    private static final String[] ROUTE_TITLES = {"Speaker internal", "Jack 3,5 mm", "Bluetooth", "USB DAC"};
    private Spinner autoeqSpinner, btCodecSpinner, btQualitySpinner, usbSpinner;
    private final Spinner[] routeSpinners = new Spinner[4];
    private TextView autoeqActive, convListView, outNowView, btNowView;
    private Switch abSwitch, outOnSwitch;

    private static String interp20(String ten) {
        String[] p = ten.trim().split("\\s+");
        double[] v = new double[10];
        for (int i = 0; i < 10 && i < p.length; i++) { try { v[i] = Double.parseDouble(p[i]); } catch (Exception e) { v[i] = 0; } }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            double pos = i * 9.0 / 19.0;
            int a = (int) Math.floor(pos), b = Math.min(9, a + 1);
            double f = pos - a;
            double val = Math.round((v[a] * (1 - f) + v[b] * f) * 10.0) / 10.0;
            if (i > 0) sb.append(' ');
            sb.append(val == Math.floor(val) ? String.valueOf((int) val) : String.valueOf(val));
        }
        return sb.toString();
    }

    /** A control bound to a field of the status JSON and a module config key. */
    private static final class Ctl {
        final String field, key, label, unit;
        final int min, step;
        TextView valueLabel;
        Ctl(String field, String key, String label, int min, int step, String unit) {
            this.field = field; this.key = key; this.label = label; this.min = min; this.step = step; this.unit = unit;
        }
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<View> pages = new ArrayList<>();
    private final TextView[] tabs = new TextView[4];
    private final View[] tabBars = new View[4];
    private final LinearLayout[] modeCards = new LinearLayout[3];
    private final List<View> bound = new ArrayList<>();

    private TextView heroTitle, heroSub, heroChip, statModule, statAndroid, statRys, statBass, statDriver, statMode, statAudioServer, statOutput;
    private TextView fixBtn, logView, nowTitle, nowArtist, nowState, nowOutput, nowQuality, mediaPermissionBtn;
    private long lastQualityRead;
    private final Handler liveHandler = new Handler(Looper.getMainLooper());
    private boolean livePolling;
    private final Runnable livePoll = new Runnable() { public void run() { if (livePolling) { refreshNowPlaying(); liveHandler.postDelayed(this, 1000); } } };
    private LinearLayout hero;
    private boolean binding;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(CARD);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        FrameLayout body = new FrameLayout(this);
        pages.add(page(body, buildHome()));
        pages.add(page(body, buildSound()));
        pages.add(page(body, buildTuning()));
        pages.add(page(body, buildSystem()));
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(buildTabBar(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
        setContentView(root);
        showTab(0);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (heroTitle != null) { refresh(); startLivePolling(); }
    }

    @Override
    protected void onPause() {
        super.onPause();
        livePolling = false;
        liveHandler.removeCallbacks(livePoll);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        livePolling = false;
        liveHandler.removeCallbacks(livePoll);
        io.shutdownNow();
    }

    // ------------------------------------------------------------------ pages
    private View page(FrameLayout parent, LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        content.setPadding(dp(16), dp(14), dp(16), dp(24));
        sv.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return sv;
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private LinearLayout buildHome() {
        LinearLayout c = column();
        ImageView banner = new ImageView(this);
        banner.setImageResource(R.drawable.mora_banner);
        banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
        banner.setContentDescription("Mora Audio banner");
        banner.setBackgroundColor(CARD);
        banner.setClipToOutline(true);
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(176));
        bannerLp.setMargins(0, 0, 0, dp(16));
        c.addView(banner, bannerLp);
        c.addView(label("Mora Audio", 28, TEXT, true));
        c.addView(label("Dengar lebih jernih, tonton lebih hidup", 13, MUTED, false));

        hero = column();
        hero.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF12453F, 0xFF1B2A5E});
        g.setCornerRadius(dp(24));
        hero.setBackground(g);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.setMargins(0, dp(16), 0, 0);
        hero.setLayoutParams(hlp);
        heroChip = label("VIPER4ANDROID", 11, ACCENT, true);
        heroChip.setLetterSpacing(0.12f);
        hero.addView(heroChip);
        heroTitle = label("Memeriksa driver...", 22, TEXT, true);
        heroTitle.setPadding(0, dp(6), 0, 0);
        hero.addView(heroTitle);
        heroSub = label("", 13, 0xFFB8C4D2, false);
        heroSub.setPadding(0, dp(6), 0, 0);
        hero.addView(heroSub);
        fixBtn = button("Perbaiki driver", true);
        fixBtn.setVisibility(View.GONE);
        fixBtn.setOnClickListener(v -> fixDriver());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        flp.setMargins(0, dp(14), 0, 0);
        hero.addView(fixBtn, flp);
        c.addView(hero);

        c.addView(section("Mode dengar"));
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout m = column();
            m.setPadding(dp(16), dp(14), dp(16), dp(14));
            m.addView(label(MODE_TITLES[i], 16, TEXT, true));
            m.addView(label(MODE_DESC[i], 13, MUTED, false));
            m.setOnClickListener(v -> setMode(idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(6), 0, 0);
            m.setLayoutParams(lp);
            styleMode(m, false);
            modeCards[i] = m;
            c.addView(m);
        }

        c.addView(section("Ringkasan"));
        LinearLayout stats = card();
        statModule = stat(stats, "Module");
        statAndroid = stat(stats, "Android");
        statRys = stat(stats, "RySound");
        statBass = stat(stats, "BassBoost");
        statDriver = stat(stats, "ViPER driver");
        statMode = stat(stats, "Mode aktif");
        statAudioServer = stat(stats, "Audio server");
        statOutput = stat(stats, "Audio output");
        c.addView(stats);
        c.addView(section("Statistik sistem audio"));
        c.addView(label("Data dibaca langsung dari Android dan Mora Audio Suite saat halaman diperbarui.", 12, MUTED, false));
        TextView refreshStats = button("Perbarui statistik", true);
        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        statsLp.setMargins(0, dp(10), 0, 0);
        refreshStats.setOnClickListener(v -> refresh());
        c.addView(refreshStats, statsLp);
        c.addView(section("Sedang diputar"));
        LinearLayout playing = card();
        nowTitle = label("Belum ada media aktif", 18, TEXT, true);
        nowArtist = label("Putar musik atau video di aplikasi mana pun", 13, MUTED, false);
        nowState = label("Status: menunggu", 12, ACCENT, true);
        nowOutput = label("Output: -", 12, MUTED, false);
        nowQuality = label("Kualitas output: membaca data...", 12, MUTED, false);
        playing.addView(nowTitle);
        nowArtist.setPadding(0, dp(5), 0, dp(8));
        playing.addView(nowArtist);
        playing.addView(nowState);
        playing.addView(nowOutput);
        nowQuality.setPadding(0, dp(5), 0, 0);
        playing.addView(nowQuality);
        mediaPermissionBtn = button("Aktifkan akses media", true);
        LinearLayout.LayoutParams permLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        permLp.setMargins(0, dp(10), 0, 0);
        mediaPermissionBtn.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        playing.addView(mediaPermissionBtn, permLp);
        c.addView(playing);
        return c;
    }

    private LinearLayout buildSound() {
        LinearLayout c = column();
        c.addView(label("Suara", 28, TEXT, true));
        c.addView(label("Bass dan loudness bekerja di semua aplikasi", 13, MUTED, false));
        c.addView(section("Bass Boost"));
        LinearLayout a = card();
        a.addView(toggle(new Ctl("cfg_bb_bass", "BB_BASS", "Bass Boost", 0, 1, "")));
        a.addView(slider(new Ctl("cfg_bb_strength", "BB_STRENGTH", "Kekuatan bass", 0, 50, ""), 1000));
        c.addView(a);
        c.addView(section("Pita rendah"));
        LinearLayout b = card();
        b.addView(toggle(new Ctl("cfg_bb_dp", "BB_DP", "Dynamics (low band)", 0, 1, "")));
        b.addView(slider(new Ctl("cfg_bb_gain", "BB_GAIN", "Gain pita rendah", 0, 1, " dB"), 15));
        c.addView(b);
        c.addView(section("Loudness"));
        LinearLayout d = card();
        d.addView(toggle(new Ctl("cfg_bb_loudness", "BB_LOUDNESS", "Loudness Enhancer", 0, 1, "")));
        d.addView(slider(new Ctl("cfg_bb_target", "BB_TARGET", "Target loudness", 0, 50, " mB"), 1000));
        c.addView(d);
        c.addView(label("Perubahan langsung terdengar. Jika tidak ada efek, restart sekali setelah memasang module.", 12, MUTED, false));

        c.addView(section("AutoEQ (koreksi headphone)"));
        LinearLayout aq = card();
        String[] names = new String[AUTOEQ.length];
        for (int i = 0; i < AUTOEQ.length; i++) names[i] = AUTOEQ[i][0];
        autoeqSpinner = spinner(names);
        aq.addView(autoeqSpinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        autoeqActive = label("", 12, MUTED, false);
        autoeqActive.setPadding(0, dp(8), 0, 0);
        aq.addView(autoeqActive);
        TextView aqApply = button("Terapkan ke RySound", true);
        LinearLayout.LayoutParams aqLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        aqLp.setMargins(0, dp(10), 0, 0);
        aqApply.setOnClickListener(v -> applyAutoEQ());
        aq.addView(aqApply, aqLp);
        TextView aqOff = button("Matikan AutoEQ", false);
        LinearLayout.LayoutParams aqLp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        aqLp2.setMargins(0, dp(8), 0, 0);
        aqOff.setOnClickListener(v -> autoEQOff());
        aq.addView(aqOff, aqLp2);
        aq.addView(label("Nilai awal target Harman-ish; sesuaikan dengan telinga. Menulis EQ 20-band RySound langsung.", 12, MUTED, false));
        c.addView(aq);

        c.addView(section("A/B Compare"));
        LinearLayout ab = card();
        LinearLayout abr = new LinearLayout(this);
        abr.setOrientation(LinearLayout.HORIZONTAL);
        abr.setGravity(Gravity.CENTER_VERTICAL);
        abr.setPadding(0, dp(8), 0, dp(8));
        abr.addView(label("Bypass (suara mentah)", 15, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        abSwitch = new Switch(this);
        abSwitch.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, 0xFF8794A3}));
        abSwitch.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFF1E6E66, 0xFF2A3440}));
        abSwitch.setOnCheckedChangeListener((v, on) -> { if (!binding) setAB(on); });
        abr.addView(abSwitch);
        ab.addView(abr);
        ab.addView(label("Matikan sementara RySound & BassBoost. ViPER tetap seperti di aplikasinya.", 12, MUTED, false));
        c.addView(ab);
        return c;
    }

    private LinearLayout buildTuning() {
        LinearLayout c = column();
        c.addView(label("Tuning", 28, TEXT, true));
        c.addView(label("Opsi sistem audio", 13, MUTED, false));
        c.addView(section("Volume"));
        LinearLayout v = card();
        v.addView(toggle(new Ctl("cfg_volsteps100", "VOLSTEPS100", "Volume 100 langkah", 0, 1, "")));
        v.addView(toggle(new Ctl("cfg_safevol_off", "SAFEVOL_OFF", "Matikan peringatan volume", 0, 1, "")));
        c.addView(v);
        c.addView(section("Efek"));
        LinearLayout e = card();
        e.addView(toggle(new Ctl("cfg_spatializer_off", "SPATIALIZER_OFF", "Matikan spatializer", 0, 1, "")));
        e.addView(toggle(new Ctl("cfg_vollistener_off", "VOLLISTENER_OFF", "Matikan volume listener", 0, 1, "")));
        e.addView(toggle(new Ctl("cfg_rysound", "RYSOUND", "Daftarkan efek RySound", 0, 1, "")));
        c.addView(e);
        c.addView(section("Profil Yayang"));
        LinearLayout yy = card();
        yy.addView(toggle(new Ctl("cfg_yayang_sony", "YAYANG_SONY", "Sony+ (ClearAudio, DSEE, LDAC)", 0, 1, "")));
        yy.addView(toggle(new Ctl("cfg_yayang_v2", "YAYANG_V2", "Speaker V2", 0, 1, "")));
        yy.addView(slider(new Ctl("cfg_yayang_spk_gain", "YAYANG_SPK_GAIN", "Gain speaker (kernel)", 0, 1, ""), 10));
        yy.addView(slider(new Ctl("cfg_yayang_hp_gain", "YAYANG_HP_GAIN", "Gain headphone (kernel)", 0, 1, ""), 10));
        c.addView(yy);

        c.addView(section("Effect Hub & USB"));
        LinearLayout fx = card();
        fx.addView(toggle(new Ctl("cfg_fxhub", "FXHUB", "Effect Hub", 0, 1, "")));
        fx.addView(toggle(new Ctl("cfg_fxpath", "FXPATH", "Jalur efek (matikan offload)", 0, 1, "")));
        fx.addView(label("Periode USB DAC (µs, 0 = otomatis)", 12, MUTED, false));
        usbSpinner = spinner(new String[]{"Otomatis", "1000", "2000", "2250", "3000", "5000", "10000"});
        usbSpinner.setTag("usb_period");
        usbSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (binding) return;
                String val = pos == 0 ? "auto" : usbSpinner.getSelectedItem().toString();
                sendConfig("USB_PERIOD", val);
            }
            public void onNothingSelected(android.widget.AdapterView<?> p) { }
        });
        fx.addView(usbSpinner, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        c.addView(fx);

        c.addView(section("Profil per output"));
        LinearLayout op = card();
        LinearLayout opr = new LinearLayout(this);
        opr.setOrientation(LinearLayout.HORIZONTAL);
        opr.setGravity(Gravity.CENTER_VERTICAL);
        opr.setPadding(0, dp(8), 0, dp(8));
        opr.addView(label("Ganti mode per output", 15, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outOnSwitch = new Switch(this);
        outOnSwitch.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, 0xFF8794A3}));
        outOnSwitch.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFF1E6E66, 0xFF2A3440}));
        outOnSwitch.setOnCheckedChangeListener((btn, on) -> { if (!binding) setOutputProfilesEnabled(on); });
        opr.addView(outOnSwitch);
        op.addView(opr);
        outNowView = label("Output aktif: -", 12, MUTED, false);
        op.addView(outNowView);
        String[] modeOpts = {"Tidak diubah", "Musik Hi-Res", "Film", "Hemat Daya"};
        for (int i = 0; i < 4; i++) {
            final int ri = i;
            LinearLayout rr = new LinearLayout(this);
            rr.setOrientation(LinearLayout.HORIZONTAL);
            rr.setGravity(Gravity.CENTER_VERTICAL);
            rr.setPadding(0, dp(6), 0, dp(6));
            rr.addView(label(ROUTE_TITLES[i], 14, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Spinner sp = spinner(modeOpts);
            sp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
                    if (binding) return;
                    String mode = pos == 0 ? "off" : MODES[pos - 1];
                    setOutputProfile(ROUTES[ri], mode);
                }
                public void onNothingSelected(android.widget.AdapterView<?> p) { }
            });
            routeSpinners[i] = sp;
            rr.addView(sp, new LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT));
            op.addView(rr);
        }
        op.addView(label("Berpindah tanpa restart audio (jeda 20 detik).", 12, MUTED, false));
        c.addView(op);

        c.addView(section("Codec Bluetooth"));
        LinearLayout bt = card();
        btNowView = label("Codec saat ini: -", 12, MUTED, false);
        bt.addView(btNowView);
        btCodecSpinner = spinner(new String[]{"Otomatis", "LDAC", "aptX HD", "aptX", "AAC", "SBC"});
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btLp.setMargins(0, dp(8), 0, 0);
        bt.addView(btCodecSpinner, btLp);
        btQualitySpinner = spinner(new String[]{"Kualitas: otomatis", "LDAC 990 kbps", "LDAC 660 kbps", "LDAC 330 kbps"});
        bt.addView(btQualitySpinner, btLp);
        TextView btApply = button("Terapkan codec", true);
        LinearLayout.LayoutParams btLp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        btLp2.setMargins(0, dp(10), 0, 0);
        btApply.setOnClickListener(x -> applyBTCodec());
        bt.addView(btApply, btLp2);
        bt.addView(label("Sambungkan ulang Bluetooth untuk menerapkan. Sebagian ROM hanya menghormati Opsi Pengembang.", 12, MUTED, false));
        c.addView(bt);

        c.addView(section("Convolver (IRS)"));
        LinearLayout cv = card();
        convListView = label("Memuat daftar IRS...", 13, MUTED, false);
        convListView.setTypeface(Typeface.MONOSPACE);
        cv.addView(convListView);
        TextView convRefresh = button("Muat ulang daftar IRS", false);
        LinearLayout.LayoutParams cvLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        cvLp.setMargins(0, dp(10), 0, 0);
        convRefresh.setOnClickListener(x -> loadConvolver());
        cv.addView(convRefresh, cvLp);
        TextView convOff = button("Matikan convolver", false);
        LinearLayout.LayoutParams cvLp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        cvLp2.setMargins(0, dp(8), 0, 0);
        convOff.setOnClickListener(x -> convolverOff());
        cv.addView(convOff, cvLp2);
        cv.addView(label("Impor & pilih file .irs lewat WebUI modul; di sini daftar dan statusnya. File disalin ke folder Kernel ViPER.", 12, MUTED, false));
        c.addView(cv);

        c.addView(label("Sebagian opsi aktif penuh setelah restart audio atau reboot.", 12, MUTED, false));
        TextView apply = button("Terapkan sekarang", true);
        apply.setOnClickListener(x -> applyNow());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        lp.setMargins(0, dp(16), 0, 0);
        c.addView(apply, lp);
        return c;
    }

    private LinearLayout buildSystem() {
        LinearLayout c = column();
        c.addView(label("Sistem", 28, TEXT, true));
        c.addView(label("Diagnosa dan perbaikan", 13, MUTED, false));
        c.addView(section("Aksi"));
        c.addView(action("Perbaiki driver ViPER", "Relabel, daftarkan ulang, restart audio", v -> fixDriver()));
        c.addView(action("Restart audio", "Mulai ulang audioserver", v -> restartAudio()));
        c.addView(action("Muat ulang status", "Baca ulang dari module", v -> refresh()));
        c.addView(section("Diagnostik modul v3.4+"));
        c.addView(action("Periksa pemasangan", "Root, mount, HAL, ViPER, konflik dan SELinux", v -> showModuleCheck()));
        c.addView(action("Laporan lengkap", "Baca laporan diagnostik tanpa mengubah pengaturan", v -> showModuleReport()));
        c.addView(action("Pantau suhu dan baterai", "Baca monitor bawaan modul", v -> showModuleMonitor()));
        c.addView(section("Cadangan pengaturan"));
        c.addView(action("Ekspor cadangan", "Simpan konfigurasi ke Download/mora_backup.tar.gz", v -> exportModuleBackup()));
        c.addView(action("Impor cadangan", "Pulihkan dari Download/mora_backup.tar.gz", v -> importModuleBackup()));
        c.addView(section("Log"));
        logView = label("Ketuk Lihat log untuk membaca log module.", 12, MUTED, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        LinearLayout lc = card();
        lc.addView(logView);
        c.addView(lc);
        c.addView(action("Lihat log", "40 baris terakhir + diagnosa driver", v -> showLog()));
        c.addView(section("Tentang"));
        LinearLayout ab = card();
        ab.addView(label("Mora Audio Suite", 15, TEXT, true));
        ab.addView(label("Dibuat oleh Mora & Claude Code. Komponen pihak ketiga tercantum di THIRD_PARTY_NOTICES.md pada module.", 12, MUTED, false));
        c.addView(ab);
        return c;
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(CARD);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            View ind = new View(this);
            GradientDrawable gd = new GradientDrawable();
            gd.setColor(ACCENT);
            gd.setCornerRadius(dp(2));
            ind.setBackground(gd);
            cell.addView(ind, new LinearLayout.LayoutParams(dp(28), dp(3)));
            TextView t = label(TAB_NAMES[i], 13, MUTED, true);
            t.setGravity(Gravity.CENTER);
            cell.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            cell.setOnClickListener(v -> showTab(idx));
            tabs[i] = t;
            tabBars[i] = ind;
            bar.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    private void showTab(int idx) {
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 4; i++) {
            tabs[i].setTextColor(i == idx ? ACCENT : MUTED);
            tabBars[i].setVisibility(i == idx ? View.VISIBLE : View.INVISIBLE);
        }
    }

    // ------------------------------------------------------------------ widgets
    private TextView label(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView section(String s) {
        TextView t = label(s.toUpperCase(), 11, MUTED, true);
        t.setPadding(dp(4), dp(22), 0, dp(4));
        t.setLetterSpacing(0.1f);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(20));
        c.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, 0);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView button(String s, boolean primary) {
        TextView b = label(s, 15, primary ? 0xFF062623 : TEXT, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary ? ACCENT : CARD2);
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    private Spinner spinner(String[] items) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(ad);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD2);
        g.setCornerRadius(dp(12));
        s.setBackground(g);
        s.setPadding(dp(10), dp(8), dp(10), dp(8));
        return s;
    }

    private View action(String title, String sub, View.OnClickListener l) {
        LinearLayout r = column();
        r.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(18));
        r.setBackground(g);
        r.addView(label(title, 15, TEXT, true));
        r.addView(label(sub, 12, MUTED, false));
        r.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, 0);
        r.setLayoutParams(lp);
        return r;
    }

    private TextView stat(LinearLayout parent, String name) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(8), 0, dp(8));
        TextView n = label(name, 14, MUTED, false);
        TextView v = label("-", 14, TEXT, true);
        v.setGravity(Gravity.END);
        r.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
        return v;
    }

    private void styleMode(LinearLayout m, boolean active) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(active ? 0xFF123B37 : CARD);
        g.setCornerRadius(dp(18));
        g.setStroke(dp(active ? 2 : 1), active ? ACCENT : CARD2);
        m.setBackground(g);
    }

    private View toggle(final Ctl c) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(8), 0, dp(8));
        r.addView(label(c.label, 15, TEXT, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch s = new Switch(this);
        s.setTag(c);
        s.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, 0xFF8794A3}));
        s.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xFF1E6E66, 0xFF2A3440}));
        s.setOnCheckedChangeListener((v, on) -> {
            if (!binding) sendConfig(c.key, on ? "1" : "0");
        });
        bound.add(s);
        r.addView(s);
        return r;
    }

    private View slider(final Ctl c, int max) {
        LinearLayout r = column();
        r.setPadding(0, 0, 0, dp(6));
        c.valueLabel = label(c.label, 12, MUTED, false);
        r.addView(c.valueLabel);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max / c.step);
        sb.setTag(c);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(ACCENT));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                c.valueLabel.setText(c.label + ": " + (p * c.step) + c.unit);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (!binding) sendConfig(c.key, String.valueOf(s.getProgress() * c.step));
            }
        });
        bound.add(sb);
        r.addView(sb);
        return r;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    // ------------------------------------------------------------------ state
    private void refresh() {
        heroTitle.setText("Memeriksa driver...");
        io.execute(() -> {
            Root.Result r = Root.module("get_audio_status.sh", "");
            JSONObject j = null;
            String err = null;
            if (r.ok()) {
                try {
                    String line = null;
                    for (String l : r.out.split("\n")) if (l.trim().startsWith("{")) line = l.trim();
                    j = new JSONObject(line == null ? r.out : line);
                } catch (Exception e) {
                    err = "Status tidak terbaca";
                }
            } else {
                err = r.out.isEmpty() ? "Akses root ditolak atau module belum terpasang" : r.out;
            }
            final JSONObject fj = j;
            final String ferr = err;
            ui.post(() -> showState(fj, ferr));
        });
    }


    private void startLivePolling() {
        if (livePolling) return;
        livePolling = true;
        liveHandler.removeCallbacks(livePoll);
        liveHandler.post(livePoll);
    }

    private void refreshNowPlaying() {
        if (nowTitle == null) return;
        try {
            MediaSessionManager manager = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            List<MediaController> sessions = manager.getActiveSessions(new ComponentName(this, MoraMediaListener.class));
            MediaController selected = null;
            for (MediaController controller : sessions) {
                android.media.session.PlaybackState state = controller.getPlaybackState();
                if (state != null && (state.getState() == android.media.session.PlaybackState.STATE_PLAYING ||
                    state.getState() == android.media.session.PlaybackState.STATE_BUFFERING)) {
                    selected = controller;
                    break;
                }
                if (selected == null && controller.getMetadata() != null) selected = controller;
            }
            if (selected == null) {
                nowTitle.setText("Tidak ada media aktif");
                nowArtist.setText("Putar musik/video untuk melihat status di sini");
                nowState.setText("Status: idle");
            } else {
                android.media.MediaMetadata metadata = selected.getMetadata();
                String title = metadata == null ? "" : metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE);
                String artist = metadata == null ? "" : metadata.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST);
                String album = metadata == null ? "" : metadata.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM);
                if (title == null || title.trim().isEmpty()) title = selected.getPackageName();
                if (artist == null || artist.trim().isEmpty()) artist = album == null ? selected.getPackageName() : album;
                nowTitle.setText(title);
                nowArtist.setText(artist);
                android.media.session.PlaybackState state = selected.getPlaybackState();
                int st = state == null ? android.media.session.PlaybackState.STATE_NONE : state.getState();
                String label = st == android.media.session.PlaybackState.STATE_PLAYING ? "SEDANG DIPUTAR" :
                    st == android.media.session.PlaybackState.STATE_PAUSED ? "PAUSED" :
                    st == android.media.session.PlaybackState.STATE_BUFFERING ? "BUFFERING" : "MEDIA AKTIF";
                nowState.setText("Status: " + label + "  •  " + selected.getPackageName());
            }
            AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            List<AudioPlaybackConfiguration> active = audio.getActivePlaybackConfigurations();
            AudioDeviceInfo[] devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            StringBuilder out = new StringBuilder("Output: ");
            int count = 0;
            for (AudioDeviceInfo device : devices) {
                if (count > 0) out.append(", ");
                out.append(device.getProductName());
                count++;
                if (count == 2) break;
            }
            if (count == 0) out.append("tidak terdeteksi");
            out.append("  •  Player aktif: ").append(active.size());
            nowOutput.setText(out.toString());
            mediaPermissionBtn.setVisibility(isMediaListenerEnabled() ? View.GONE : View.VISIBLE);
            long now = System.currentTimeMillis();
            if (now - lastQualityRead > 3000) {
                lastQualityRead = now;
                readAudioQuality(devices);
            }
        } catch (SecurityException e) {
            nowTitle.setText("Izin akses media belum aktif");
            nowArtist.setText("Aktifkan akses notifikasi/media agar aplikasi pemutar terdeteksi");
            mediaPermissionBtn.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            nowState.setText("Status media tidak tersedia");
        }
    }



    private static String audioEncodingName(int encoding) {
        switch (encoding) {
            case android.media.AudioFormat.ENCODING_PCM_16BIT: return "PCM 16-bit";
            case android.media.AudioFormat.ENCODING_PCM_8BIT: return "PCM 8-bit";
            case android.media.AudioFormat.ENCODING_PCM_FLOAT: return "PCM float";
            case android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED: return "PCM 24-bit";
            case android.media.AudioFormat.ENCODING_PCM_32BIT: return "PCM 32-bit";
            case android.media.AudioFormat.ENCODING_AC3: return "AC3";
            case android.media.AudioFormat.ENCODING_E_AC3: return "E-AC3";
            case android.media.AudioFormat.ENCODING_DTS: return "DTS";
            case android.media.AudioFormat.ENCODING_DTS_HD: return "DTS-HD";
            case android.media.AudioFormat.ENCODING_AAC_LC: return "AAC";
            case android.media.AudioFormat.ENCODING_AAC_HE_V1: return "AAC-HE";
            case android.media.AudioFormat.ENCODING_AAC_HE_V2: return "AAC-HEv2";
            default: return "Encoding " + encoding;
        }
    }

    private void readAudioQuality(AudioDeviceInfo[] devices) {
        io.execute(() -> {
            String capability = "Dukungan perangkat: belum diketahui";
            if (devices != null && devices.length > 0) {
                AudioDeviceInfo d = devices[0];
                StringBuilder b = new StringBuilder("Dukungan perangkat: ");
                int[] rates = d.getSampleRates();
                int[] channels = d.getChannelCounts();
                int[] encodings = d.getEncodings();
                if (rates != null && rates.length > 0) {
                    int max = 0;
                    for (int rate : rates) if (rate > max) max = rate;
                    b.append("hingga ").append(max / 1000.0).append(" kHz");
                } else b.append("sample rate tidak diekspos");
                if (channels != null && channels.length > 0) {
                    int maxChannels = 0;
                    for (int count : channels) if (count > maxChannels) maxChannels = count;
                    b.append(" • ").append(maxChannels).append(" channel");
                }
                if (encodings != null && encodings.length > 0) {
                    b.append(" • format ");
                    for (int i = 0; i < encodings.length && i < 4; i++) {
                        if (i > 0) b.append(", ");
                        b.append(audioEncodingName(encodings[i]));
                    }
                }
                capability = b.toString();
            }
            Root.Result result = Root.run("dumpsys media.audio_flinger 2>/dev/null");
            String dump = result.out == null ? "" : result.out;
            String mixer = "Mixer aktif: tidak dapat dibaca";
            java.util.regex.Matcher rate = java.util.regex.Pattern.compile("(?im)^.*(?:sample rate|sampling rate)\\s*[:=]\\s*(\\d+)\\s*.*$").matcher(dump);
            if (rate.find()) {
                int hz = Integer.parseInt(rate.group(1));
                mixer = "Mixer aktif: " + (hz >= 1000 ? (hz / 1000.0) + " kHz" : hz + " Hz");
            }
            final String info = capability + "\\n" + mixer
                + "\\nCatatan: kemampuan perangkat bukan bukti kualitas file/stream yang sedang diputar.";
            ui.post(() -> { if (nowQuality != null) nowQuality.setText(info); });
        });
    }

    private boolean isMediaListenerEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(getPackageName() + "/" + MoraMediaListener.class.getName());
    }

    private static String reasonText(String reason) {
        switch (reason) {
            case "not_mounted": return "Root manager tidak me-mount file module. Tekan Perbaiki driver.";
            case "ignore_effects": return "Properti ro.audio.ignore_effects mematikan efek. Tekan Perbaiki driver.";
            case "not_registered": return "ROM belum memuat konfigurasi ViPER. Tekan Perbaiki driver.";
            case "no_module_lib": return "Library ViPER tidak ada. Flash ulang module.";
            case "no_audioserver": return "audioserver tidak berjalan. Reboot.";
            case "not_loaded": return "Terdaftar tetapi belum dimuat. Tekan Perbaiki driver, lalu putar audio.";
            default: return "";
        }
    }

    private void showState(JSONObject j, String err) {
        if (j == null) {
            heroTitle.setText("Tidak terhubung");
            heroTitle.setTextColor(BAD);
            heroSub.setText(err);
            fixBtn.setVisibility(View.GONE);
            return;
        }
        boolean loaded = j.optInt("viper_loaded") == 1;
        boolean reg = j.optInt("viper_registered") == 1;
        String reason = j.optString("viper_reason", "");
        if (loaded) {
            heroTitle.setText("Driver aktif");
            heroTitle.setTextColor(OK);
            heroSub.setText("Buka ViPER4Android lalu putar musik. Driver Status seharusnya Normal.");
            fixBtn.setVisibility(View.GONE);
        } else {
            heroTitle.setText(reg ? "Terdaftar, belum dimuat" : "Driver belum aktif");
            heroTitle.setTextColor(reg ? WARN : BAD);
            String t = reasonText(reason);
            heroSub.setText(t.isEmpty() ? "Tekan Perbaiki driver, lalu putar audio." : t);
            fixBtn.setVisibility(View.VISIBLE);
        }
        statModule.setText("v" + j.optString("version"));
        statAndroid.setText(j.optString("android") + "  " + j.optString("device"));
        statRys.setText(j.optString("rys_mode", "-"));
        statBass.setText(j.optInt("bb_installed") == 1 ? "Terpasang" : "Belum terpasang");
        statDriver.setText(loaded ? "Loaded" : (reg ? "Registered" : "Tidak aktif"));
        statMode.setText(j.optString("mode", "-"));
        statAudioServer.setText("Memeriksa...");
        statOutput.setText("Memeriksa...");
        io.execute(() -> {
            Root.Result audio = Root.run("dumpsys media.audio_flinger 2>/dev/null");
            String dump = audio.out == null ? "" : audio.out;
            String server = dump.isEmpty() ? "Tidak tersedia" : "Data tersedia";
            String output = "Tidak terdeteksi";
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?im)^.*(?:sample rate|sampling rate|output device|device:|active tracks?).*$").matcher(dump);
            if (matcher.find()) output = matcher.group().trim();
            final String fs = server;
            final String fo = output;
            ui.post(() -> {
                if (statAudioServer != null) statAudioServer.setText(fs);
                if (statOutput != null) statOutput.setText(fo.length() > 70 ? fo.substring(0, 67) + "..." : fo);
            });
        });

        String mode = j.optString("mode");
        for (int i = 0; i < 3; i++) styleMode(modeCards[i], MODES[i].equals(mode));

        binding = true;
        for (View v : bound) {
            Ctl c = (Ctl) v.getTag();
            if (v instanceof Switch) {
                ((Switch) v).setChecked(j.optInt(c.field) == 1);
            } else if (v instanceof SeekBar) {
                ((SeekBar) v).setProgress(Math.max(0, j.optInt(c.field) / c.step));
            }
        }
        if (usbSpinner != null) {
            String[] periods = {"auto", "1000", "2000", "2250", "3000", "5000", "10000"};
            String cur = j.optString("cfg_usb_period", "auto");
            int pos = 0;
            for (int i = 0; i < periods.length; i++) if (periods[i].equals(cur)) pos = i;
            usbSpinner.setSelection(pos);
        }
        binding = false;
        refreshRouteAndBT();
        loadConvolver();
    }

    // ------------------------------------------------------------------ actions
    private void sendConfig(final String key, final String value) {
        io.execute(() -> {
            Root.Result r = key.startsWith("BB_")
                ? Root.module("bass_ctl.sh", "set " + key + " " + value)
                : Root.module("mora_cfg.sh", "set " + key + " " + value);
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> toast(ok ? "Tersimpan" : "Gagal menyimpan " + key));
        });
    }

    private void setMode(final int idx) {
        for (int i = 0; i < 3; i++) styleMode(modeCards[i], i == idx);
        toast("Menerapkan mode " + MODE_TITLES[idx] + "...");
        io.execute(() -> {
            Root.Result r = Root.module("set_audio_mode.sh", MODES[idx]);
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> {
                toast(ok ? "Mode " + MODE_TITLES[idx] + " aktif" : "Gagal mengganti mode");
                refresh();
            });
        });
    }

    private void fixDriver() {
        toast("Memperbaiki driver...");
        heroTitle.setText("Memperbaiki...");
        io.execute(() -> {
            Root.Result r = Root.module("viper_fix.sh", "fix");
            String after = "", hint = "";
            try {
                String line = r.out.substring(r.out.lastIndexOf('{'));
                JSONObject j = new JSONObject(line);
                after = j.optString("after");
                hint = j.optString("hint");
            } catch (Exception ignored) { }
            final boolean ok = "ok".equals(after);
            final String fh = hint;
            ui.post(() -> {
                toast(ok ? "Driver aktif" : (fh.isEmpty() ? "Perbaikan gagal" : fh));
                refresh();
            });
        });
    }

    private void restartAudio() {
        toast("Restart audio...");
        io.execute(() -> {
            Root.Result r = Root.run("setprop ctl.restart audioserver");
            final boolean ok = r.ok();
            ui.post(() -> {
                toast(ok ? "Perintah restart audio dikirim" : "Gagal restart audio: akses root ditolak");
                refresh();
            });
        });
    }

    private void showLog() {
        logView.setText("Memuat...");
        io.execute(() -> {
            Root.Result r = Root.run("tail -n 40 /data/adb/mora_audio_suite.log 2>&1; echo; echo \"SELinux: $(getenforce 2>&1)\"; "
                + Root.FIND + "sh \"$d/viper_status.sh\" 2>&1");
            final String out = r.out.isEmpty() ? "Log belum ada. Reboot setelah memasang module." : r.out;
            ui.post(() -> logView.setText(out));
        });
    }

    private void applyNow() {
        toast("Menerapkan...");
        io.execute(() -> {
            Root.Result a = Root.module("mora_cfg.sh", "apply");
            Root.Result b = Root.module("bass_ctl.sh", "apply");
            final boolean ok = a.ok() && b.ok();
            ui.post(() -> {
                toast(ok ? "Diterapkan" : "Gagal menerapkan");
                refresh();
            });
        });
    }

    // Optional v3.4+ commands. Older installed modules remain supported: missing scripts show a hint.
    private void showOptionalModuleOutput(String script, String args, String title) {
        if (logView != null) logView.setText("Memeriksa " + title + "...");
        showTab(3);
        io.execute(() -> {
            Root.Result result = Root.module(script, args);
            final String out = result.ok() ? result.out
                : "Fitur " + title + " belum tersedia atau gagal. Pastikan modul terbaru terpasang.\\n" + result.out;
            ui.post(() -> {
                if (logView != null) logView.setText(out.isEmpty() ? "Tidak ada data." : out);
            });
        });
    }

    private void showModuleCheck() {
        showOptionalModuleOutput("setup_check.sh", "", "cek pemasangan");
    }

    private void showModuleReport() {
        showOptionalModuleOutput("report.sh", "", "laporan modul");
    }

    private void showModuleMonitor() {
        showOptionalModuleOutput("monitor.sh", "", "monitor suhu dan baterai");
    }

    private void exportModuleBackup() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Ekspor cadangan?")
            .setMessage("Konfigurasi modul akan disimpan ke /sdcard/Download/mora_backup.tar.gz. File lama dengan nama sama dapat tertimpa.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ekspor", (dialog, which) ->
                showOptionalModuleOutput("backup_ctl.sh", "export", "ekspor cadangan"))
            .show();
    }

    private void importModuleBackup() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Impor cadangan?")
            .setMessage("Konfigurasi akan dipulihkan dari /sdcard/Download/mora_backup.tar.gz. Pengaturan saat ini akan tertimpa.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Impor", (dialog, which) ->
                showOptionalModuleOutput("backup_ctl.sh", "import", "impor cadangan"))
            .show();
    }

    // ---- v3.7.0 module features (same ctl scripts as the WebUI) ----
    private void applyAutoEQ() {
        if (autoeqSpinner == null) return;
        int idx = autoeqSpinner.getSelectedItemPosition();
        if (idx < 0 || idx >= AUTOEQ.length) return;
        String name = AUTOEQ[idx][0];
        String preamp = AUTOEQ[idx][1];
        String vals = interp20(AUTOEQ[idx][2]);
        String safe = name.replaceAll("[^A-Za-z0-9_.-]", "_");
        toast("Menerapkan AutoEQ " + name + "...");
        io.execute(() -> {
            Root.Result r = Root.module("autoeq_ctl.sh", "apply " + preamp + " " + vals + " " + safe);
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> {
                toast(ok ? "AutoEQ " + name + " aktif" : "Gagal menerapkan AutoEQ");
                if (ok && autoeqActive != null) autoeqActive.setText("Aktif: " + name);
            });
        });
    }

    private void autoEQOff() {
        io.execute(() -> {
            Root.Result r = Root.module("autoeq_ctl.sh", "off");
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> {
                toast(ok ? "AutoEQ dimatikan, EQ dipulihkan" : "Gagal mematikan AutoEQ");
                if (ok && autoeqActive != null) autoeqActive.setText("");
            });
        });
    }

    private void setAB(boolean on) {
        io.execute(() -> {
            Root.Result r = Root.module("ab_ctl.sh", on ? "on" : "off");
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> toast(ok ? (on ? "Bypass aktif (suara mentah)" : "Bypass dimatikan") : "Gagal mengubah A/B"));
        });
    }

    private void setOutputProfilesEnabled(boolean on) {
        io.execute(() -> {
            Root.Result r = Root.module("route_ctl.sh", "enable " + (on ? "1" : "0"));
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> toast(ok ? (on ? "Profil per output aktif" : "Profil per output mati") : "Gagal mengubah profil per output"));
        });
    }

    private void setOutputProfile(String route, String mode) {
        io.execute(() -> {
            Root.Result r = Root.module("route_ctl.sh", "set " + route + " " + mode);
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> toast(ok ? "Profil " + route + " disimpan" : "Gagal menyimpan profil"));
        });
    }

    private void applyBTCodec() {
        if (btCodecSpinner == null) return;
        String[] codecs = {"auto", "ldac", "aptx_hd", "aptx", "aac", "sbc"};
        String[] quals = {"auto", "990", "660", "330"};
        String codec = codecs[Math.max(0, btCodecSpinner.getSelectedItemPosition())];
        String qual = quals[Math.max(0, btQualitySpinner.getSelectedItemPosition())];
        io.execute(() -> {
            Root.Result r = Root.module("btcodec_ctl.sh", "set " + codec + " " + qual);
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> toast(ok ? "Preferensi codec disimpan. Sambungkan ulang Bluetooth." : "Gagal menyimpan codec"));
        });
    }

    private void loadConvolver() {
        if (convListView == null) return;
        convListView.setText("Memuat daftar IRS...");
        io.execute(() -> {
            Root.Result r = Root.module("convolver_ctl.sh", "list");
            String text;
            try {
                String line = null;
                for (String l : r.out.split("\n")) if (l.trim().startsWith("{")) line = l.trim();
                JSONObject j = new JSONObject(line == null ? r.out : line);
                StringBuilder sb = new StringBuilder();
                org.json.JSONArray arr = j.optJSONArray("files");
                String active = j.optString("active", "");
                if (arr == null || arr.length() == 0) sb.append("Belum ada file IRS. Impor lewat WebUI modul.");
                else {
                    for (int i = 0; i < arr.length(); i++) {
                        String f = arr.optString(i);
                        sb.append(f.equals(active) ? "● " : "○ ").append(f).append("\n");
                    }
                }
                text = sb.toString().trim();
            } catch (Exception e) {
                text = r.ok() ? r.out : "Daftar IRS belum tersedia (modul v3.7+).";
            }
            final String ft = text;
            ui.post(() -> { if (convListView != null) convListView.setText(ft); });
        });
    }

    private void convolverOff() {
        io.execute(() -> {
            Root.Result r = Root.module("convolver_ctl.sh", "off");
            final boolean ok = r.ok() && r.out.toLowerCase(java.util.Locale.ROOT).contains("success");
            ui.post(() -> { toast(ok ? "Convolver dimatikan" : "Gagal mematikan convolver"); loadConvolver(); });
        });
    }

    private void refreshRouteAndBT() {
        io.execute(() -> {
            Root.Result rr = Root.module("route_ctl.sh", "get");
            String routeTxt = null;
            Boolean routeOn = null;
            String[] routeModes = new String[4];
            try {
                String line = null;
                for (String l : rr.out.split("\n")) if (l.trim().startsWith("{")) line = l.trim();
                JSONObject j = new JSONObject(line == null ? rr.out : line);
                routeTxt = "Output aktif: " + j.optString("current", "-");
                routeOn = j.optInt("enabled") == 1;
                for (int i = 0; i < 4; i++) routeModes[i] = j.optString(ROUTES[i], "off");
            } catch (Exception ignored) { }
            Root.Result bb = Root.module("btcodec_ctl.sh", "get");
            String btTxt = null;
            try {
                String line = null;
                for (String l : bb.out.split("\n")) if (l.trim().startsWith("{")) line = l.trim();
                JSONObject j = new JSONObject(line == null ? bb.out : line);
                btTxt = "Codec saat ini: " + j.optString("codec", "-") + " · " + j.optString("quality", "-");
            } catch (Exception ignored) { }
            final String frt = routeTxt, fbt = btTxt;
            final Boolean fro = routeOn;
            final String[] frm = routeModes;
            ui.post(() -> {
                binding = true;
                if (outNowView != null && frt != null) outNowView.setText(frt);
                if (outOnSwitch != null && fro != null) outOnSwitch.setChecked(fro);
                for (int i = 0; i < 4; i++) {
                    if (routeSpinners[i] != null && frm[i] != null) {
                        int pos = 0;
                        for (int m = 0; m < 3; m++) if (MODES[m].equals(frm[i])) pos = m + 1;
                        routeSpinners[i].setSelection(pos);
                    }
                }
                if (btNowView != null && fbt != null) btNowView.setText(fbt);
                binding = false;
            });
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
