package com.mora.launcher;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.List;
import java.util.Locale;

/**
 * N3 (v1.85): kartu status Ekosistem Mora, baca saja.
 * Toggle "Kartu status ekosistem" (ecosystemStatus, default
 * mati): class ini hanya dipanggil saat toggle menyala dan
 * halaman Ekosistem Mora dibuka, jadi mati = tanpa kerja,
 * tanpa alokasi, tanpa izin/root baru. Kernel + USB DAC
 * dibaca tanpa root; status modul Shield/Audio memakai daftar
 * modul yang sudah dimuat alur root yang ada (root hanya saat
 * pengguna mengetuk "Muat status"). Tile profil v1.63 tidak
 * diduplikat di sini.
 */
final class EcosystemStatus {

    private EcosystemStatus() {}

    /** Versi kernel dari /proc/version, fallback os.version. */
    static String kernelLabel() {
        String v = null;
        try (BufferedReader r = new BufferedReader(
                new FileReader("/proc/version"))) {
            v = r.readLine();
        } catch (Exception ignored) {}
        return kernelLabel(v, System.getProperty("os.version"),
                Build.VERSION.RELEASE);
    }

    static String kernelLabel(String procVersion, String osVersion,
                              String androidRelease) {
        String k = null;
        if (procVersion != null && procVersion.startsWith("Linux version ")) {
            String rest = procVersion.substring(14).trim();
            int sp = rest.indexOf(' ');
            k = sp > 0 ? rest.substring(0, sp) : rest;
        }
        if (k == null || k.isEmpty()) k = osVersion;
        if (k == null || k.isEmpty()) k = "tidak tersedia";
        return k + " · Android " + (androidRelease == null
                ? "?" : androidRelease);
    }

    /** USB DAC dari AudioManager + nama dari UsbManager. */
    static String dacLabel(Context ctx) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(
                    Context.AUDIO_SERVICE);
            if (am == null) return "Tidak ada DAC terhubung";
            for (AudioDeviceInfo d : am.getDevices(
                    AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t != AudioDeviceInfo.TYPE_USB_DEVICE
                        && t != AudioDeviceInfo.TYPE_USB_HEADSET) {
                    continue;
                }
                String name = null;
                try {
                    UsbManager um = (UsbManager) ctx.getSystemService(
                            Context.USB_SERVICE);
                    if (um != null) {
                        for (UsbDevice u : um.getDeviceList().values()) {
                            if (u.getProductName() != null
                                    && !u.getProductName().isEmpty()) {
                                name = u.getProductName();
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) {}
                if (name == null) {
                    CharSequence pn = d.getProductName();
                    name = pn == null || pn.length() == 0
                            ? "USB DAC" : pn.toString();
                }
                int[] rates = d.getSampleRates();
                String rate = rates != null && rates.length > 0
                        ? " · " + rates[rates.length - 1] + " Hz" : "";
                return name + rate;
            }
        } catch (Exception ignored) {}
        return "Tidak ada DAC terhubung";
    }

    /**
     * Status satu modul dari daftar yang sudah dimuat root:
     * baris {id,name,version,author,disable,remove}. Dicocokkan
     * dari nama/id yang benar-benar ada, ID ditemukan dilaporkan.
     * null bila tidak ditemukan.
     */
    static String moduleStatus(List<String[]> modules, String keyword) {
        if (modules == null) return null;
        String kw = keyword.toLowerCase(Locale.ROOT);
        for (String[] m : modules) {
            if (m == null || m.length < 6) continue;
            String id = m[0].trim(), name = m[1].trim();
            if (!name.toLowerCase(Locale.ROOT).contains(kw)
                    && !id.toLowerCase(Locale.ROOT).contains(kw)) {
                continue;
            }
            String ver = m[2].trim();
            boolean disabled = "1".equals(m[4].trim());
            boolean remove = "1".equals(m[5].trim());
            return (name.isEmpty() ? id : name)
                    + (ver.isEmpty() ? "" : " " + ver)
                    + " · id " + id
                    + (remove ? " · akan dihapus saat reboot"
                            : disabled ? " · nonaktif" : " · aktif");
        }
        return null;
    }
}
