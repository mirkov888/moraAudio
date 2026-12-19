# Mora Launcher

Launcher ringan ala Lawnchair, dioptimasi untuk Redmi Note 12 Pro 4G
(sweet2/k6a), LineageOS 23.2 / Android 16, Snapdragon 732G, panel 120Hz,
driver Adreno 819/Turnip.

Dibuat oleh Mora. Konsep terinspirasi Lawnchair (Goooler/LawnchairRelease);
kode ditulis ulang ringan tanpa blur dan tanpa dependensi berat, karena
fork/build source Lawnchair penuh tidak bisa dilakukan lewat integrasi
GitHub di sini (fork ditolak 403, source melebihi batas snapshot push).

Fitur:
- Beranda: jam, tanggal, kartu baterai/storage, pencarian, pin aplikasi,
  geser kiri membuka halaman Statistik (CPU %, frekuensi/governor, GPU
  Adreno busy/clock, suhu CPU/GPU/baterai, RAM, memory/storage) dengan
  data real dari /proc, sysfs kgsl/thermal, dan ActivityManager, update
  tiap detik hanya saat halaman terbuka, geser kanan/Back untuk kembali,
  dock, search bar Fennec (ikon Fennec asli) di bawah dock
- Drawer dark-teal seperti screenshot: handle, search pill besar 64dp
  sebesar Lawnchair, background memanjang edge-to-edge ke belakang
  gesture/navigation bar transparan (tanpa strip hitam), lalu satu
  area scroll (baris saran 4 ikon, "All apps", grid 4 kolom ikon 62dp spacing ala Lawnchair tanpa label)
  dengan cut tepat di bawah search bar seperti Lawnchair; tanpa scrollbar;
  semua ikon dinormalkan bulat konsisten
- Animasi drawer ala Lawnchair: drag mengikuti jari 1:1 (unbuffered
  dispatch), lepas = settle mengikuti kecepatan lemparan + progress
  dengan kurva emphasized, home mengecil/memudar selama drawer bergerak;
  tarikan kecil di paling atas lalu lepas kembali terbuka, tidak sensitif.
  120fps: transform GPU saja, drawer tidak rebuild bila data tidak
  berubah, refresh badge/ikon hanya permukaan yang terlihat, cache
  aplikasi tersering, tanpa alokasi di onDraw sel drawer
- Gestur: geser atas drawer (dari mana pun), geser bawah dari area atas
  panel notifikasi, ketuk dua kali tidur (bila ROM mengizinkan),
  tekan lama menu (tanpa tombol Apps di dock)
- Ikon aplikasi anime cute (rambut pink, telinga kucing, pita teal)
- Drawer search: ketik = hasil aplikasi + baris "Cari di web" + web
  suggestions DuckDuckGo (bisa dimatikan di Settings > Search bar),
  ketuk saran membuka Fennec; placeholder "Search web and more", keadaan kosong menampilkan pesan +
saran web, saran + All apps tetap tampil saat query kosong; keyboard hanya muncul bila drawer dibuka
  dari pill pencarian, tertutup otomatis saat drawer ditutup, dan swipe ke bawah saat search
  aktif menyembunyikan keyboard + membatalkan pencarian (drawer tetap terbuka)
- Pin/lepas beranda & dock, sembunyikan aplikasi, info/copot aplikasi
- Menu tekan lama beranda: kartu bawah dark-teal membulat, aktif setelah
  tekan lama ±0,65 detik di area kosong beranda
- Dot notifikasi + angka jumlah di semua aplikasi (drawer, saran,
  beranda, dock; group summary tidak dihitung dobel), aktifkan akses
  listener di pengaturan
- Aplikasi tersering: hitungan launch tersimpan, baris saran drawer
  urut tersering, ikon dock tersering diberi ring aksen (bisa dimatikan
  di Settings > Dock)
- Pengaturan halaman penuh ala Lawnchair: Sweet2 Tweaks (preset optimal),
  General, Home screen, At a Glance, Dock, App drawer, Search bar,
  Folders, Gestures, Backup and restore, About
- Optimasi sweet2: mode layar 120Hz, cache ikon + muat ikon background,
  sel ikon drawer ringan satu View, cache ikon dipanaskan di background,
  muat aplikasi async, tanpa blur, tanpa scrollbar,
  hardware acceleration

Build: GitHub Actions (branch mora-launcher di repo moraAudio,
workflow CI yang sudah ada), `./gradlew assembleDebug` setara lokal.

v1.9: perbaiki halaman Statistik stuck setengah saat swipe kiri
(handler lepas jari hilang), swipe drawer yang kadang gagal
(animasi yang disela drag tidak lagi menyembunyikan drawer,
ambang arah lebih longgar, pemulihan drag yang UP-nya hilang),
dan poles animasi settle emphasized + sudut membulat Statistik.
v1.10: dock otomatis tersering (default nyala, bisa dimatikan di
Settings > Dock): aplikasi tersering menggantikan ikon dock paling
jarang dipakai bila hitungan launch-nya lebih tinggi; pin manual
tidak ditimpa.
v1.11: Recent ala iPhone di dalam launcher (geser kanan dari beranda
atau menu tekan lama): kartu bertumpuk mengikuti jari dengan fling +
snap, geser atas kartu untuk tutup, ketuk untuk buka, hapus semua.
Kartu dirender sekali jadi bitmap, animasi transform saja (120fps,
tanpa blur). Data dari riwayat launch + UsageStats bila user memberi
akses (Settings > Gestures). Catatan: launcher biasa tidak bisa
mengganti recents sistem (Quickstep priv-app) dan tidak punya akses
snapshot task, jadi kartu memakai ikon + nama + waktu terakhir,
bukan screenshot aplikasi. Contoh ikon ala GrapheneOS hanya preview,
belum diterapkan/dicommit.

v1.12: Recent dibuat persis kartu recents sistem (background slate,
kartu besar berjajar terbaru fokus + lama mengintip kiri, header pill
ikon+nama+chevron yang bisa diketuk untuk menu, pill Screenshot di
bawah untuk menyimpan snapshot kartu fokus ke Pictures/MoraLauncher;
tanpa judul/dots/hint). Snapshot asli opsional lewat Accessibility
"Mora Launcher snapshot Recent" (Settings > Gestures > Snapshot Recent
asli): pratinjau aplikasi yang dibuka disimpan lokal saja di
filesDir/recents, tidak dikirim ke mana pun; FLAG_SECURE tidak bisa
ditangkap. Tanpa akses itu kartu fallback ikon+nama, bukan screenshot
palsu. Batasan tetap: launcher tidak mengganti overview sistem
(Quickstep priv-app), ini halaman Recent di dalam Mora Launcher.
