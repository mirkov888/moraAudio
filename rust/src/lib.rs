//! Mora Launcher native core (Rust): pencarian pintar, pemetaan glyph
//! ikon mono, pembacaan statistik /proc + sysfs, dan parsing/validasi
//! file backup. UI tetap Java; bila library ini gagal dimuat, launcher
//! memakai jalur Java lama (fallback), jadi tidak ada fitur yang hilang.

use jni::objects::{JClass, JObject, JString};
use jni::sys::{jboolean, jint, jlongArray, jfloatArray, jstring};
use jni::JNIEnv;
use std::collections::HashSet;

// ---------- Normalisasi + skor pencarian (sama seperti versi Java) ----------

fn base_char(c: char) -> Option<char> {
    // Buang combining marks, petakan huruf Latin beraksen ke huruf dasar.
    let cp = c as u32;
    if (0x300..=0x36f).contains(&cp) {
        return None;
    }
    let mapped = match c {
        'à'..='å' | 'À'..='Å' | 'ā' | 'ă' | 'ą' | 'Ā' | 'Ă' | 'Ą' => 'a',
        'ç' | 'ć' | 'ĉ' | 'ċ' | 'č' | 'Ç' | 'Ć' | 'Ĉ' | 'Ċ' | 'Č' => 'c',
        'ď' | 'đ' | 'Ď' | 'Đ' => 'd',
        'è'..='ë' | 'È'..='Ë' | 'ē' | 'ĕ' | 'ė' | 'ę' | 'ě' | 'Ē' | 'Ĕ' | 'Ė'
        | 'Ę' | 'Ě' => 'e',
        'ĝ' | 'ğ' | 'ġ' | 'ģ' | 'Ĝ' | 'Ğ' | 'Ġ' | 'Ģ' => 'g',
        'ĥ' | 'ħ' | 'Ĥ' | 'Ħ' => 'h',
        'ì'..='ï' | 'Ì'..='Ï' | 'ĩ' | 'ī' | 'ĭ' | 'į' | 'ı' | 'Ĩ' | 'Ī' | 'Ĭ'
        | 'Į' | 'İ' => 'i',
        'ĵ' | 'Ĵ' => 'j',
        'ķ' | 'Ķ' => 'k',
        'ĺ' | 'ļ' | 'ľ' | 'ŀ' | 'ł' | 'Ĺ' | 'Ļ' | 'Ľ' | 'Ŀ' | 'Ł' => 'l',
        'ñ' | 'ń' | 'ņ' | 'ň' | 'Ñ' | 'Ń' | 'Ņ' | 'Ň' => 'n',
        'ò'..='ö' | 'ø' | 'Ò'..='Ö' | 'Ø' | 'ō' | 'ŏ' | 'ő' | 'Ō' | 'Ŏ' | 'Ő' => 'o',
        'ŕ' | 'ŗ' | 'ř' | 'Ŕ' | 'Ŗ' | 'Ř' => 'r',
        'ś' | 'ŝ' | 'ş' | 'š' | 'ș' | 'Ś' | 'Ŝ' | 'Ş' | 'Š' | 'Ș' => 's',
        'ţ' | 'ť' | 'ŧ' | 'ț' | 'Ţ' | 'Ť' | 'Ŧ' | 'Ț' => 't',
        'ù'..='ü' | 'Ù'..='Ü' | 'ũ' | 'ū' | 'ŭ' | 'ů' | 'ű' | 'ų' | 'Ũ' | 'Ū'
        | 'Ŭ' | 'Ů' | 'Ű' | 'Ų' => 'u',
        'ý' | 'ÿ' | 'Ý' | 'ŷ' | 'Ŷ' | 'Ÿ' => 'y',
        'ź' | 'ż' | 'ž' | 'Ź' | 'Ż' | 'Ž' => 'z',
        'æ' | 'Æ' => 'a',
        'œ' | 'Œ' => 'o',
        'ß' => 's',
        other => other,
    };
    Some(mapped)
}

pub fn normalize(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars() {
        if let Some(b) = base_char(c) {
            for lc in b.to_lowercase() {
                out.push(lc);
            }
        }
    }
    out.trim().to_string()
}

fn is_subsequence(q: &str, target: &str) -> bool {
    let mut it = target.chars();
    for qc in q.chars() {
        match it.by_ref().find(|&tc| tc == qc) {
            Some(_) => {}
            None => return false,
        }
    }
    true
}

const ALIASES: &[(&str, &str)] = &[
    ("wa", "whatsapp"), ("ig", "instagram"), ("tt", "tiktok"),
    ("yt", "youtube"), ("fb", "facebook"), ("tele", "telegram"),
    ("tele", "nagram"), ("x", "twitter"), ("browser", "fennec"),
    ("kamera", "camera"), ("pengaturan", "settings"),
    ("galeri", "gallery"), ("musik", "music"),
    ("file", "files"), ("jam", "clock"), ("kalender", "calendar"),
];

pub fn search_score(label_raw: &str, pkg_raw: &str, q: &str,
                    count: i32, pinned: bool, dock: bool) -> i32 {
    let label = normalize(label_raw);
    let pkg = normalize(pkg_raw);
    let compact: String = label.chars()
        .filter(|c| c.is_ascii_alphanumeric()).collect();
    let mut score: i32 = -1;
    if label == q {
        score = 1000;
    } else if label.starts_with(q) {
        score = 900;
    } else {
        let words: Vec<&str> = label
            .split(|c: char| !c.is_ascii_alphanumeric())
            .filter(|w| !w.is_empty()).collect();
        if words.iter().any(|w| w.starts_with(q)) {
            score = score.max(800);
        }
        let initials: String = words.iter()
            .filter_map(|w| w.chars().next()).collect();
        if initials.starts_with(q) {
            score = score.max(750);
        }
        if label.contains(q) {
            score = score.max(650);
        }
        let q_compact: String = q.chars().filter(|c| *c != ' ').collect();
        if compact.contains(&q_compact) {
            score = score.max(600);
        }
        if q.chars().count() >= 2 && is_subsequence(&q_compact, &compact) {
            score = score.max(450);
        }
        if pkg.contains(q) {
            score = score.max(350);
        }
    }
    for (alias, target) in ALIASES {
        if q == *alias && (label.contains(target) || pkg.contains(target)) {
            score = score.max(850);
        }
    }
    if score < 0 {
        return -1;
    }
    score += (count.saturating_mul(4)).min(60);
    if pinned { score += 25; }
    if dock { score += 20; }
    score
}

// ---------- Glyph ikon mono (kategori sama dengan MonoIcons.java) ----------

pub fn glyph_for(pkg: &str, label: &str) -> i32 {
    let by_package = match pkg {
        "com.levelinfinite.sgameGlobal.midaspay" => 1,
        "com.fct.tc4" => 1,
        "com.pokedaisy.app" => 1,
        "com.tencent.igfit" => 1,
        "io.github.jqssun.maceditor" => 2,
        "one.dot.rex" => 2,
        "com.shisui.debloater" => 2,
        "io.github.auag0.imnotadeveloper" => 2,
        "com.sal.privacykit" => 2,
        "io.github.chsbuffer.revancedxposed" => 3,
        "cocobo1.pupu.xposed" => 3,
        "app.morphe.manager" => 3,
        "org.lsposed.corepatch" => 3,
        "com.rezvorck.tiktokplugin" => 3,
        "com.golda.patchertiktok" => 3,
        "com.auvalys.music" => 4,
        "com.ss.android.ugc.trill" => 4,
        "com.dubox.drive" => 5,
        "com.drdisagree.teledrive" => 5,
        "mega.privacy.android.app" => 5,
        "page.ooooo.geoshare" => 6,
        "org.ungoogled.android.apps.maps" => 6,
        "com.mora.shield.locationhook" => 6,
        "com.tencent.mm" => 7,
        "org.thoughtcrime.securesms" => 7,
        "com.whatsapp" => 7,
        "com.wmods.wppenhacer" => 7,
        "com.discord" => 7,
        "com.dresos.dressecurecomms" => 7,
        "com.krishna.omnishizuku" => 8,
        "eu.hxreborn.tfs" => 8,
        "com.mora.shield" => 8,
        "ch.protonvpn.android" => 8,
        "org.adaway" => 8,
        "be.mygod.vpnhotspot" => 8,
        "org.torproject.android" => 8,
        "org.cromite.cromite" => 9,
        "org.mozilla.fennec_fdroid" => 9,
        "io.github.kotatsuredo.kotatsu" => 10,
        "md.obsidian" => 10,
        "io.github.lsposed.disableflagsecure" => 11,
        "io.github.auag0.hidemocklocation" => 11,
        "com.reddit.frontpage" => 12,
        "io.github.mirukurusan.wificountrycode" => 13,
        "ch.protonmail.android" => 14,
        "eu.faircode.email" => 14,
        "air.kukulive.mailnow" => 14,
        "jp.nonbili.nora" => 15,
        "app.myzel394.numberhub" => 16,
        "com.extreamsd.usbaudioplayerpro" => 17,
        "com.wstxda.viper4android" => 17,
        "com.maxmpz.equalizer" => 17,
        "com.kazesu.manager" => 21,
        "com.github.android" => 31,
        "me.proton.android.lumo" => 44,
        "com.foss.aihub" => 44,
        "com.anthropic.claude" => 44,
        "com.deniscerri.ytdl" => 27,
        "idm.internet.download.manager.plus" => 27,
        "dev.imranr.obtainium.fdroid" => 27,
        "com.termux" => 30,
        "in.hridayan.ashell" => 30,
        "com.twitter.android" => 33,
        "app.fedilab.nitterizeme" => 33,
        "com.pengyou.cloneapp" => 43,
        "InfinityLoop1309.NewPipeEnhanced" => 32,
        "app.netmirror.netmirrornew" => 32,
        "com.kunzisoft.keepass.free" => 28,
        "com.beemdevelopment.aegis" => 28,
        "com.google.android.GoogleCameraLMCR17" => 19,
        "io.github.s1ddhants1.swiftbackupprem" => 55,
        "org.swiftapps.swiftbackup" => 55,
        "org.localsend.localsend_app" => 56,
        "app.lawnchair" => 37,
        "com.mora.launcher" => 37,
        "com.aurora.store.nightly" => 26,
        "com.orion.store" => 26,
        "app.accrescent.client" => 26,
        "deckers.thibault.aves.libre" => 20,
        "bin.mt.plus" => 25,
        "org.fossify.calendar" => 23,
        "com.strava" => 39,
        "com.voidadb.gpu" => 38,
        "com.thesparks.ultra_ram_swapper" => 38,
        "flar2.devcheck" => 38,
        "com.chess" => 53,
        "com.instagram.android" => 34,
        "ps.reso.instaeclipse" => 34,
        "org.fossify.clock" => 22,
        "helium314.keyboard" => 47,
        "xyz.nextalone.nagram" => 36,
        "io.github.re_televip.televip" => 36,
        "com.trianguloy.urlchecker" => 40,
        "org.kde.kdeconnect_tp" => 40,
        "inc.whew.android.fakegapps" => 52,
        "com.tribalfs.pixels" => 52,
        "com.altervault.mobile" => 29,
        "eu.darken.sdmse" => 42,
        "com.aistra.hail" => 42,
        "com.binance.dev" => 54,
        "org.proninyaroslav.libretorrent" => 48,
        "eu.hxreborn.cleanshare" => 41,
        "io.github.bs1388.ghostshare" => 41,
        "com.facebook.aura.mcdebug" => 50,
        "com.ichi2.anki" => 51,
        "com.facebook.katana" => 35,
        "com.shubhang.loophole" => 49,
        "com.zzz.tccmapp" => 59,
        "com.zarz.mornye" => 59,
        "com.burnpony.android" => 59,
        _ => 0,
    };
    if by_package > 0 {
        return by_package;
    }
    let s = format!("{} {}", pkg, label).to_lowercase();
    let has = |keys: &[&str]| keys.iter().any(|k| s.contains(k));
    if has(&["dialer", "phone", "telepon", "call"]) { return 18; }
    if has(&["messag", "sms", "chat", "pesan"]) { return 7; }
    if has(&["contact", "kontak", "people"]) { return 45; }
    if has(&["camera", "kamera"]) { return 19; }
    if has(&["gallery", "galeri", "photo", "foto", "image"]) { return 20; }
    if has(&["settings", "pengaturan", "setting"]) { return 21; }
    if has(&["clock", "jam", "alarm", "timer"]) { return 22; }
    if has(&["calendar", "kalender"]) { return 23; }
    if has(&["calcul", "kalkulator"]) { return 24; }
    if has(&["browser", "chrome", "firefox", "web"]) { return 9; }
    if has(&["mail", "email", "gmail"]) { return 14; }
    if has(&["music", "musik", "audio", "player"]) { return 4; }
    if has(&["video", "youtube", "tube"]) { return 60; }
    if has(&["map", "peta", "location", "lokasi", "gps"]) { return 6; }
    if has(&["file", "berkas", "document", "dokumen", "explorer"]) { return 25; }
    if has(&["store", "shop", "market", "toko"]) { return 26; }
    if has(&["download", "unduh"]) { return 27; }
    if has(&["vpn", "shield", "privacy", "privasi", "secure", "keamanan"]) { return 8; }
    if has(&["password", "sandi", "auth", "keepass", "vault"]) { return 28; }
    if has(&["terminal", "shell", "console"]) { return 30; }
    if has(&["code", "git", "develop"]) { return 31; }
    if has(&["weather", "cuaca"]) { return 5; }
    if has(&["note", "catatan", "memo", "write"]) { return 15; }
    if has(&["book", "buku", "read", "baca", "manga", "comic"]) { return 10; }
    if has(&["game", "permainan"]) { return 1; }
    if has(&["wallet", "dompet", "pay", "bank", "finance"]) { return 59; }
    if has(&["record", "rekam", "mic", "voice", "suara"]) { return 46; }
    if has(&["keyboard", "papan"]) { return 47; }
    if has(&["wifi", "wi-fi", "network", "jaringan"]) { return 13; }
    if has(&["bell", "notif"]) { return 58; }
    if has(&["launcher", "home", "beranda"]) { return 37; }
    if has(&["backup", "cadangan", "sync", "sinkron"]) { return 55; }
    if has(&["share", "bagikan"]) { return 41; }
    if has(&["health", "kesehatan", "fit", "sport", "olahraga"]) { return 39; }
    if has(&["radio"]) { return 17; }
    if has(&["sim", "carrier"]) { return 16; }
    if has(&["eye", "mata"]) { return 57; }
    0
}

// ---------- Statistik: /proc/stat, cpufreq, kgsl, thermal ----------

fn read_first_line(path: &str) -> Option<String> {
    std::fs::read_to_string(path).ok()
        .and_then(|s| s.lines().next().map(|l| l.trim().to_string()))
}

fn read_long(path: &str) -> i64 {
    read_first_line(path)
        .and_then(|s| s.split_whitespace().next()
            .and_then(|t| t.parse::<i64>().ok()))
        .unwrap_or(-1)
}

/// [total, idle, cores, freqSumKhz, freqMaxKhz]; total -1 bila gagal.
pub fn stat_cpu() -> [i64; 5] {
    let mut total: i64 = -1;
    let mut idle: i64 = 0;
    if let Some(line) = read_first_line("/proc/stat") {
        if line.starts_with("cpu ") {
            let parts: Vec<i64> = line.split_whitespace().skip(1)
                .filter_map(|t| t.parse::<i64>().ok()).collect();
            if parts.len() >= 4 {
                total = parts.iter().sum();
                idle = parts[3] + parts.get(4).copied().unwrap_or(0);
            }
        }
    }
    let mut cores: i64 = 0;
    let mut freq_sum: i64 = 0;
    let mut freq_max: i64 = 0;
    for i in 0..8 {
        let khz = read_long(&format!(
            "/sys/devices/system/cpu/cpu{}/cpufreq/scaling_cur_freq", i));
        if khz > 0 {
            cores += 1;
            freq_sum += khz;
            freq_max = freq_max.max(khz);
        }
    }
    [total, idle, cores, freq_sum, freq_max]
}

pub fn cpu_governor() -> String {
    read_first_line("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor")
        .unwrap_or_default()
}

/// [busyPersen, clockHz, maxClockHz]; -1 bila node tidak ada.
pub fn stat_gpu() -> [i64; 3] {
    let busy_raw = read_first_line("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage")
        .or_else(|| read_first_line("/sys/class/kgsl/kgsl-3d0/gpubusy"));
    let busy = busy_raw
        .and_then(|s| s.replace('%', " ").split_whitespace().next()
            .and_then(|t| t.parse::<i64>().ok()))
        .unwrap_or(-1);
    [busy,
     read_long("/sys/class/kgsl/kgsl-3d0/gpuclk"),
     read_long("/sys/class/kgsl/kgsl-3d0/max_gpuclk")]
}

fn thermal_max(keywords: &[&str]) -> f32 {
    let mut best: f32 = -1.0;
    for i in 0..48 {
        let base = format!("/sys/class/thermal/thermal_zone{}", i);
        let ty = match read_first_line(&format!("{}/type", base)) {
            Some(t) => t.to_lowercase(),
            None => continue,
        };
        if !keywords.iter().any(|k| ty.contains(k)) {
            continue;
        }
        let raw = read_long(&format!("{}/temp", base));
        if raw <= 0 {
            continue;
        }
        let celsius = if raw > 1000 { raw as f32 / 1000.0 } else { raw as f32 };
        if celsius > 5.0 && celsius < 130.0 {
            best = best.max(celsius);
        }
    }
    best
}

/// [suhuCpu, suhuGpu] dalam Celsius; -1 bila tidak tersedia.
pub fn stat_thermal() -> [f32; 2] {
    [thermal_max(&["cpu", "soc", "tsens", "cluster"]),
     thermal_max(&["gpu"])]
}

// ---------- Kartu sistem lanjutan (N2, v1.83) ----------
// Isi file node dibaca Java tanpa root lalu diparsing di sini;
// parser fallback Java (AdvancedStats) aturan + format hasilnya
// sama persis. Input kosong/rusak menghasilkan penanda tidak
// tersedia (-1 / string kosong), tidak pernah panic.

fn first_long(s: &str) -> i64 {
    s.split_whitespace().next()
        .and_then(|t| t.parse::<i64>().ok())
        .unwrap_or(-1)
}

fn sanitize_token(s: &str) -> String {
    let t = s.trim().to_lowercase();
    if t.is_empty() || t.len() > 32 {
        return String::new();
    }
    if t.chars().all(|c| c.is_ascii_alphanumeric()
            || c == '_' || c == '-' || c == '.') {
        t
    } else {
        String::new()
    }
}

/// Token aktif format sysfs: "lzo [lz4] zstd" -> "lz4";
/// satu token tanpa kurung -> token itu; selain itu kosong.
fn active_token(content: &str) -> String {
    let toks: Vec<&str> = content.split_whitespace().collect();
    for tok in &toks {
        if tok.len() > 2 && tok.starts_with('[') && tok.ends_with(']') {
            return sanitize_token(&tok[1..tok.len() - 1]);
        }
    }
    if toks.len() == 1 {
        sanitize_token(toks[0])
    } else {
        String::new()
    }
}

/// Daftar token tanpa kurung siku, dipisah " · ".
fn token_list(content: &str) -> String {
    let mut out: Vec<String> = Vec::new();
    for tok in content.split_whitespace() {
        let clean = if tok.len() > 2 && tok.starts_with('[')
                && tok.ends_with(']') {
            &tok[1..tok.len() - 1]
        } else {
            tok
        };
        let clean = sanitize_token(clean);
        if !clean.is_empty() {
            out.push(clean);
        }
    }
    out.join(" · ")
}

/// Hasil: "disk,used,orig,compr,memUsed,ratioMilli,algo"
/// (byte; -1 = tidak tersedia).
pub fn stat_zram(disksize: &str, comp_algo: &str, mm_stat: &str,
                 swaps: &str, meminfo: &str) -> String {
    let mut disk = first_long(disksize);
    if disk <= 0 {
        disk = -1;
    }
    let (mut orig, mut compr, mut mem_used) = (-1i64, -1i64, -1i64);
    let f: Vec<&str> = mm_stat.split_whitespace().collect();
    if f.len() >= 3 {
        orig = first_long(f[0]);
        compr = first_long(f[1]);
        mem_used = first_long(f[2]);
    }
    let mut used = -1i64;
    for line in swaps.lines() {
        let f: Vec<&str> = line.split_whitespace().collect();
        if f.len() >= 4 && f[0].contains("zram") {
            let size_kib = first_long(f[2]);
            let used_kib = first_long(f[3]);
            if disk < 0 && size_kib > 0 {
                disk = size_kib * 1024;
            }
            if used_kib >= 0 {
                used = used_kib * 1024;
            }
            break;
        }
    }
    if disk < 0 {
        for line in meminfo.lines() {
            if let Some(rest) = line.strip_prefix("SwapTotal:") {
                let kib = first_long(rest);
                if kib > 0 {
                    disk = kib * 1024;
                }
                break;
            }
        }
    }
    let ratio_milli = if orig > 0 && compr > 0 {
        orig * 1000 / compr
    } else {
        -1
    };
    format!("{},{},{},{},{},{},{}", disk, used, orig, compr,
            mem_used, ratio_milli, active_token(comp_algo))
}

/// Hasil: "scheduler|tersedia|tcp|tcpTersedia".
pub fn stat_io(scheduler: &str, tcp: &str, tcp_avail: &str) -> String {
    format!("{}|{}|{}|{}", active_token(scheduler),
            token_list(scheduler), active_token(tcp),
            token_list(tcp_avail))
}

/// [rxBytes, txBytes, jumlahAntarmuka] dari /proc/net/dev,
/// loopback dikecualikan; rx -1 bila tidak ada antarmuka valid.
pub fn stat_net(dev: &str) -> [i64; 3] {
    let (mut rx, mut tx, mut ifaces) = (0i64, 0i64, 0i64);
    for line in dev.lines() {
        let colon = match line.find(':') {
            Some(c) => c,
            None => continue,
        };
        let name = line[..colon].trim();
        if name.is_empty() || name == "lo" {
            continue;
        }
        let f: Vec<&str> = line[colon + 1..].split_whitespace().collect();
        if f.len() < 9 {
            continue;
        }
        let r = first_long(f[0]);
        let t = first_long(f[8]);
        if r < 0 || t < 0 {
            continue;
        }
        rx += r;
        tx += t;
        ifaces += 1;
    }
    if ifaces == 0 {
        [-1, -1, 0]
    } else {
        [rx, tx, ifaces]
    }
}

// ---------- Parsing + validasi backup (whitelist sama dengan Java) ----------

const BACKUP_HEADER: &str = "# Mora Launcher backup";
const BACKUP_KEYS: &[(&str, char)] = &[
    // Fase 2.1 (v1.54): halaman dinamis, kunci generik; kunci lama
    // hanya diterima saat restore lalu dipetakan (validate_backup).
    ("homePages", 'i'),
    ("pinned_1", 's'), ("pinned_2", 's'), ("pinned_3", 's'),
    ("pinned_4", 's'), ("pinned_5", 's'), ("pinned_6", 's'),
    ("pinned_7", 's'), ("pinned_8", 's'),
    ("dock", 's'), ("hidden", 's'),
    ("pos_1", 's'), ("pos_2", 's'), ("pos_3", 's'), ("pos_4", 's'),
    ("pos_5", 's'), ("pos_6", 's'), ("pos_7", 's'), ("pos_8", 's'),
    ("folders", 's'),
    ("launchCounts", 's'), ("searchUrl", 's'),
    ("gestureDoubleTapAction", 's'), ("gestureSwipeRightAction", 's'),
    ("gestureSwipeLeftAction", 's'), ("iconPackPkg", 's'),
    ("gesturePinchInAction", 's'), ("gesturePinchOutAction", 's'),
    ("gestureTwoDownAction", 's'), ("gestureTwoUpAction", 's'),
    ("cols", 'i'), ("iconDp", 'i'), ("drawerCols", 'i'),
    ("drawerIconDp", 'i'), ("dockMax", 'i'), ("longPressMs", 'i'),
    ("clockStyle", 'i'), ("accent", 'i'),
    ("iconShape", 'i'), ("badgeStyle", 'i'),
    ("wallpaperBlurMode", 'i'), ("wallpaperBlurRadius", 'i'),
    ("hz120", 'b'), ("drawerAnim", 'b'), ("batterySaver", 'b'),
    ("labels", 'b'), ("dots", 'b'), ("monoIcons", 'b'), ("freePos", 'b'),
    ("glanceShow", 'b'), ("glanceBattery", 'b'), ("glanceStorage", 'b'),
    ("dockSearch", 'b'), ("dockAuto", 'b'), ("dockRing", 'b'),
    ("dockButton", 'b'), ("suggestions", 'b'), ("smartSearch", 'b'),
    ("webSuggestions", 'b'), ("drawerGrid", 'b'),
    ("searchContacts", 'b'), ("searchFiles", 'b'),
    ("searchSettings", 'b'), ("searchCalendar", 'b'),
    ("widgetWeather", 'b'),
    ("gestureSwipeUp", 'b'),
    ("gestureSwipeDown", 'b'), ("gestureDoubleTap", 'b'),
    ("gestureSwipeRight", 'b'), ("gestureLongPress", 'b'),
    ("lockDesktop", 'b'), ("drawerTabs", 'b'), ("drawerLabels", 'b'),
    ("ambientAccent", 'b'), ("smartBubbles", 'b'), ("smartCalc", 'b'),
    ("drawerScrubber", 'b'), ("drawerScrubberSide", 'i'),
    ("appCustom", 's'),
    ("pinnedShortcuts", 's'), ("monoSystem", 'b'),
    ("folderStyle", 'i'),
    ("iconGestures", 's'), ("iconGestureDot", 'b'),
    ("hiddenLock", 'b'),
    ("newAppDot", 'b'), ("newAppSeen", 's'), ("appBubbles", 'b'),
    // T.4 (v1.67): gestur tepi layar, default mati.
    ("edgeGestures", 'b'), ("edgeZoneDp", 'i'),
    ("edgeLeftTopAction", 's'), ("edgeLeftMidAction", 's'),
    ("edgeLeftBottomAction", 's'), ("edgeRightTopAction", 's'),
    ("edgeRightMidAction", 's'), ("edgeRightBottomAction", 's'),
    // T.5 (v1.68): wallpaper terjadwal dari folder SAF; izin
    // persisten SAF tidak ikut backup.
    ("wallpaperAuto", 'b'), ("wallpaperFolder", 's'),
    ("wallpaperIntervalH", 'i'), ("wallpaperLastMs", 's'),
    ("wallpaperLastUri", 's'),
    // N2 (v1.83): kartu sistem lanjutan Statistik, default mati.
    ("statsAdvanced", 'b'),
    // N1 (v1.84): kartu media At a Glance, default mati.
    ("glanceMedia", 'b'),
    // N3 (v1.85): kartu status ekosistem, default mati.
    ("ecosystemStatus", 'b'),
    // N5 (v1.89): riwayat pencarian, default mati. Hanya
    // toggle ikut backup; data riwayat tidak ikut backup.
    ("searchHistory", 'b'),
    // N4 (v1.90): prediksi sesuai jam + insight, default mati.
    // Hanya toggle ikut backup; data blok tidak ikut backup.
    ("predictByHour", 'b'),
    ("usageInsight", 'b'),
    ("perfMeter", 'b'),
    ("drawerBlackBg", 'b'),
    ("frostedMonet", 'b'),
    ("frostedIntensity", 'i'),
    ("statsBlackBg", 'b'),
    ("fontStyle", 'i'),
    ("themedMonet", 'b'),
    ("tiltPages", 'b'),
    ("glassStyle", 'i'),
    ("glassStyleV24", 'b'),
    ("glassStyleV25", 'b'),
    ("glassStyleV28", 'b'),
    ("glassStyleV29", 'b'),
    ("materialTheme", 'i'),
    // v3.3 pencarian typo drawer, default mati.
    ("searchTypo", 'b'),
];

fn clamp_backup_int(key: &str, v: i64) -> i64 {
    let range = match key {
        "cols" | "drawerCols" => Some((3, 8)),
        "iconDp" | "drawerIconDp" => Some((32, 96)),
        "dockMax" => Some((1, 8)),
        "longPressMs" => Some((200, 2000)),
        "clockStyle" => Some((0, 8)),
        "iconShape" => Some((0, 7)),
        "badgeStyle" => Some((0, 3)),
        "wallpaperBlurMode" => Some((0, 2)),
        "wallpaperBlurRadius" => Some((0, 100)),
        "drawerScrubberSide" => Some((0, 1)),
        "frostedIntensity" => Some((0, 2)),
        "fontStyle" => Some((0, 2)),
        "glassStyle" => Some((0, 4)),
        "materialTheme" => Some((0, 2)),
        "homePages" => Some((1, 8)),
        "folderStyle" => Some((0, 1)),
        "edgeZoneDp" => Some((8, 32)),
        "wallpaperIntervalH" => Some((1, 168)),
        _ => None,
    };
    match range {
        Some((lo, hi)) => v.clamp(lo, hi),
        None => v,
    }
}

fn valid_pkg_token(t: &str) -> bool {
    !t.is_empty() && t.split('.').all(|part| {
        !part.is_empty()
            && part.chars().all(|c| c.is_ascii_alphanumeric() || c == '_')
    })
}

/// v1.39: token identitas aplikasi. Format lama `pkg` tetap valid
/// (backup lama direstore lalu dimigrasi Java), format baru
/// `pkg/class#userId`. Aturan sama persis dengan validAppKeyToken
/// di MainActivity.java.
fn valid_app_key_token(t: &str) -> bool {
    if t.is_empty() || t.chars().count() > 512 {
        return false;
    }
    let slash = match t.find('/') {
        Some(i) => i,
        None => return valid_pkg_token(t),
    };
    if !valid_pkg_token(&t[..slash]) {
        return false;
    }
    let mut rest = &t[slash + 1..];
    if let Some(hash) = rest.find('#') {
        let user = &rest[hash + 1..];
        if user.is_empty() || user.len() > 10
                || !user.chars().all(|c| c.is_ascii_digit()) {
            return false;
        }
        rest = &rest[..hash];
    }
    let rest = rest.strip_prefix('.').unwrap_or(rest);
    !rest.is_empty() && rest.split('.').all(|part| {
        !part.is_empty() && part.chars().all(|c| {
            c.is_ascii_alphanumeric() || c == '_' || c == '$'
        })
    })
}


/// Token folder di dock (Fase 2.3, v1.57): folder_<id folder>,
/// aturan sama dengan CoreLogic.validFolderToken di Java.
fn valid_folder_token(t: &str) -> bool {
    match t.strip_prefix("folder_") {
        Some(id) => !id.is_empty() && id.chars().count() <= 32
            && id.chars().all(|c| c.is_ascii_alphanumeric() || c == '_'),
        None => false,
    }
}

/// Label custom base64url tanpa padding (Fase 1.2, v1.51):
/// decode manual supaya validator Rust sama ketatnya dengan Java
/// (UTF-8 valid, maks 40 karakter, tanpa karakter kontrol).
fn decode_custom_label(encoded: &str) -> Option<String> {
    decode_b64_text(encoded, 40, 160, true)
}

/// Teks base64url tanpa padding (label custom + shortcut terpin):
/// UTF-8 valid, batas karakter/byte, tanpa karakter kontrol.
fn decode_b64_text(encoded: &str, max_chars: usize,
        max_bytes: usize, allow_empty: bool) -> Option<String> {
    if encoded.is_empty() {
        return if allow_empty { Some(String::new()) } else { None };
    }
    if encoded.len() > (max_bytes + 2) / 3 * 4 + 4
            || encoded.len() % 4 == 1 {
        return None;
    }
    let val = |c: u8| -> Option<u32> {
        match c {
            b'A'..=b'Z' => Some((c - b'A') as u32),
            b'a'..=b'z' => Some((c - b'a' + 26) as u32),
            b'0'..=b'9' => Some((c - b'0' + 52) as u32),
            b'-' => Some(62),
            b'_' => Some(63),
            _ => None,
        }
    };
    let bytes = encoded.as_bytes();
    let mut out: Vec<u8> = Vec::new();
    let mut i = 0;
    while i + 4 <= bytes.len() {
        let n = (val(bytes[i])? << 18) | (val(bytes[i + 1])? << 12)
            | (val(bytes[i + 2])? << 6) | val(bytes[i + 3])?;
        out.extend_from_slice(&[(n >> 16) as u8, (n >> 8) as u8, n as u8]);
        i += 4;
    }
    match bytes.len() - i {
        0 => {}
        2 => {
            let n = (val(bytes[i])? << 18) | (val(bytes[i + 1])? << 12);
            // Bit sisa harus nol, sama seperti encoder kanonis Java.
            if n & 0xffff != 0 {
                return None;
            }
            out.push((n >> 16) as u8);
        }
        3 => {
            let n = (val(bytes[i])? << 18) | (val(bytes[i + 1])? << 12)
                | (val(bytes[i + 2])? << 6);
            if n & 0xff != 0 {
                return None;
            }
            out.extend_from_slice(&[(n >> 16) as u8, (n >> 8) as u8]);
        }
        _ => return None,
    }
    if out.len() > max_bytes {
        return None;
    }
    let label = String::from_utf8(out).ok()?;
    if label.is_empty() || label.chars().count() > max_chars
            || label.chars().any(|c| c.is_control()) {
        return None;
    }
    Some(label)
}

/// Format sama dengan CoreLogic.validateAppCustom di Java:
/// record ';', field kunci|source|labelBase64Url|packPkg.
fn validate_app_custom(value: &str) -> Option<String> {
    if value.is_empty() {
        return Some(value.to_string());
    }
    let records: Vec<&str> = value.split(';').collect();
    if records.len() > 512 {
        return None;
    }
    let mut keys = std::collections::HashSet::new();
    for rec in records {
        let f: Vec<&str> = rec.split('|').collect();
        if f.len() != 4 || !valid_app_key_token(f[0]) || !keys.insert(f[0]) {
            return None;
        }
        match f[1] {
            "" | "orig" | "mono" | "gallery" => {
                if !f[3].is_empty() {
                    return None;
                }
            }
            "pack" => {
                if !valid_pkg_token(f[3]) {
                    return None;
                }
            }
            _ => return None,
        }
        decode_custom_label(f[2])?;
        if f[1].is_empty() && f[2].is_empty() {
            return None;
        }
    }
    Some(value.to_string())
}

/// Format sama dengan CoreLogic.validatePinnedShortcuts di Java:
/// record ';', field idLokal|pkg|shortcutIdB64|labelB64|halaman.
/// Posisi bebas ikut pos_<n> (token shortcut_<id>).
fn validate_pinned_shortcuts(value: &str) -> Option<String> {
    if value.is_empty() {
        return Some(value.to_string());
    }
    let records: Vec<&str> = value.split(';').collect();
    if records.len() > 128 {
        return None;
    }
    let mut ids = std::collections::HashSet::new();
    let mut shortcuts = std::collections::HashSet::new();
    for rec in records {
        let f: Vec<&str> = rec.split('|').collect();
        if f.len() != 5 {
            return None;
        }
        if f[0].is_empty() || f[0].chars().count() > 32
                || !f[0].chars().all(|c| c.is_ascii_alphanumeric()
                    || c == '_')
                || !ids.insert(f[0]) {
            return None;
        }
        if !valid_pkg_token(f[1]) {
            return None;
        }
        let shortcut_id = decode_b64_text(f[2], 256, 1024, false)?;
        if !shortcuts.insert(format!("{}\0{}", f[1], shortcut_id)) {
            return None;
        }
        decode_b64_text(f[3], 80, 320, false)?;
        match f[4].parse::<i64>() {
            Ok(sp) if (0..=7).contains(&sp) => {}
            _ => return None,
        }
    }
    Some(value.to_string())
}

/// Format sama dengan CoreLogic.validateIconGestures di Java
/// (Fase 2.4, v1.59): record ';', field kunciIkon|atas|bawah.
/// Kunci ikon = kunci komponen aplikasi atau token folder_<id>.
/// Aksi: none, launcher:search|notifications|stats,
/// app:<kunci komponen>, folder:<id>, shortcut:<pkg>:<idB64>:
/// <labelB64>. Record dua-duanya none ditolak.
fn valid_icon_gesture_action(action: &str) -> bool {
    match action {
        "none" | "launcher:search" | "launcher:notifications"
        | "launcher:stats" => return true,
        _ => {}
    }
    if let Some(rest) = action.strip_prefix("app:") {
        // Token folder bukan target aplikasi (record mati).
        return !rest.starts_with("folder_")
            && valid_app_key_token(rest);
    }
    if let Some(rest) = action.strip_prefix("folder:") {
        return valid_folder_token(&format!("folder_{}", rest));
    }
    if let Some(rest) = action.strip_prefix("shortcut:") {
        let f: Vec<&str> = rest.split(':').collect();
        return f.len() == 3 && valid_pkg_token(f[0])
            && decode_b64_text(f[1], 256, 1024, false).is_some()
            && decode_b64_text(f[2], 80, 320, false).is_some();
    }
    false
}

fn validate_icon_gestures(value: &str) -> Option<String> {
    if value.is_empty() {
        return Some(value.to_string());
    }
    let records: Vec<&str> = value.split(';').collect();
    if records.len() > 512 {
        return None;
    }
    let mut keys = std::collections::HashSet::new();
    for rec in records {
        let f: Vec<&str> = rec.split('|').collect();
        if f.len() != 3
                || !(if f[0].starts_with("folder_") {
                        valid_folder_token(f[0])
                    } else {
                        valid_app_key_token(f[0])
                    })
                || !keys.insert(f[0])
                || !valid_icon_gesture_action(f[1])
                || !valid_icon_gesture_action(f[2])
                || (f[1] == "none" && f[2] == "none") {
            return None;
        }
    }
    Some(value.to_string())
}

fn is_page_key(key: &str, prefix: &str) -> bool {
    key.len() == prefix.len() + 1
        && key.starts_with(prefix)
        && matches!(key.as_bytes()[prefix.len()], b'1'..=b'8')
}

fn legacy_page_key(key: &str) -> Option<&'static str> {
    match key {
        "pinned" => Some("pinned_1"),
        "pinned2" => Some("pinned_2"),
        "homePos" => Some("pos_1"),
        "homePos2" => Some("pos_2"),
        _ => None,
    }
}

/// URI SAF wallpaper (T.5, v1.68): kosong atau content://,
/// aturan sama dengan CoreLogic.validWallpaperUri di Java.
fn valid_wallpaper_uri(value: &str) -> bool {
    value.is_empty()
        || (value.starts_with("content://")
            && value.chars().count() <= 1024
            && !value.chars().any(|c| c.is_control() || c == ' '))
}

/// Waktu ganti wallpaper terakhir (string angka ms >= 0).
fn valid_wallpaper_last_ms(value: &str) -> bool {
    !value.is_empty()
        && value.chars().count() <= 19
        && value.chars().all(|c| c.is_ascii_digit())
        && value.parse::<i64>().map(|v| v >= 0).unwrap_or(false)
}

fn validate_backup_string(key: &str, value: &str) -> Option<String> {
    if value.chars().count() > 65536 {
        return None;
    }
    // Kunci halaman generik + nama lama -> jalur validasi yang sama.
    let key = if is_page_key(key, "pinned_") {
        "pinned"
    } else if is_page_key(key, "pos_") {
        "homePos"
    } else if let Some(legacy) = legacy_page_key(key) {
        if legacy.starts_with("pinned") { "pinned" } else { "homePos" }
    } else {
        key
    };
    match key {
        "pinned" | "hidden" | "newAppSeen" => {
            if value.is_empty() {
                return Some(value.to_string());
            }
            if value.split(',').all(valid_app_key_token) {
                Some(value.to_string())
            } else {
                None
            }
        }
        "dock" => {
            // Fase 2.3 (v1.57): token folder_<id> sah di dock.
            if value.is_empty() {
                return Some(value.to_string());
            }
            if value.split(',').all(|t| {
                if t.starts_with("folder_") {
                    valid_folder_token(t)
                } else {
                    valid_app_key_token(t)
                }
            }) {
                Some(value.to_string())
            } else {
                None
            }
        }
        "homePos" => {
            if value.is_empty() {
                return Some(value.to_string());
            }
            let mut out: Vec<String> = Vec::new();
            for part in value.split(';') {
                let eq = part.rfind('=')?;
                if eq == 0 || !valid_app_key_token(&part[..eq]) {
                    return None;
                }
                let xy: Vec<&str> = part[eq + 1..].split(':').collect();
                if xy.len() != 2 {
                    return None;
                }
                let x: f32 = xy[0].parse().ok()?;
                let y: f32 = xy[1].parse().ok()?;
                if !x.is_finite() || !y.is_finite() {
                    return None;
                }
                out.push(format!("{}={:.1}:{:.1}", &part[..eq],
                                 x.clamp(0.0, 1000.0), y.clamp(0.0, 1000.0)));
            }
            Some(out.join(";"))
        }
        "folders" => {
            if value.is_empty() {
                return Some(value.to_string());
            }
            let records: Vec<&str> = value.split(';').collect();
            if records.len() > 64 {
                return None;
            }
            let mut ids = std::collections::HashSet::new();
            for rec in records {
                let f: Vec<&str> = rec.split('~').collect();
                if f.len() != 4 {
                    return None;
                }
                if f[0].is_empty() || f[0].chars().count() > 32
                        || !f[0].chars().all(|c| c.is_ascii_alphanumeric()
                            || c == '_')
                        || !ids.insert(f[0]) {
                    return None;
                }
                match f[1].parse::<i64>() {
                    Ok(fp) if (0..=7).contains(&fp) => {}
                    _ => return None,
                }
                if f[2].is_empty() || f[2].chars().count() > 40
                        || f[2].contains('=')
                        || f[2].chars().any(|c| c.is_control()) {
                    return None;
                }
                if !f[3].is_empty() {
                    let pkgs: Vec<&str> = f[3].split(',').collect();
                    if pkgs.len() > 256
                            || !pkgs.iter().all(|t| valid_app_key_token(t)) {
                        return None;
                    }
                }
            }
            Some(value.to_string())
        }
        "launchCounts" => {
            if value.is_empty() {
                return Some(value.to_string());
            }
            for part in value.split(',') {
                let eq = part.rfind('=')?;
                if eq == 0 || !valid_app_key_token(&part[..eq]) {
                    return None;
                }
                let n: i64 = part[eq + 1..].parse().ok()?;
                if !(0..=1_000_000).contains(&n) {
                    return None;
                }
            }
            Some(value.to_string())
        }
        "appCustom" => validate_app_custom(value),
        "pinnedShortcuts" => validate_pinned_shortcuts(value),
        "iconGestures" => validate_icon_gestures(value),
        "iconPackPkg" => {
            if value.is_empty() || valid_pkg_token(value) {
                Some(value.to_string())
            } else {
                None
            }
        }
        "searchUrl" => {
            if (value.starts_with("https://") || value.starts_with("http://"))
                && value.chars().count() <= 512 {
                Some(value.to_string())
            } else {
                None
            }
        }
        // T.5 (v1.68): URI SAF folder/gambar terakhir + waktu ms,
        // aturan sama dengan CoreLogic di Java.
        "wallpaperFolder" | "wallpaperLastUri" => {
            if valid_wallpaper_uri(value) {
                Some(value.to_string())
            } else {
                None
            }
        }
        "wallpaperLastMs" => {
            if valid_wallpaper_last_ms(value) {
                Some(value.to_string())
            } else {
                None
            }
        }
        "gestureDoubleTapAction" | "gestureSwipeRightAction"
        | "gestureSwipeLeftAction" | "gesturePinchInAction"
        | "gesturePinchOutAction" | "gestureTwoDownAction"
        | "gestureTwoUpAction"
        | "edgeLeftTopAction" | "edgeLeftMidAction"
        | "edgeLeftBottomAction" | "edgeRightTopAction"
        | "edgeRightMidAction" | "edgeRightBottomAction" => {
            match value {
                "none" | "sleep" | "drawer" | "search" | "notifications"
                | "settings" | "stats" | "hidden" => Some(value.to_string()),
                _ => None,
            }
        }
        _ => None,
    }
}

/// Hasil: "OK\nkunci=t:nilai..." (sudah ternormalisasi) atau
/// "ERR:alasan". Seluruh file ditolak bila satu baris tidak valid,
/// sama seperti parser Java v1.17.
pub fn validate_backup(content: &str) -> String {
    let mut header_seen = false;
    let mut seen: HashSet<String> = HashSet::new();
    let mut out: Vec<String> = Vec::new();
    let mut lines = 0usize;
    for line in content.lines() {
        lines += 1;
        if lines > 10000 {
            return "ERR:file terlalu besar".to_string();
        }
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if !header_seen {
            if trimmed.starts_with(BACKUP_HEADER) {
                header_seen = true;
                continue;
            }
            return "ERR:header backup Mora Launcher tidak ditemukan".to_string();
        }
        if trimmed.starts_with('#') {
            continue;
        }
        let eq = match line.find('=') {
            Some(i) if i >= 2 && line.len() >= i + 3
                && line.as_bytes()[i + 2] == b':' => i,
            _ => return format!("ERR:baris tidak valid: {}", trimmed),
        };
        let raw_key = &line[..eq];
        // Backup lama (<=v1.53): petakan kunci halaman lama ke
        // skema generik; dobel dengan kunci baru ditolak.
        let key: &str = legacy_page_key(raw_key).unwrap_or(raw_key);
        let spec = BACKUP_KEYS.iter().find(|(k, _)| *k == key);
        let (_, ty) = match spec {
            Some(s) => s,
            None => return format!(
                "ERR:kunci tidak dikenal: {}", raw_key),
        };
        if !seen.insert(key.to_string()) {
            return format!("ERR:kunci dobel: {}", key);
        }
        if line.as_bytes()[eq + 1] as char != *ty {
            return format!("ERR:tipe salah untuk {}", key);
        }
        let value = &line[eq + 3..];
        match ty {
            'b' => {
                if value != "true" && value != "false" {
                    return format!(
                        "ERR:nilai boolean tidak valid untuk {}", key);
                }
                out.push(format!("{}=b:{}", key, value));
            }
            'i' => {
                let parsed: i64 = match value.trim().parse() {
                    Ok(n) => n,
                    Err(_) => return format!(
                        "ERR:nilai angka tidak valid untuk {}", key),
                };
                if parsed < i32::MIN as i64 || parsed > i32::MAX as i64 {
                    return format!(
                        "ERR:nilai angka tidak valid untuk {}", key);
                }
                out.push(format!("{}=i:{}", key,
                                 clamp_backup_int(key, parsed)));
            }
            _ => match validate_backup_string(key, value) {
                Some(checked) => out.push(format!("{}=s:{}", key, checked)),
                None => return format!("ERR:nilai tidak valid untuk {}", key),
            },
        }
    }
    if !header_seen {
        return "ERR:header backup Mora Launcher tidak ditemukan".to_string();
    }
    format!("OK\n{}", out.join("\n"))
}

// ---------- JNI bridge: com.mora.launcher.NativeCore ----------

fn jstr(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|v| v.into()).unwrap_or_default()
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|v| v.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_nativeVersion(
    mut env: JNIEnv, _class: JClass) -> jstring {
    to_jstring(&mut env, "mora-native 1.23 (Rust)")
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_normalizeNative(
    mut env: JNIEnv, _class: JClass, input: JString) -> jstring {
    let s = jstr(&mut env, &input);
    to_jstring(&mut env, &normalize(&s))
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_searchScoreNative(
    mut env: JNIEnv, _class: JClass, label: JString, pkg: JString,
    query: JString, count: jint, pinned: jboolean, dock: jboolean) -> jint {
    let (l, p, q) = (jstr(&mut env, &label), jstr(&mut env, &pkg),
                      jstr(&mut env, &query));
    search_score(&l, &p, &q, count, pinned != 0, dock != 0)
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_glyphForNative(
    mut env: JNIEnv, _class: JClass, pkg: JString, label: JString) -> jint {
    let (p, l) = (jstr(&mut env, &pkg), jstr(&mut env, &label));
    glyph_for(&p, &l)
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statCpuNative(
    env: JNIEnv, _class: JClass) -> jlongArray {
    match env.new_long_array(5) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &stat_cpu());
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_cpuGovernorNative(
    mut env: JNIEnv, _class: JClass) -> jstring {
    to_jstring(&mut env, &cpu_governor())
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statGpuNative(
    env: JNIEnv, _class: JClass) -> jlongArray {
    match env.new_long_array(3) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &stat_gpu());
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statThermalNative(
    env: JNIEnv, _class: JClass) -> jfloatArray {
    match env.new_float_array(2) {
        Ok(arr) => {
            let _ = env.set_float_array_region(&arr, 0, &stat_thermal());
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_validateBackupNative(
    mut env: JNIEnv, _class: JClass, content: JString) -> jstring {
    let s = jstr(&mut env, &content);
    to_jstring(&mut env, &validate_backup(&s))
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statZramNative(
    mut env: JNIEnv, _class: JClass, disksize: JString,
    comp_algo: JString, mm_stat: JString, swaps: JString,
    meminfo: JString) -> jstring {
    let (a, b, c, d, e) = (jstr(&mut env, &disksize),
        jstr(&mut env, &comp_algo), jstr(&mut env, &mm_stat),
        jstr(&mut env, &swaps), jstr(&mut env, &meminfo));
    to_jstring(&mut env, &stat_zram(&a, &b, &c, &d, &e))
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statIoNative(
    mut env: JNIEnv, _class: JClass, scheduler: JString,
    tcp: JString, tcp_avail: JString) -> jstring {
    let (a, b, c) = (jstr(&mut env, &scheduler),
        jstr(&mut env, &tcp), jstr(&mut env, &tcp_avail));
    to_jstring(&mut env, &stat_io(&a, &b, &c))
}

#[no_mangle]
pub extern "system" fn Java_com_mora_launcher_NativeCore_statNetNative(
    mut env: JNIEnv, _class: JClass, dev: JString) -> jlongArray {
    let s = jstr(&mut env, &dev);
    match env.new_long_array(3) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &stat_net(&s));
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

// Hindari peringatan unused untuk JObject pada sebagian versi jni.
#[allow(dead_code)]
fn _unused(_: JObject) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalize_strips_accents() {
        assert_eq!(normalize("  Café Über "), "cafe uber");
        assert_eq!(normalize("WhatsApp"), "whatsapp");
    }

    #[test]
    fn search_scores_match_java() {
        assert_eq!(search_score("WhatsApp", "com.whatsapp", "wa", 0, false, false), 850);
        assert_eq!(search_score("TikTok", "com.ss.android.ugc.trill", "tt", 10, true, true), 850 + 40 + 25 + 20);
        assert!(search_score("Fennec", "org.mozilla.fennec_fdroid", "fnc", 0, false, false) >= 450);
        assert_eq!(search_score("Fennec", "org.mozilla.fennec_fdroid", "zzz", 0, false, false), -1);
        assert_eq!(search_score("Kamera", "com.cam", "kamera", 0, false, false), 1000);
    }

    #[test]
    fn glyph_mapping() {
        assert_eq!(glyph_for("com.whatsapp", "WhatsApp"), 7);
        assert_eq!(glyph_for("org.mozilla.fennec_fdroid", "Fennec"), 9);
        assert_eq!(glyph_for("com.example.camera", "Camera"), 19);
        assert_eq!(glyph_for("com.example.unknown", "Zzz"), 0);
    }

    #[test]
    fn backup_validation() {
        let good = "# Mora Launcher backup v2\ncols=i:99\nclockStyle=i:99\nhz120=b:true\npinned=s:com.whatsapp,org.mozilla.fennec_fdroid\nhomePos=s:com.whatsapp=1200:-5\n";
        let out = validate_backup(good);
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("cols=i:8"), "{}", out);
        assert!(out.contains("clockStyle=i:8"), "{}", out);
        assert!(out.contains("pos_1=s:com.whatsapp=1000.0:0.0"), "{}", out);
        let v133 = "# Mora Launcher backup\niconPackPkg=s:com.example.iconpack\nwallpaperBlurMode=i:9\nwallpaperBlurRadius=i:999\nwidgetWeather=b:false\n";
        let out133 = validate_backup(v133);
        assert!(out133.contains("wallpaperBlurMode=i:2"), "{}", out133);
        assert!(out133.contains("wallpaperBlurRadius=i:100"), "{}", out133);
        let v134 = "# Mora Launcher backup\npinned2=s:com.whatsapp\nhomePos2=s:com.whatsapp=10:20\nfolders=s:f1~1~Sosial~com.whatsapp,org.telegram.messenger;f2~0~Kosong~\n";
        assert!(validate_backup(v134).starts_with("OK\n"));
        let v135 = "# Mora Launcher backup\niconShape=i:99\nbadgeStyle=i:9\nlockDesktop=b:true\ndrawerTabs=b:true\ndrawerLabels=b:true\ngesturePinchInAction=s:settings\ngestureTwoDownAction=s:notifications\nambientAccent=b:true\nsmartBubbles=b:true\nsmartCalc=b:false\n";
        let out135 = validate_backup(v135);
        assert!(out135.starts_with("OK\n"), "{}", out135);
        assert!(out135.contains("iconShape=i:7"), "{}", out135);
        assert!(out135.contains("badgeStyle=i:3"), "{}", out135);
        assert!(validate_backup(
            "# Mora Launcher backup\ngesturePinchInAction=s:evil\n")
            .starts_with("ERR:"));
        assert!(validate_backup(
            "# Mora Launcher backup\nfolders=s:f1~8~Rusak~com.whatsapp\n")
            .starts_with("ERR:"));
        assert!(validate_backup(
            "# Mora Launcher backup\nfolders=s:f1~1~A~com.whatsapp;f1~0~B~\n")
            .starts_with("ERR:"));
        assert!(validate_backup(
            "# Mora Launcher backup\niconPackPkg=s:bad-pkg!\n")
            .starts_with("ERR:"));
        assert!(validate_backup("cols=i:5\n").starts_with("ERR:header"));
        assert!(validate_backup("# Mora Launcher backup\nevil=s:x\n")
            .starts_with("ERR:kunci tidak dikenal"));
        assert!(validate_backup("# Mora Launcher backup\ncols=b:true\n")
            .starts_with("ERR:tipe salah"));
        assert!(validate_backup("# Mora Launcher backup\ncols=i:5\ncols=i:6\n")
            .starts_with("ERR:kunci dobel"));
        assert!(validate_backup("# Mora Launcher backup\npinned=s:bad-pkg!\n")
            .starts_with("ERR:nilai tidak valid"));
        // v1.39: kunci komponen+user valid di semua kunci identitas,
        // kunci paket lama tetap valid untuk migrasi saat restore.
        let v139 = "# Mora Launcher backup\npinned=s:com.whatsapp/com.whatsapp.Main#0,com.whatsapp/com.whatsapp.Second#0\npinned2=s:com.whatsapp\ndock=s:org.mozilla.fennec_fdroid/org.mozilla.fennec_fdroid.App#0\nhidden=s:com.example/com.example.Hidden#0\nhomePos=s:com.whatsapp/com.whatsapp.Main#0=10:20;folder_f1=30:40\nfolders=s:f1~0~Sosial~com.whatsapp/com.whatsapp.Main#0,com.whatsapp\nlaunchCounts=s:com.whatsapp/com.whatsapp.Main#0=7,com.whatsapp=3\n";
        let out139 = validate_backup(v139);
        assert!(out139.starts_with("OK\n"), "{}", out139);
        assert!(out139.contains(
            "pinned_1=s:com.whatsapp/com.whatsapp.Main#0,com.whatsapp/com.whatsapp.Second#0"),
            "{}", out139);
        assert!(valid_app_key_token("com.example/.Main#0"));
        assert!(valid_app_key_token("com.example/com.example.Outer$Inner#10"));
        assert!(!valid_app_key_token("com.example/"));
        assert!(!valid_app_key_token("com.example/com.example.Main#x"));
        assert!(!valid_app_key_token("bad-pkg!/com.example.Main#0"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinned=s:com.example/com.example.Main#x\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\nlaunchCounts=s:com.example/=3\n")
            .starts_with("ERR:nilai tidak valid"));
        // v1.49: scrubber huruf drawer, sisi di-clamp 0..1.
        let v149 = "# Mora Launcher backup\ndrawerScrubber=b:true\ndrawerScrubberSide=i:9\n";
        let out149 = validate_backup(v149);
        assert!(out149.starts_with("OK\n"), "{}", out149);
        assert!(out149.contains("drawerScrubber=b:true"), "{}", out149);
        assert!(out149.contains("drawerScrubberSide=i:1"), "{}", out149);
        assert!(validate_backup(
            "# Mora Launcher backup\ndrawerScrubberSide=b:true\n")
            .starts_with("ERR:tipe salah"));
        // v1.51: kustomisasi per aplikasi. Label "Chat Ku" =
        // Q2hhdCBLdQ (base64url tanpa padding).
        let v151 = "# Mora Launcher backup\nappCustom=s:com.whatsapp/com.whatsapp.Main#0|mono|Q2hhdCBLdQ|;org.mozilla.fennec_fdroid/org.mozilla.fennec_fdroid.App#0|pack||com.example.iconpack;com.example/com.example.Main#0|gallery||\n";
        let out151 = validate_backup(v151);
        assert!(out151.starts_with("OK\n"), "{}", out151);
        assert!(out151.contains("appCustom=s:com.whatsapp"), "{}", out151);
        assert_eq!(decode_custom_label("Q2hhdCBLdQ").as_deref(),
                   Some("Chat Ku"));
        assert!(validate_backup(
            "# Mora Launcher backup\nappCustom=s:com.example/com.example.Main#0|evil||\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\nappCustom=s:com.example/com.example.Main#0|pack||bad-pkg!\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\nappCustom=s:com.example/com.example.Main#0|mono|!!!|\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\nappCustom=s:com.example/com.example.Main#0|mono||;com.example/com.example.Main#0|orig||\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\nappCustom=s:com.example/com.example.Main#0|||\n")
            .starts_with("ERR:nilai tidak valid"));
        // v1.52: shortcut terpin. "chat_123"=Y2hhdF8xMjM,
        // "Chat Ibu"=Q2hhdCBJYnU, posisi ikut homePos.
        let v152 = "# Mora Launcher backup\npinnedShortcuts=s:s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|0;s2|com.example.camera|c2VsZmll|S2FtZXJhIHNlbGZpZQ|1\nhomePos=s:shortcut_s1=10:20\nhomePos2=s:shortcut_s2=30:40\n";
        let out152 = validate_backup(v152);
        assert!(out152.starts_with("OK\n"), "{}", out152);
        assert!(out152.contains("pinnedShortcuts=s:s1|com.whatsapp"),
                "{}", out152);
        // Dobel pkg+id, halaman rusak, id/label rusak ditolak.
        assert!(validate_backup(
            "# Mora Launcher backup\npinnedShortcuts=s:s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|0;s2|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|1\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinnedShortcuts=s:s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|8\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinnedShortcuts=s:s1|bad-pkg!|Y2hhdF8xMjM|Q2hhdCBJYnU|0\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinnedShortcuts=s:s1|com.whatsapp|!!!|Q2hhdCBJYnU|0\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinnedShortcuts=s:s1|com.whatsapp|Y2hhdF8xMjM||0\n")
            .starts_with("ERR:nilai tidak valid"));
    }

    #[test]
    fn dynamic_pages_backup() {
        // v1.54 (Fase 2.1): skema generik + header v3, homePages
        // di-clamp 2..8, folder/shortcut halaman 0..7 valid.
        let v154 = "# Mora Launcher backup v3\nhomePages=i:99\npinned_3=s:com.whatsapp\npos_3=s:com.whatsapp=10:20\nfolders=s:f1~7~Jauh~com.whatsapp\npinnedShortcuts=s:s1|com.whatsapp|Y2hhdF8xMjM|Q2hhdCBJYnU|7\n";
        let out = validate_backup(v154);
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("homePages=i:8"), "{}", out);
        let v23 = "# Mora Launcher backup v3\nhomePages=i:1\nthemedMonet=b:true\ntiltPages=b:false\nglassStyle=i:9\nglassStyleV25=b:true\nglassStyleV29=b:true\nmaterialTheme=i:9\n";
        let out23 = validate_backup(v23);
        assert!(out23.contains("homePages=i:1"), "{}", out23);
        assert!(out23.contains("glassStyle=i:4"), "{}", out23);
        assert!(out23.contains("glassStyleV25=b:true"), "{}", out23);
        assert!(out23.contains("glassStyleV29=b:true"), "{}", out23);
        assert!(out23.contains("materialTheme=i:2"), "{}", out23);
        assert!(out.contains("pinned_3=s:com.whatsapp"), "{}", out);
        // Backup lama dipetakan ke kunci generik.
        let legacy = validate_backup(
            "# Mora Launcher backup v2\npinned=s:com.whatsapp\npinned2=s:org.telegram.messenger\nhomePos=s:com.whatsapp=1:2\nhomePos2=s:org.telegram.messenger=3:4\n");
        assert!(legacy.contains("pinned_1=s:com.whatsapp"), "{}", legacy);
        assert!(legacy.contains("pinned_2=s:org.telegram.messenger"),
                "{}", legacy);
        assert!(legacy.contains("pos_2=s:org.telegram.messenger=3.0:4.0"),
                "{}", legacy);
        // Lama + baru untuk halaman sama = dobel, ditolak.
        assert!(validate_backup(
            "# Mora Launcher backup\npinned=s:com.whatsapp\npinned_1=s:com.whatsapp\n")
            .starts_with("ERR:kunci dobel"));
        assert!(validate_backup(
            "# Mora Launcher backup\npinned_9=s:com.whatsapp\n")
            .starts_with("ERR:kunci tidak dikenal"));
        assert!(validate_backup(
            "# Mora Launcher backup\nhomePages=b:true\n")
            .starts_with("ERR:tipe salah"));
    }

    #[test]
    fn mono_system_backup() {
        // v1.53: toggle monochrome sistem ikut backup.
        let out = validate_backup(
            "# Mora Launcher backup\nmonoSystem=b:false\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("monoSystem=b:false"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nmonoSystem=i:1\n")
            .starts_with("ERR:tipe salah"));
    }

    #[test]
    fn folder_dock_backup() {
        // v1.57 (Fase 2.3): token folder di dock + folderStyle
        // di-clamp 0..1; backup lama dock aplikasi saja tetap OK.
        let out = validate_backup(
            "# Mora Launcher backup\ndock=s:com.whatsapp,folder_f123\nfolderStyle=i:9\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("dock=s:com.whatsapp,folder_f123"), "{}", out);
        assert!(out.contains("folderStyle=i:1"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\ndock=s:folder_\n")
            .starts_with("ERR:nilai tidak valid"));
        assert!(validate_backup(
            "# Mora Launcher backup\ndock=s:folder_bad-id!\n")
            .starts_with("ERR:nilai tidak valid"));
    }

    #[test]
    fn icon_gestures_backup() {
        // v1.59 (Fase 2.4): gestur per ikon + toggle titik
        // indikator ikut backup; backup lama tanpa kunci ini OK.
        let out = validate_backup(
            "# Mora Launcher backup\niconGestures=s:com.whatsapp/com.whatsapp.Main#0|shortcut:com.whatsapp:Y2hhdF8xMjM:Q2hhdCBJYnU|launcher:stats;folder_f1|app:org.telegram.messenger/org.telegram.messenger.DefaultIcon#0|folder:f2\niconGestureDot=b:false\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("iconGestureDot=b:false"), "{}", out);
        // Dua-duanya none, aksi asing, kunci dobel, shortcut
        // base64 rusak, dan tipe salah ditolak seluruhnya.
        for bad in [
            "# Mora Launcher backup\niconGestures=s:com.whatsapp|none|none\n",
            "# Mora Launcher backup\niconGestures=s:com.whatsapp|evil|none\n",
            "# Mora Launcher backup\niconGestures=s:com.whatsapp|launcher:search|none;com.whatsapp|none|launcher:stats\n",
            "# Mora Launcher backup\niconGestures=s:com.whatsapp|shortcut:com.whatsapp:!!!:Q2hhdA|none\n",
            "# Mora Launcher backup\niconGestures=s:folder_bad-id|launcher:search|none\n",
            "# Mora Launcher backup\niconGestures=s:folder_|launcher:search|none\n",
            "# Mora Launcher backup\niconGestures=s:com.whatsapp|app:folder_f1|none\n",
            "# Mora Launcher backup\niconGestureDot=i:1\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn settings_calendar_search_backup() {
        // v1.61 (Fase 3.1): toggle pencarian pengaturan +
        // kalender ikut backup; backup lama tanpa kunci OK.
        let out = validate_backup(
            "# Mora Launcher backup\nsearchSettings=b:false\nsearchCalendar=b:true\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("searchSettings=b:false"), "{}", out);
        assert!(out.contains("searchCalendar=b:true"), "{}", out);
        for bad in [
            "# Mora Launcher backup\nsearchSettings=i:1\n",
            "# Mora Launcher backup\nsearchCalendar=s:ya\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn hidden_lock_backup() {
        // v1.62 (Fase 3.2): toggle kunci aplikasi tersembunyi
        // ikut backup; backup lama tanpa kunci ini OK.
        let out = validate_backup(
            "# Mora Launcher backup\nhiddenLock=b:true\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("hiddenLock=b:true"), "{}", out);
        for bad in [
            "# Mora Launcher backup\nhiddenLock=i:1\n",
            "# Mora Launcher backup\nhiddenLock=s:ya\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn new_app_bubble_backup() {
        // v1.65 (T.2 + App Bubbles): toggle penanda aplikasi
        // baru, daftar seen, toggle bubble ikut backup; backup
        // lama tanpa kunci ini OK.
        let out = validate_backup(
            "# Mora Launcher backup\nnewAppDot=b:false\nnewAppSeen=s:com.whatsapp,org.telegram.messenger\nappBubbles=b:true\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("newAppDot=b:false"), "{}", out);
        assert!(out.contains(
            "newAppSeen=s:com.whatsapp,org.telegram.messenger"),
            "{}", out);
        assert!(out.contains("appBubbles=b:true"), "{}", out);
        for bad in [
            "# Mora Launcher backup\nnewAppDot=i:1\n",
            "# Mora Launcher backup\nnewAppSeen=s:com.x;reboot\n",
            "# Mora Launcher backup\nappBubbles=s:ya\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn edge_gesture_backup() {
        // v1.67 (T.4): toggle, lebar zona (di-clamp 8..32),
        // dan 6 aksi tepi ikut backup; backup lama tanpa
        // kunci ini OK, aksi asing ditolak.
        let out = validate_backup(
            "# Mora Launcher backup\nedgeGestures=b:true\nedgeZoneDp=i:99\nedgeLeftTopAction=s:notifications\nedgeLeftMidAction=s:search\nedgeLeftBottomAction=s:drawer\nedgeRightTopAction=s:settings\nedgeRightMidAction=s:stats\nedgeRightBottomAction=s:sleep\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("edgeGestures=b:true"), "{}", out);
        assert!(out.contains("edgeZoneDp=i:32"), "{}", out);
        assert!(out.contains("edgeRightBottomAction=s:sleep"),
                "{}", out);
        for bad in [
            "# Mora Launcher backup\nedgeGestures=i:1\n",
            "# Mora Launcher backup\nedgeZoneDp=s:lebar\n",
            "# Mora Launcher backup\nedgeLeftMidAction=s:terbang\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn wallpaper_schedule_backup() {
        // v1.68 (T.5): toggle, folder SAF, interval (di-clamp
        // 1..168), waktu + URI terakhir ikut backup; backup
        // lama tanpa kunci ini OK, URI/waktu rusak ditolak.
        let out = validate_backup(
            "# Mora Launcher backup\nwallpaperAuto=b:true\nwallpaperFolder=s:content://com.android.externalstorage.documents/tree/primary%3APictures%2FWallpaper\nwallpaperIntervalH=i:999\nwallpaperLastMs=s:1766000000000\nwallpaperLastUri=s:content://com.android.externalstorage.documents/tree/primary%3APictures%2FWallpaper/document/primary%3APictures%2FWallpaper%2Fa.jpg\n");
        assert!(out.starts_with("OK\n"), "{}", out);
        assert!(out.contains("wallpaperAuto=b:true"), "{}", out);
        assert!(out.contains("wallpaperIntervalH=i:168"), "{}", out);
        assert!(out.contains("wallpaperLastMs=s:1766000000000"),
                "{}", out);
        // Folder kosong = belum dipilih, tetap sah.
        let empty = validate_backup(
            "# Mora Launcher backup\nwallpaperAuto=b:false\nwallpaperFolder=s:\nwallpaperLastMs=s:0\nwallpaperLastUri=s:\n");
        assert!(empty.starts_with("OK\n"), "{}", empty);
        for bad in [
            "# Mora Launcher backup\nwallpaperAuto=i:1\n",
            "# Mora Launcher backup\nwallpaperFolder=s:/sdcard/Pictures\n",
            "# Mora Launcher backup\nwallpaperFolder=s:content://x y\n",
            "# Mora Launcher backup\nwallpaperLastMs=s:kemarin\n",
            "# Mora Launcher backup\nwallpaperLastMs=s:-5\n",
            "# Mora Launcher backup\nwallpaperLastUri=s:https://example.com/a.jpg\n",
        ] {
            assert!(validate_backup(bad).starts_with("ERR:"),
                    "{}", bad);
        }
    }

    #[test]
    fn stats_shapes() {
        assert_eq!(stat_cpu().len(), 5);
        assert_eq!(stat_gpu().len(), 3);
        assert_eq!(stat_thermal().len(), 2);
    }

    #[test]
    fn stat_zram_parser() {
        // Contoh isi file nyata sweet2-ish.
        let out = stat_zram(
            "4294967296\n",
            "lzo lzo-rle [lz4] zstd\n",
            "1073741824 377487360 402653184 0 536870912 12 0 3 0\n",
            "Filename\t\t\t\tType\t\tSize\t\tUsed\t\tPriority\n\
             /dev/block/zram0\t\t\tpartition\t4194300\t1048576\t-2\n",
            "MemTotal:        7845216 kB\nSwapTotal:       4194300 kB\n\
             SwapFree:        3145724 kB\n");
        assert_eq!(out,
            "4294967296,1073741824,1073741824,377487360,402653184,2844,lz4");
        // disksize tidak terbaca: ukuran dari /proc/swaps.
        let out = stat_zram("", "[zstd]", "", 
            "/dev/block/zram0 partition 2097152 0 -2\n", "");
        assert_eq!(out, "2147483648,0,-1,-1,-1,-1,zstd");
        // Semua kosong/rusak: tidak tersedia, tidak panic.
        assert_eq!(stat_zram("", "", "", "", ""),
                   "-1,-1,-1,-1,-1,-1,");
        assert_eq!(stat_zram("abc", "a b", "x y", "rusak", "SwapTotal: x"),
                   "-1,-1,-1,-1,-1,-1,");
        // mm_stat nol (ZRAM kosong): rasio tidak tersedia.
        let out = stat_zram("1073741824", "lz4", "0 0 0 0 0 0 0 0 0",
                            "", "");
        assert_eq!(out, "1073741824,-1,0,0,0,-1,lz4");
    }

    #[test]
    fn stat_io_parser() {
        assert_eq!(
            stat_io("[mq-deadline] none\n", "bbr\n", "reno cubic bbr\n"),
            "mq-deadline|mq-deadline · none|bbr|reno · cubic · bbr");
        assert_eq!(stat_io("none [bfq] kyber", "cubic", ""),
                   "bfq|none · bfq · kyber|cubic|");
        assert_eq!(stat_io("", "", ""), "|||");
        assert_eq!(stat_io("rusak!! [x]", "a b", "ok!!"),
                   "x|x||");
        // token_list membuang token rusak, active_token menolaknya.
        assert_eq!(stat_io("[none]", "bbr2", "bbr2 reno"),
                   "none|none|bbr2|bbr2 · reno");
    }

    #[test]
    fn stat_net_parser() {
        let dev = "Inter-|   Receive                                                |  Transmit\n\
             face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n\
                lo: 123456 100 0 0 0 0 0 0 123456 100 0 0 0 0 0 0\n\
             wlan0: 1000000 900 0 0 0 0 0 0 200000 800 0 0 0 0 0 0\n\
              rmnet0: 500000 400 0 0 0 0 0 0 100000 300 0 0 0 0 0 0\n";
        assert_eq!(stat_net(dev), [1500000, 300000, 2]);
        assert_eq!(stat_net(""), [-1, -1, 0]);
        assert_eq!(stat_net("rusak tanpa titik dua\nlo: 1 2 3\n"),
                   [-1, -1, 0]);
        // Baris rusak dilewati, yang valid tetap dihitung.
        let dev = "wlan0: abc 1 0 0 0 0 0 0 5 1 0 0 0 0 0 0\n\
                   wlan1: 10 1 0 0 0 0 0 0 20 1 0 0 0 0 0 0\n";
        assert_eq!(stat_net(dev), [10, 20, 1]);
    }

    #[test]
    fn glance_media_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\nglanceMedia=b:true\n");
        assert!(out.contains("glanceMedia=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nglanceMedia=i:1\n")
            .starts_with("ERR:"));
        // Backup lama tanpa kunci ini tetap diterima.
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn search_typo_backup_v33() {
        let out = validate_backup(
            "# Mora Launcher backup\nsearchTypo=b:true\niconShape=i:7\nbadgeStyle=i:3\n");
        assert!(out.contains("searchTypo=b:true"), "{}", out);
        assert!(out.contains("iconShape=i:7"), "{}", out);
        assert!(out.contains("badgeStyle=i:3"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nsearchTypo=i:1\n")
            .starts_with("ERR:"));
        // Backup lama tanpa kunci v3.3 tetap diterima.
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn ecosystem_status_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\necosystemStatus=b:true\n");
        assert!(out.contains("ecosystemStatus=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\necosystemStatus=i:1\n")
            .starts_with("ERR:"));
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn search_history_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\nsearchHistory=b:true\n");
        assert!(out.contains("searchHistory=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nsearchHistory=i:1\n")
            .starts_with("ERR:"));
        // Data riwayat tidak ikut backup: kunci data asing.
        assert!(validate_backup(
            "# Mora Launcher backup\nsearchHistoryData=s:wa\n")
            .starts_with("ERR:"));
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn usage_predictor_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\npredictByHour=b:true\nusageInsight=b:true\n");
        assert!(out.contains("predictByHour=b:true"), "{}", out);
        assert!(out.contains("usageInsight=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\npredictByHour=i:1\n")
            .starts_with("ERR:"));
        // Data hitungan blok tidak ikut backup: kunci asing.
        assert!(validate_backup(
            "# Mora Launcher backup\npredictData=s:x\n")
            .starts_with("ERR:"));
        // Backup lama tanpa kunci ini tetap diterima.
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn stats_advanced_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\nstatsAdvanced=b:true\n");
        assert!(out.contains("statsAdvanced=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nstatsAdvanced=i:1\n")
            .starts_with("ERR:"));
        // Backup lama tanpa kunci ini tetap diterima.
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }

    #[test]
    fn perf_meter_backup() {
        let out = validate_backup(
            "# Mora Launcher backup\nperfMeter=b:true\n");
        assert!(out.contains("perfMeter=b:true"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nperfMeter=i:1\n")
            .starts_with("ERR:"));
        let out = validate_backup(
            "# Mora Launcher backup\ndrawerBlackBg=b:false\n");
        assert!(out.contains("drawerBlackBg=b:false"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nfrostedMonet=b:true\n");
        assert!(out.contains("frostedMonet=b:true"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nfrostedMonet=i:1\n");
        assert!(out.starts_with("ERR:"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nfrostedIntensity=i:2\n");
        assert!(out.contains("frostedIntensity=i:2"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nfrostedIntensity=i:9\n");
        assert!(out.contains("frostedIntensity=i:2"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\nfrostedIntensity=b:true\n")
            .starts_with("ERR:"));
        let out = validate_backup(
            "# Mora Launcher backup\nfontStyle=i:0\n");
        assert!(out.contains("fontStyle=i:0"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nfontStyle=i:9\n");
        assert!(out.contains("fontStyle=i:2"), "{}", out);
        let out = validate_backup(
            "# Mora Launcher backup\nstatsBlackBg=b:false\n");
        assert!(out.contains("statsBlackBg=b:false"), "{}", out);
        assert!(validate_backup(
            "# Mora Launcher backup\ncols=i:5\n").starts_with("OK\n"));
    }
}
