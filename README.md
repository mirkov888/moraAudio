## v3.7
- Performa saja, tampilan/fitur persis v3.6.
  Frame pertama sesudah Home lebih ringan:
  warm ikon drawer ditunda 250ms dan digabung,
  badge/dock/saran hanya dibuat ulang bila
  signature-nya berubah, DotService hanya
  memberi tahu bila hitungan notifikasi berubah.
- Bind sel lebih hemat: gaya font di-cache,
  launchCounts tidak disalin tiap panggilan,
  gaya badge dibaca sekali per bind, init font
  tanpa monitor synchronized di jalur panas.
- Progress media 500ms tidak format/setText
  ulang untuk detik yang sama.
- Tanpa pref/toggle baru, backup lama tetap
  restore. Belum diuji di HP, 120fps tidak
  diklaim tanpa frame meter.

## v3.6
- UI drag Remove/Uninstall (dan Cancel/Uninstall
  drawer) dikembalikan seperti sebelum v3.4:
  dua pill solid terpisah gap 10dp, teks 14sp,
  padding 14x12dp, radius penuh, stroke putih
  tipis, hover Remove teal/Uninstall merah
  membesar 1.08x. Segmented bar, gradasi, dan
  elevasi v3.4/v3.5 dihapus.
- Bug potongan hitam pinggir kanan/kiri
  diperbaiki: tanpa elevasi (shadow tidak lagi
  terpotong parent), pembungkus zona diberi inset
  hover 8dp + clip mati, margin disesuaikan
  supaya posisi pill persis UI lama.
- Folder tanpa +n tetap. Tanpa pref baru.
  Belum diuji di HP.

## v3.5
- Bug potongan hitam di pinggir kanan/kiri bar
  Remove/Uninstall (dan Cancel/Uninstall drawer)
  diperbaiki: latar bar luar dihapus, tiap zona pill
  berdiri sendiri radius pas 24dp, elevasi per zona,
  hover membesar tidak terpotong. Perilaku drag,
  warna hover, dan folder tanpa +n tetap.
- Tanpa pref baru. Belum diuji di HP.

## v3.4
- Tombol drag Remove/Uninstall (dan Cancel/Uninstall
  dari drawer) diperbagus: segmented bar frosted
  gelap bergradasi + stroke + elevasi, zona tinggi
  tetap 48dp, Remove netral gelap, Uninstall merah
  gelap dengan teks merah muda, ikon monokrom tanpa
  emoji berwarna. Hover tetap membesar ringan,
  Remove hijau teal, Uninstall merah terang.
- Angka +n sisa isi folder di preview folder
  dihapus; badge notifikasi folder tetap.
- Tanpa pref baru. Belum diuji di HP.

## v3.3
- Pencarian drawer pintar: toggle Pencarian typo
  default mati di Settings > Search; nyala membuat
  salah ketik 1-2 huruf tetap menemukan aplikasi
  (whatxapp, whtasapp, telegarm) di bawah skor cocok
  biasa. Kontak/file tetap hanya meminta izin saat
  toggle sumbernya dinyalakan atau baris izin
  diketuk. Smart Search konversi ditambah volume
  liter/ml/galon, waktu detik/menit/jam/hari/minggu,
  daya watt/kw/hp; beda jenis tetap ditolak.
- Ikon adaptif/badge rapi: bentuk ikon ditambah
  Squircle lembut dan Oval, semua bentuk digambar
  dalam kotak sama dengan tepi halus seragam.
  Badge angka lebih ringkas, gaya baru Angka kecil,
  posisi drawer/beranda/dock/folder tidak menutupi
  ikon dan dijepit ke sel. Preview folder mengikuti
  radius bentuk ikon, slot kosong membulat bertepi,
  isi lebih dari 4 diberi label +n di kanan bawah.
- Cuaca tidak diketuk, ketuk jam membuka aplikasi
  jam, progress media lurus, Dark biasa/Kaca Gelap,
  drawer hitam, Kartu Pastel, smooth tetap.
  Pref baru searchTypo ikut backup Java+Rust,
  rentang iconShape 0..7 badgeStyle 0..3, backup
  lama tetap restore. Belum diuji di HP.

## v3.2
- Ketuk widget jam (termasuk Kartu Pastel) membuka
  aplikasi jam default sistem lewat intent standar
  SHOW_ALARMS, dengan haptic ringan. Bila belum ada
  default atau intent gagal, fallback mencari
  aplikasi jam terpasang: satu langsung dibuka,
  banyak ditawarkan pilihan, tidak ada diberi tahu
  toast. Tekan lama widget jam tetap membuka
  pengaturan launcher. Tampilan, progress media
  lurus v3.1, Dark biasa/Kaca Gelap, drawer hitam,
  dan smooth 120fps tidak berubah. Tanpa pref baru,
  tanpa kerja latar. Belum diuji di HP.

## v3.1
- Progress bar kartu media dibuat lurus datar:
  track rounded tipis, isian warna aksen, thumb
  lingkaran kecil. Mode lengkung/bergelombang
  dihapus langsung terlihat tanpa toggle baru.
  Seek lagu, Dark biasa/Kaca Gelap v1.97, drawer
  hitam, Kartu Pastel, menu simple, dan smooth
  120fps v3.0 tidak berubah. Tanpa pref baru.
  Belum diuji di HP.

## v3.0
- Poles smooth 120fps tanpa merubah tampilan:
  Dark biasa/Kaca Gelap v1.97/Kartu Pastel/drawer
  hitam/menu simple/SF Pro persis v2.9. Hanya
  performa: interpolator animasi dipakai ulang
  (path/decelerate, bukan alokasi tiap animasi
  menu/folder/intro/bubble), header drawer hanya
  transform/visibility bila berubah per onScroll,
  scrolling cache bitmap grid drawer mati (HW accel
  sudah menggambar), wavy progress media metrik dp
  di-cache dan langkah sinus lebih jarang dengan
  titik akhir persis, refresh rate 120Hz memilih
  mode tertinggi >=119Hz resolusi sama dan hanya
  diterapkan bila berubah (resume tidak relayout
  window), resume gaya solid/kaca gelap dengan
  palet sama tidak membuat ulang drawable kartu.
- Alat ukur frame: ringkasan kini menampilkan
  frame <=8,3ms (target 120fps) jumlah + persen
  dan status p95 target <=8,3ms tercapai/belum.
  Target belum diklaim tercapai sebelum data HP.
- Tanpa pref/fitur/tampilan baru. Belum diuji di HP.

## v2.9
- User: "bikin jadi dark mode biasa aja deh".
  Default semua permukaan kartu cuaca/media/search/
  dock/Fennec/menu/folder/Settings/Statistik Dark
  biasa solid: kartu #1C1C1E, menu #242426, teks
  putih #FFFFFF, sekunder #B0B0B0, chip gelap
  #2C2C2E teks terang, aksen biru/teal secukupnya.
  Bukan pastel terang, bukan putih washed, bukan
  tonal warna-warni berlebihan. Kartu Pastel jam
  tetap biru muda identitasnya, drawer hitam pekat.
- Gaya lama tetap di Settings > Home screen > Gaya
  tampilan: Dark biasa default, Kaca Gelap v1.97
  (hitam transparan 55-65%, border putih tipis,
  teks putih, progress/play pink, dock/Fennec sama
  seperti screenshot sebelum frost), Material 3
  Terang seperti jam, Material 3 Gelap, Monet
  transparan, Frosted putih, Mati. Ganti langsung
  terlihat tanpa restart. Migrasi paksa
  sekali glassStyleV29 ke Dark biasa; pilihan
  eksplisit sesudah v2.9 dihormati. Pref
  glassStyleV29 ikut backup Java+Rust, rentang
  glassStyle 0..4, backup lama restore lalu
  migrasi Dark biasa.
- Diagnostik warna menunjukkan gaya Dark biasa,
  sumber dark biasa, container #1C1C1E, onSurface
  #FFFFFF, kontras teks putih teruji >=7.
- Menu simple, SF Pro, hapus halaman kosong, media
  hilang saat tidak putar musik, smooth tetap.
  Belum diuji di HP.

## v2.8
- Koreksi user "material 3 itu kayak jam itu lo":
  acuan Material 3 adalah Kartu Pastel jam biru muda
  solid, teks navy gelap, chip pastel. Default tema
  Material 3 Terang seperti jam, bukan tonal gelap.
  Semua permukaan cuaca/media/search/dock/Fennec/
  menu/folder/Settings/Statistik surface terang tonal
  dynamic Monet pastel, teks gelap kontras penuh,
  chip primary/secondary/tertiary container
  berpasangan. Putih polos washed dan teks pink
  pudar tetap salah.
- Validasi palet sebelum dipakai: surface/container
  terang berwarna (bukan putih washed), teks gelap
  kontras >=7, sekunder/container >=4,5. Dynamic
  gagal = baseline Material 3 light resmi utuh
  (surface #FEF7FF, container #F3EDF7, containerHigh
  #ECE6F0, onSurface #1D1B20, onSurfaceVariant
  #49454F, primary #6750A4, primaryContainer
  #EADDFF, secondaryContainer #E8DEF8,
  tertiaryContainer #FFD8E4). Skema Gelap/Sistem
  tetap pilihan, validasi gelap yang sama.
- Migrasi paksa sekali glassStyleV28 ke Material 3
  Terang, cache palet/drawable lama dibuang, kartu
  home dibuat ulang saat resume. Pilihan eksplisit
  sesudah v2.8 dihormati. Pref glassStyleV28 ikut
  backup Java+Rust.
- Diagnostik warna di Settings > Home screen dan
  kartu Statistik: gaya, tema, sumber
  dynamic/baseline, hex surface/container/onSurface/
  primaryContainer/tertiaryContainer, kontras, tombol
  Salin diagnostik warna.
- Drawer hitam, menu simple, SF Pro, Kartu Pastel,
  hapus halaman kosong, media hilang saat tidak
  putar musik tetap. Belum diuji di HP.

## v2.7
- Perbaikan Material 3 dari riset resmi sesudah
  screenshot v2.6 masih putih washed teks pudar
  ("sama aja gak ada beda, mending kamu belajar deh
  cari tentang apa yang kamu mau buat di internet").
  Pendekatan blend/luminansi tebakan v2.5-v2.6 dibuang
  untuk Material 3. Palet sekarang pemetaan peran
  resmi: Android 14+ membaca system_*_dark/*_light
  (primary, primary container, secondary container,
  surface, on-surface, on-surface-variant, outline,
  surface container lowest/low/container/high/
  highest), Android 12-13 membaca indeks Material You
  AOSP (dark primary accent1_200, on-primary
  accent1_800, primary container accent1_700,
  on-primary-container accent1_100, secondary
  accent2_200, surface neutral1_900, on-surface
  neutral1_100; light primary accent1_600, primary
  container accent1_100, on-primary-container
  accent1_900, surface neutral1_10, on-surface
  neutral1_900). Peran hilang diganti baseline
  Material 3 peran yang sama. Chip primary/secondary
  container berpasangan, progress primary wavy, play
  primary container squircle, menu container-high,
  kartu container, dock container-low, semua solid
  tonal gelap berwarna teks on-surface kontras.
- Tema Material 3 di Settings > Home screen:
  Sistem/Terang/Gelap, default Gelap (drawer/
  Statistik hitam; Sistem tidak terdefinisi tetap
  gelap). Pref materialTheme ikut backup Java+Rust,
  backup lama restore ke Gelap, pilihan eksplisit
  dihormati. Unit test pemetaan peran dark/light,
  Android 14, fallback, dan kontras pasangan peran.
- Drawer hitam, menu simple, SF Pro, Kartu Pastel,
  hapus halaman kosong, media hilang saat tidak
  putar musik tetap. Belum diuji di HP.

## v2.6
- Perbaikan screenshot user "aduh apa ini jelek sekali
  gak sesuai preview": cuaca/search/dock/Fennec jadi
  putih washed, teks abu pudar hampir tidak terbaca,
  jauh dari preview Material 3 Expressive tonal gelap.
  Akar: pasangan surface/teks dynamic bisa tidak
  cocok dan deteksi mode gelap hanya dari uiMode.
  Sekarang mode gelap dibaca dari uiMode +
  UiModeManager, surface dipaksa rentang tonal
  gelap/terang sesuai mode (hue dynamic wallpaper
  dipertahankan), teks utama/sekunder diturunkan
  dari luminansi surface akhir dengan kontras
  >=7 / >=4,5, semua warna palet opaque. Ganti mode
  gelap sistem di tengah jalan membaca ulang palet.
  Warna persis mengikuti dynamic Monet wallpaper,
  bukan ungu/pink tetap seperti ilustrasi preview.
- Media card tidak diubah: hilang saat tidak ada
  media memang perilaku benar (user tidak memutar
  musik), tampil lagi saat media aktif.
- Drawer hitam, menu simple, SF Pro, Kartu Pastel,
  hapus halaman kosong, smooth tetap.

## v2.5
- Perbaikan screenshot user "kok malah gini?": v2.4
  masih bisa tertinggal state Monet transparan/mati,
  jadi menu Beranda/cuaca/media/dock tembus wallpaper
  sementara permukaan alphaScale besar terlihat solid
  cokelat. Migrasi sekali glassStyleV25 memaksa
  Material 3 biasa solid menyala untuk instalasi yang
  belum memilih gaya sesudah v2.5; pilihan eksplisit
  sesudahnya (picker Gaya glass/toggle) dihormati.
  Alpha permukaan Material 3 dikunci opaque 100%
  walau pemanggil lama memberi alphaScale 0,95/1,6.
- Bahasa komponen Material 3 Expressive design kit
  (acuan gambar user): permukaan tonal ungu/pink
  dynamic berani harmonis, tombol pill filled tonal
  ikon+label, segmented gaya, progress media
  bergelombang, play squircle organik, chip cuaca
  pill tonal, menu item pill tonal bertumpuk, FAB/+
  squircle, kartu sudut besar, surface
  container tonal bertingkat (container-low kartu/
  dock, container cuaca/media/search/Fennec,
  container-high menu/dialog/folder/Settings/
  Statistik), sudut membulat konsisten, search pill,
  menu item 48dp+ ikon+label, chip dan tombol filled
  tonal primary container, divider outline variant,
  state layer sentuh, elevation halus, tipografi
  SF Pro tetap. Warna dynamic Monet wallpaper,
  terang/gelap sistem, satu keluarga tonal.
- Media dan dock wajib solid sama keluarga cuaca/
  search. Ikon Fennec asli tidak lagi ditimpa tint
  aksen Material 3 (sebelumnya berubah lingkaran
  pink polos); tint hanya glyph search placeholder.
  Ikon search home/drawer tetap glyph aksen.
- Permukaan custom yang tertinggal diarahkan ke
  helper yang sama: pill halaman kosong, chip folder,
  zona drag, undo, tile/chip/badge menu Beranda,
  tombol clear cache, tile profil Settings, chip
  kategori beranda, latar halaman Settings. Drawer
  hitam pekat + search kecil, Kartu Pastel solid,
  menu simple 5 baris, hapus halaman kosong, smooth
  tetap. Pref glassStyleV25 ikut backup Java+Rust,
  backup lama restore lalu migrasi Material 3.
  Belum diuji di HP.

## v2.4
- Koreksi user "bukan monet transparant
  monet/material 3 biasa": permukaan default
  Material 3 biasa SOLID opaque tonal surface dynamic
  color Monet sistem wallpaper (terang/gelap mengikuti
  mode malam sistem), tanpa transparansi, tanpa
  backdrop blur, tanpa grain frosted. Kartu
  cuaca/media/search home/dock/Fennec/menu/folder/
  Settings/Statistik memakai surface container,
  on-surface, primary, outline tipis; teks/aksen
  kontras dicek otomatis. API <31/dynamic tidak
  tersedia = palet Mora terang/gelap. Migrasi sekali:
  instalasi/backup lama langsung Material 3 biasa;
  pilihan sesudah v2.4 dihormati. Settings > Home
  screen > Gaya glass: Material 3 biasa (default),
  Monet transparan, Frosted putih, Mati (lama).
  Pref glassStyle 0..2 + penanda glassStyleV24 ikut
  backup Java+Rust, backup lama restore.
- Menu tekan lama aplikasi simple Material 3:
  utama maks 5 baris (App info, Pin ke halaman,
  Tambah ke folder, Pin ke dock, Lainnya).
  Sembunyikan, Uninstall, Ubah nama & ikon, Gestur
  ikon, Bubble, Pilih banyak, Customize, dan
  shortcut aplikasi masuk submenu Lainnya dengan
  Kembali; semua fungsi tetap ada. Menu folder pola
  sama (utama Buka/Tambah-atur/Ganti nama/Pin dock/
  Lainnya; Pindah halaman/Gestur/Hapus di Lainnya).
  Menu beranda sudah ringkas dipertahankan. Ikon
  bersih konsisten, divider seperlunya, baris 48dp,
  SF Pro, permukaan solid Material 3 dynamic.
- Drawer hitam pekat + search kecil, Kartu Pastel
  solid, hapus halaman kosong, adopsi Lawnchair
  v2.3, dan optimasi smooth tetap. Solid surface
  tanpa blur lebih ringan. Belum diuji di HP.

## v2.3
- Adopsi Lawnchair 16.0.0-20261221 relevan: ikon
  bertema Monet (toggle default mati, fallback asli),
  badge folder drawer terbuka ikut refresh notifikasi,
  backup pending diterapkan saat startup + export flush,
  cover folder yang sudah ada dipertahankan, tilt ganti
  halaman toggle default mati (sensor hanya saat nyala
  dan launcher resumed).
- Hapus halaman kosong mana pun termasuk halaman 2:
  pill halaman kosong, menu Beranda, tekan lama titik
  halaman, Settings; konfirmasi, minimal 1 halaman,
  halaman berisi ditolak, layout sesudahnya digeser,
  tidak muncul lagi sesudah restart.
- Glass Monet transparan default menggantikan frosted
  putih susu: tint Monet transparan, wallpaper menembus
  blur lembut, teks putih + scrim gelap tipis, grain
  sangat tipis. Frosted putih lama pilihan Settings.
- Search drawer sedikit lebih kecil (56dp), drawer
  hitam pekat, Kartu Pastel solid, SF Pro tetap.
- Optimasi: interpolator animasi cache, typeface cache,
  grain alpha 0 dilewati, hardware layer folder
  dibersihkan sesudah animasi. Alat ukur frame tetap.

## v2.2
- Perbagus frosted dari screenshot v2.1 ("perbagus"):
  backdrop blur lebih kuat lagi (downscale 1/16,
  empat lintasan box blur, desaturasi + cahaya
  diangkat lebih tinggi) dan tint/scrim putih susu
  lebih pekat merata, wallpaper hanya gradasi warna
  samar, wajah/mata/daun tidak terbaca menembus
  kartu media/dock/search. Grain kaca es jauh lebih
  halus dan rapat: tile 256 amplitudo rendah, bukan
  bintik kasar abu v2.1. Border lebih tipis lembut,
  bayangan kartu sangat halus, subText digelapkan
  (artis media, placeholder search, label Fennec
  kontras jelas; placeholder search memakai warna
  teks utama).
- Halaman kosong tanpa kartu frosted raksasa:
  petunjuk ringkas pill kecil (judul halaman, hint
  pin/folder/widget, pill ketuk daftar aplikasi,
  tombol hapus halaman bila terakhir), area kosong
  tetap wallpaper bersih. Ketuk tetap membuka daftar
  aplikasi, tekan lama area kosong tetap menu
  folder/widget.
- Tipografi menyeluruh ("tulisan/font juga jelek",
  lalu user upload font "pakai font ini"): font
  utama SF Pro Regular dari user di-embed sebagai
  asset fonts/Regular.ttf hanya di APK ini (APK
  naik sekitar 1,4 MB, font tidak didistribusikan
  terpisah). Hanya Regular, hierarki memakai
  ukuran, letter spacing, fake bold Android untuk
  judul/jam/angka, tidak ada weight lain. Gagal
  memuat asset = fallback font sistem, tidak crash.
  Hierarki MoraType berlaku Kartu Pastel, cuaca,
  media, search, label ikon home/dock/drawer,
  All apps, menu/popup/folder, Settings, Statistik,
  halaman kosong; angka tabular bila didukung.
  Pilihan Settings > Home screen > Gaya font:
  SF Pro (default), Sistem, Lama. Pref fontStyle
  ikut backup Java+Rust (clamp 0..2), backup lama
  restore ke SF Pro. Judul lagu/label panjang tetap
  ellipsis satu baris.
- Drawer kembali HITAM PEKAT #000000 default
  (koreksi user "balikin ke hitam pekat"); teal
  lama tetap pilihan Settings > App drawer >
  matikan Latar drawer hitam. Search pill solid
  abu gelap terbaca, ikon/All apps sama.
- Kartu Pastel solid, Statistik hitam
  kartu frosted putih tetap. Smooth 120fps: blur/
  grain ter-cache, tidak alokasi per draw.
  Belum diuji di HP.

## v2.1
- Drawer dikembalikan seperti screenshot kanan user
  (drawer lama): latar hijau gelap teal pekat merata
  rgb(19,47,53) default lagi, bukan hitam pekat.
  Search pill "Search web and more" solid abu gelap
  rgb(43,47,49) tanpa border frosted mencolok, dan
  permukaan di dalam drawer (baris saran/riwayat/
  lokal, chip kategori, strip scrubber) solid warna
  lama apa pun keadaan Glass frosted Monet. Drawer selalu opaque, blur
  wallpaper tidak menembusnya. "Latar drawer hitam"
  tetap ada di Settings > App drawer, default mati:
  yang belum pernah menyentuh toggle langsung teal
  sesudah update, yang sengaja menyalakan hitam
  (termasuk sesudah v2.1) tetap dihormati. Default
  backup drawerBlackBg=false; backup lama tanpa
  kunci ini restore ke teal, backup eksplisit true
  tetap hitam. Statistik hitam, Kartu Pastel solid,
  dan smooth 120fps v2.0 tidak berubah.

  Frosted mengikuti tekstur kaca es putih gambar
  user: permukaan putih susu bergrain halus merata,
  cahaya lembut menyebar, backdrop blur milky terang
  (desaturasi + diangkat), tint putih Monet sangat
  muda, overlay grain prosedural dari tile 128x128
  dibuat sekali, di-cache, diulang BitmapShader
  REPEAT (tidak dihitung per frame, scroll/animasi
  120fps tetap ringan). Intensitas mengatur kekuatan
  milky+grain. Karena permukaan terang, teks/ikon
  kartu cuaca/media/search/dock/menu/folder/
  Settings/Statistik frosted jadi gelap kontras,
  tombol play/progress aksen Monet pekat tetap.
  Statistik latar hitam dengan kartu frosted putih
  grain di atasnya bila toggle nyala; toggle mati
  persis tampilan lama.

## v2.0
- Perbaikan frosted jelek v1.99 (user screenshot:
  "jelek aku pengen fosted bukan gini"): garis
  specular elips/arc melengkung di tengah kartu
  DIHAPUS total, highlight hanya garis lurus 1px
  tepi atas. Backdrop blur jauh lebih kuat dan
  milky (downscale 1/10 + box blur radius besar
  tiga lintasan, saturasi 1,18), tint Monet gelap
  alpha sedang-besar (Kuat 190/182) sehingga
  permukaan kaca buram susu, wallpaper hanya
  warna/bentuk samar tidak tajam, scrim gelap
  merata seluruh kartu untuk kontras teks putih.
  Intensitas Ringan/Sedang/Kuat tetap, Kuat =
  frosted paling milky terbaca, bukan paling
  bening. Popup/menu/folder/dialog jauh lebih
  opaque (alphaScale 1,6), teks belakang tidak
  terbaca menembus; Settings/Statistik/drawer
  search terbaca. Border tipis netral, radius
  sama, Kartu Pastel solid, drawer hitam dan
  Statistik hitam tetap, cakupan permukaan glass
  sama v1.99, toggle off persis v1.97, default on
  untuk yang belum menyentuh toggle. Blur tetap
  di-cache, tidak re-blur per frame/scroll/tick
  media; pref tidak berubah, backup lama restore.
  Smooth 120fps: FrostedDrawable tidak lagi alokasi
  gradient per draw dan backdrop digambar crop
  sebesar kartu saja (bukan bitmap full-screen per
  kartu per frame), animasi folder/menu/drawer
  memakai hardware layer selama animasi
  (transform/alpha GPU), interpolator settle drawer
  dipakai ulang. Alat ukur frame kini melaporkan
  frame >8,3ms target 120fps dan p95; 120fps tidak
  diklaim tercapai tanpa data ukur di HP.

## v1.99
- Perbaikan frosted tidak terlihat (user: "mana gak
  frosted"): v1.98 toggle default mati + tint neutral
  gelap alpha 128-150 menutup wallpaper tanpa blur
  latar di beranda. Sekarang Glass frosted Monet
  default NYALA langsung terlihat sesudah update
  (kunci pref hanya ditulis saat toggle disentuh,
  jadi yang sengaja mematikan tetap dihormati;
  matikan di Settings > Home screen untuk tampilan
  persis v1.97). Tint Monet terang jauh lebih
  transparan, highlight specular atas/kiri, border
  terang, scrim bawah tipis untuk kontras teks, dan
  backdrop blur nyata: wallpaper statis diburamkan
  sekali (downscale + box blur + saturasi naik),
  di-cache, digambar di dalam mask radius kartu
  sejajar posisi kartu di layar; tidak dihitung ulang
  per frame/scroll/tick media, cache dibuang hanya
  bila warna wallpaper/ukuran layar berubah.
  Wallpaper live/izin foto belum ada = fallback
  translucency kuat + specular, tanpa minta izin
  baru. Intensitas baru Settings > Home screen >
  "Intensitas frosted" Ringan/Sedang/Kuat, default
  Kuat; pref frostedIntensity ikut BACKUP_KEYS +
  whitelist Java + Rust validate_backup + test,
  backup lama restore. Cakupan permukaan glass sama
  v1.98; Kartu Pastel solid dan drawer hitam tetap.

## v1.98
- Glass frosted Monet (toggle Settings > Home screen >
  "Glass frosted Monet", default mati; mati = persis
  v1.97): semua permukaan glass menjadi frosted
  semi-transparan
  bergradasi + highlight atas + border tipis, warna
  mengikuti dynamic color Monet/Material 3 sistem dari
  wallpaper di Android 12+ (system_accent1/2,
  system_neutral1/2), dibaca ulang saat resume/toggle/
  restore. API <31 atau dynamic tidak tersedia = palet
  pastel Mora. Aksen play/progress/seek media dan ikon
  search mengikuti aksen Monet saat nyala. Kartu Pastel
  jam dan drawer hitam tidak diubah; layout/ukuran/
  posisi permukaan sama. Mencakup kartu cuaca/media/
  search home, dock, bar Fennec, sel+popup folder, menu
  aplikasi/folder/beranda/pretty menu, kartu Settings/
  Statistik, search pill+saran+chip drawer, widget
  placeholder, panel bubble. Latar halaman Statistik
  hitam pekat #000000 default (Settings > Statistik >
  "Latar Statistik hitam", mati = tema lama); kartu
  Statistik tetap terbaca, frosted Monet di atas hitam
  bila toggle glass nyala. Pref frostedMonet +
  statsBlackBg ikut BACKUP_KEYS + whitelist Java + Rust
  validate_backup + test, backup lama restore.

## v1.97
- Audit regresi v1.96 + alat ukur performa frame: hitungan
  buka aplikasi yang sama dua kali dalam jendela tunda 350ms
  tidak lagi hilang, prefetch ikon drawer tidak mengantre
  rentang yang sama berulang dan melewati ikon yang sudah
  di cache. Toggle Settings > Statistik > "Ukur performa
  frame" (default mati; mati = tanpa callback frame,
  perilaku v1.96 identik): kartu PERFORMA FRAME di Statistik
  menampilkan jumlah frame, jank >16ms/>32ms, p50/p95/p99
  dari histogram tetap, tombol Reset/hapus data dan Salin
  hasil. Data lokal di RAM, tidak dilog/tidak ikut backup
  (hanya toggle ikut backup). Cara banding: nyalakan toggle,
  reset, scroll drawer 20 detik, catat hasil, ulangi persis
  sesudah perubahan berikutnya. Latar app drawer hitam
  pekat #000000 default (area search + grid, blur drawer
  tidak mengembalikan hijau gelap); Settings > App drawer >
  "Latar drawer hitam" mati = latar tema lama.

## v1.96
- Optimasi performa buka aplikasi + scroll UI (tanpa fitur/
  tampilan baru): indeks identitas/paket aplikasi (entriesFor
  tidak lagi O(kunci x semua aplikasi) di rebuild beranda,
  dock, folder, saran), prefetch ikon dua baris di arah scroll
  drawer, filter pencarian digabung 56ms selama mengetik
  (Enter tetap flush dulu), metrik badge/label sel drawer
  dihitung di bind/ukuran bukan per frame onDraw, pencatatan
  buka aplikasi ditunda 350ms keluar dari frame ketuk.
  Target jank lama belum diklaim tercapai; ukur gfxinfo
  sebelum/sesudah di HP.

## v1.95
- Folder diperbagus + diperbaiki: mini ikon 2x2 di sel folder
  beranda/dock kini dihitung eksak dari ukuran kotak ikon
  (dulu 64dp di kotak 56dp, kolom/baris kedua terpotong),
  latar kaca teal gelap terbaca di wallpaper terang/gelap.
  Folder beranda bisa dipindah: tekan lama + geser = drag
  bebas seperti ikon/shortcut (posisi tersimpan, magnet grid,
  zona Remove meminta konfirmasi hapus folder), tekan lama
  tanpa geser = menu folder kartu anchored baru (bukan
  AlertDialog abu), ketuk tetap buka folder/aplikasi pertama
  sesuai gaya folder. Panel folder tingginya mengikuti isi
  (tidak lagi kartu tinggi kosong), chip aksi 48dp.

## v1.94
- Fix ikon drawer placeholder permanen: sel yang ikonnya baru siap membuang cachedIcon placeholder sebelum invalidate, jadi onDraw mengambil ikon asli dari cache. Packaging resources.arsc stored + zipalign.

## v1.93
- Fix packaging: resources.arsc stored uncompressed + zipalign 4-byte (error install -124 target R+). Tanpa perubahan fitur dari v1.92.

## v1.92

- Fix ikon drawer placeholder Android sesudah aplikasi lain lama di depan: trim memory tidak lagi membuang seluruh cache ikon (LRU 6-8MB dipertahankan), ikon halaman pertama drawer dihangatkan di background saat kembali ke launcher, load ikon 3 thread, refresh sel 32ms.

## v1.91

- Audit + optimasi N1-N5, bubble, drawer, media (tanpa fitur
  baru): Statistik berhenti membaca /proc+sysfs saat launcher
  background dan kartu I/O/TCP statis cukup 5 detik sekali;
  executor ikon/cuaca/wallpaper/pencarian ditutup saat Activity
  hancur; ACTION_CANCEL bubble/handle tidak lagi menghapus
  bubble atau commit posisi panel, snap yang dibatalkan tidak
  teleport; handleWatch tidak collapse panel hanya karena
  parse/root gagal sesaat; dialog insight tidak loading
  selamanya saat fetch UsageStats latar sedang jalan;
  placeholder ikon drawer hanya minta load sekali per bind
  (onDraw scroll murni menggambar); ambang dp gestur di-cache
  dan removeCallbacks tekan lama hanya sekali. Sesi media
  sama dikenali dari token (expanded/shuffle/sampul tidak
  reset tiap resume), tarik-tutup drawer jalan walau
  drawerAnim mati, status ekosistem tidak lagi menyatakan
  "Tidak terpasang" sebelum daftar modul dimuat.

## v1.90

- N4 prediksi aplikasi sesuai jam + insight pemakaian (toggle
  Settings > App drawer > "Saran sesuai jam" dan "Insight
  pemakaian", keduanya default mati; mati = saran identik
  sebelumnya, tanpa pencatatan/izin/kerja tambahan). Saran
  sesuai jam: skor frekuensi 6 blok waktu/hari (hari kerja vs
  akhir pekan dibedakan) + peluruhan recency, dari hitungan
  buka launcher sendiri per blok yang disimpan lokal
  (predictData, TIDAK ikut backup; hanya toggle predictByHour
  + usageInsight yang ikut backup Java + Rust, backup lama
  tetap bisa direstore). Insight: dialog waktu layar 7 hari,
  total per hari, 10 aplikasi teratas (waktu + jumlah buka)
  dari UsageStatsManager, query background cache 10 menit;
  izin Usage Access hanya diminta saat toggle Insight
  dinyalakan, tanpa izin dialog jujur "izin belum diberikan"
  dan prediksi lokal tetap jalan; bila izin ada, jumlah buka
  UsageStats ikut memperkaya skor. Aplikasi tersembunyi tidak
  ikut saran/insight. Tombol "Hapus data prediksi" membersihkan
  hitungan blok. Class terpisah UsagePredictor.java, kunci
  komponen dipakai.

## v1.89

- N5 riwayat pencarian lokal (toggle Settings > Search bar >
  "Riwayat pencarian", default mati; mati = pencarian identik
  sebelumnya, tanpa pencatatan/tampilan, dan mematikan toggle
  langsung menghapus data): kueri yang hasilnya benar-benar
  diketuk (aplikasi, web, pengaturan, kontak/file/kalender,
  Smart Search) disimpan maks 20 tanpa duplikat, terbaru di
  atas; tampil maks 5 saat kolom pencarian drawer fokus dan
  masih kosong, ketuk untuk mengisi ulang, hapus per item
  (✕) dan "Hapus semua". Data tersimpan lokal saja dan
  TIDAK ikut backup (hanya toggle searchHistory yang ikut
  backup Java + Rust, backup lama tetap bisa direstore).
  Pencarian pengaturan sistem sudah ada sejak v1.61, tidak
  diduplikat. Class terpisah SearchHistory.java.

## v1.88
- Ring dock lebih tebal pastel warna-warni per posisi, badge notifikasi pastel per aplikasi teks gelap terbaca. Termasuk fix kartu media v1.87.

## v1.87
- Kartu media: satu seek bar saat expand (tidak double), ikon sebelum/berikut simple arah benar, animasi expand/ciut smooth.

## v1.86

- Kartu media bisa diketuk untuk membuka kontrol tambahan
  simple: shuffle, repeat (mati/semua/satu lagu), seek
  dengan waktu posisi/durasi, favorit/like, mute/unmute,
  dan buka pemutar; ketuk lagi menciutkan, tekan lama
  membuka pemutar. Tombol yang tidak didukung sesi pemutar
  tampil redup nonaktif (shuffle/repeat/favorit dari action
  bit compat + custom action/rating sesi; mode awal
  shuffle/repeat tidak terbaca dari framework, ikon
  mengikuti ketukan terakhir). Tombol media diperkecil dan
  disederhanakan: putar/jeda aksen kecil 44dp,
  sebelum/berikut 40dp ikon saja tanpa lingkaran besar.

## v1.85

- N3 kartu status Ekosistem Mora (toggle Settings > Ekosistem
  Mora > "Kartu status ekosistem", default mati; mati =
  halaman identik sebelumnya, tanpa kerja/izin/root baru):
  kernel dari /proc/version + Android, USB DAC dari
  AudioManager/UsbManager tanpa root ("Tidak ada DAC
  terhubung" bila kosong), status Mora Shield & Mora Audio
  dari daftar modul yang dimuat alur root yang ada (root hanya
  saat mengetuk "Muat status"), ID modul yang ditemukan
  dilaporkan, tidak ditemukan = "Tidak terpasang". Tile
  profil performa v1.63 tetap, tidak diduplikat. Pref
  ecosystemStatus ikut backup (backup lama tetap direstore).
- Tombol kartu media diperbagus: putar/jeda lingkaran aksen
  56dp, sebelum/berikut lingkaran translusen 48dp, ikon
  vektor digambar sendiri (bukan glyph font), target sentuh
  besar, animasi tekan mengecil.

## v1.84

- N1 kartu media At a Glance (toggle Settings > At a Glance >
  "Kartu media", default mati; mati = beranda identik
  sebelumnya, tanpa listener/alokasi/izin baru): saat ada sesi
  media aktif tampil sampul kecil, judul, artis, tombol
  sebelumnya/putar-jeda/berikutnya, dan bar progres tipis;
  ketuk kartu membuka aplikasi pemutarnya, tanpa sesi aktif
  kartu tidak tampil sama sekali. Sumber MediaSessionManager
  lewat DotService yang sudah ada, tanpa polling; progres
  hanya jalan saat kartu terlihat dan musik diputar, berhenti
  di background. Akses notifikasi belum diberikan = satu baris
  "Aktifkan akses notifikasi untuk kartu media" membuka
  pengaturan (hanya saat toggle menyala). Sampul di-scale
  kecil di background, satu bitmap, dilepas saat kartu hilang
  atau trim memory; judul/artis tidak disimpan ke prefs/log.
  Pref glanceMedia ikut backup (backup lama tetap bisa
  direstore).

## v1.83

- N2 kartu sistem lanjutan Statistik (toggle Settings >
  Statistik > "Kartu sistem lanjutan", default mati; mati =
  halaman identik sebelumnya): ZRAM (ukuran, algoritma,
  pemakaian swap, rasio kompres), I/O scheduler penyimpanan
  utama, TCP congestion control, kecepatan jaringan
  unduh/unggah real-time. Baca saja tanpa root/izin baru,
  update ikut statsTick 1 detik hanya saat halaman terbuka,
  tanpa service/timer background; node yang tidak bisa
  dibaca tampil "tidak tersedia". Parsing di Rust
  (stat_zram/stat_io/stat_net) + fallback Java + test
  keduanya; pref statsAdvanced ikut backup (backup lama
  tetap bisa direstore).

## v1.82

- Patch audit v1.81: header drawer reset saat hasil pencarian kosong, guard generasi handleWatch + restoreBounds bubble, minimize cepat yang gagal memulihkan UI + toast.

## v1.81
- Patch audit v1.80: offset header drawer kontinu mengikuti
  scroll grid (tidak hilang mendadak separuh saat melewati
  baris pertama), search mulai terisi balik ke atas.
- Minimize bubble ketat: visible=false activity anak tidak
  lagi dibaca panel tersembunyi (sukses palsu), hanya field
  level Task; panel topResumed tidak dianggap tersembunyi.
- Guard race tap bubble: generasi toggle, ketuk
  buka-tutup-buka cepat tidak kehilangan ketukan terakhir,
  callback root basi diabaikan.

## v1.80
- Fix drawer: header (tab/saran/All apps) overlay ikut
  bergeser mengikuti scroll grid, ikon terpotong di bawah
  search bar seperti semula, bukan di bawah All apps;
  padding atas grid = tinggi header persis, baris pertama
  tidak tertimpa. Virtualisasi v1.78 dipertahankan.
- Optimasi spike dari data v1.79 (jank 2,40%, p95 9ms,
  p99 40ms, slow UI 50, 273 view): konten Settings
  dibersihkan saat ditutup, dibangun ulang saat dibuka.

## v1.79
- Optimasi dari data HP v1.78 (3710 frame, jank 2,08%,
  p95 8ms, p99 32ms, slow UI 49, 149 view, buffer ikon
  14MB): refresh ikon hanya sel yang berubah (bukan semua
  sel tiap batch 120ms), blur drawer aktif sesudah settle
  (bukan frame pertama animasi) + cache status blur sistem,
  rebuild beranda sesudah drawer tutup ditunda ke idle,
  ikon mono/bentuk 168px (dari 192), cache ikon 12MB,
  warm-up 24 ikon.

## v1.78
- Optimasi lanjutan dari data HP v1.77 (jank 3,56%, p95 14ms,
  p99 53ms, 283 view, 112 buffer ikon HARDWARE 14MB):
  drawer divirtualisasi (GridView viewport recycle ~28 sel,
  bukan ScrollView full-height ~110 sel; header tetap di atas),
  halaman Statistik lazy, warm-up ikon dibatasi 40 + cache
  16MB, jalur sentuh tanpa Trace/ambang dp di-cache.
- Minimize bubble: percobaan sembunyi berurutan kanan/kiri/
  titik luar tepi dengan verifikasi bounds sepenuhnya di luar
  layar; gagal semua = bounds asli dipulihkan, panel tidak
  lagi bergeser sebagian terlihat, aplikasi lain tidak ditutup.

## v1.77
- Fase optimasi murni 120fps (tanpa fitur/tampilan baru): ikon
  HARDWARE + prepareToDraw di background, warm-up ikon + cuaca +
  icon pack ditunda sesudah frame pertama, rebind sel di tempat
  (tanpa rebuild canvas tiap badge/batch ikon), cache parse
  prefs/normalisasi pencarian/formatter jam, onDraw sel tanpa
  alokasi, blur tidak di-refresh per frame drag, trace section
  Mora* untuk Perfetto, R8 minify + shrink resources.
- Settings > Ekosistem Mora: tombol Optimalkan (compile speed)
  via root KazeSU (opsional, konfirmasi dulu).

## v1.76
- Animasi seret bubble ala video Android 17: stretch searah gerak, miring, ekor/kipas tumpukan, ikon bar pop berurutan.
- Buka/tutup tanpa lag: UI optimistis seketika, shell root persisten, ikon di-cache, tanpa polling dumpsys/sleep di jalur animasi.
- Minimize per-task tanpa HOME: panel digeser keluar layar, aplikasi foreground lain tidak ikut tertutup.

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

- Native core Rust (v1.19, `rust/`, libmora_native.so arm64-v8a):
  pencarian pintar (normalisasi + skor + alias), pemetaan glyph ikon
  mono GrapheneOS untuk 110 aplikasi + kata kunci sistem, statistik
  CPU/GPU/suhu dari /proc + sysfs, dan parsing/validasi file backup.
  UI tetap Java; bila library native gagal dimuat, semua jalur
  fallback ke implementasi Java lama. Status native terlihat di
  Settings > About > Native core. Build Rust jalan dari Gradle
  preBuild di GitHub Actions (cargo + NDK runner)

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
v1.13: fitur Recent dihapus total atas permintaan user (halaman kartu,
geser kanan, menu tekan lama, pengaturan Gestures terkait, service
Accessibility snapshot, izin PACKAGE_USAGE_STATS). Data lama Recent
(riwayat + snapshot lokal di filesDir/recents + pref terkait)
dibersihkan sekali saat aplikasi dibuka. Fitur lain tidak berubah:
drawer, Statistik geser kiri, dock otomatis tersering, badge notifikasi.

v1.14: menu tekan lama beranda ala video Lawnchair (baris segmented
gelap di titik sentuh, fade + scale spring dari jari, baris masuk
bergiliran, beranda mengecil/meredup, ketuk luar/Back menutup) dan
ikon monokrom GrapheneOS diterapkan ke semua aplikasi (lingkaran
putih, glyph hitam satu stroke, pemetaan per paket + kata kunci,
inisial untuk yang tidak dikenal; bisa dimatikan di
Settings > General > Ikon mono GrapheneOS).
v1.15: opsi on/off tema ikon yang jelas (baris "Tema ikon: Mono
GrapheneOS/Asli" di menu tekan lama beranda, ketuk langsung ganti
tanpa menutup menu; toggle sama di Settings > General dan
Settings > Home screen), ganti tema diterapkan seketika ke beranda,
dock, saran, drawer, dan ikon Fennec dengan guard generasi supaya
hasil load ikon tema lama tidak mengotori cache. Animasi tekan lama
dipoles 120fps: hardware layer selama animasi, durasi lebih pendek,
stagger baris 14ms, animator lama dibatalkan sebelum mulai; sel
drawer tidak lagi membaca pref di onDraw.

v1.16: semua update yang dipilih user. Posisi bebas beranda
(drag & drop: tekan lama ikon lalu geser ke mana pun, posisi
tersimpan per aplikasi, lepas tanpa geser membuka menu aplikasi,
bisa dimatikan/diatur ulang di Settings > Home screen).
Aplikasi tersembunyi dikelola rapi lewat checklist semua aplikasi
(centang = sembunyi dari drawer, beranda, dock, saran, pencarian;
tombol tampilkan semua). Gestur khusus yang bisa dipilih aksinya:
ketuk dua kali, geser kanan (default pencarian), geser kiri
(default Statistik); pilihan tidur/drawer/pencarian/notifikasi/
pengaturan/statistik/tersembunyi/tidak ada. Backup/restore layout
+ pengaturan (pin, posisi bebas, dock, tersembunyi, tema, gestur)
ke file teks v2, restore langsung menerapkan. Pencarian pintar:
alias wa/ig/tt/yt/tele, inisial, fuzzy subsequence, tanpa aksen,
aplikasi tersering/pin/dock naik; bisa dimatikan di
Settings > Search bar.

v1.17: perbaikan audit. Restore backup divalidasi penuh (header,
whitelist kunci/tipe, rentang nilai) dan ditolak atomik bila file
tidak valid; backup selalu menulis semua kunci dan restore memulihkan
penuh (bukan merge). Tekan lama ikon beranda membuka menu aplikasi
juga saat posisi bebas mati. Rotasi membangun ulang canvas beranda.
Cache ikon tidak lagi tercampur saat tema diganti di tengah warm-up.
Ikon bertumpuk digeser ke offset bebas terdekat. Checklist aplikasi
tersembunyi satu baris per paket.

v1.18: integrasi ekosistem Mora. Settings > Ekosistem Mora:
akses root KazeSU hanya diminta saat diketuk, daftar modul Mora
dari /data/adb/modules (nama, versi, status aktif/nonaktif),
toggle aktif/nonaktif modul (file disable, reboot untuk menerapkan),
tombol buka KazeSU Manager dan reboot. ID modul divalidasi sebelum
masuk perintah shell.

v1.20: perbaiki baris ikon paling bawah app drawer kepotong di tepi
layar/gesture bar. Padding bawah drawer kini inset gesture (fallback
24dp bila ROM melaporkan 0) + 28dp, padding bawah konten scroll
48dp, dan tinggi grid diberi ruang aman 16dp, jadi baris terakhir
bisa scroll sampai utuh di atas gesture bar.

v1.21: tombol on/off drag bebas ikon beranda di menu tekan lama
("Drag bebas: Nyala/Mati", ketuk langsung ganti tanpa menutup menu)
selain toggle di Settings > Home screen. Saat mati, ikon snap ke
grid simetris: kolom sama lebar, sel di tengah kolom, baris terakhir
tidak penuh dipusatkan, margin kiri/kanan sama; transisi dianimasikan
dari posisi lama. Saat nyala lagi, posisi bebas tersimpan kembali.

v1.22: animasi drag ikon ala video Lawnchair/iPhone. Tekan lama
ikon beranda (drag bebas nyala): ikon membesar spring, grid titik
simetris muncul, ikon lain meredup, zona "Lepas dari beranda" dan
"Copot pemasangan" meluncur masuk di atas. Seret ke zona: zona
membesar + berubah warna + haptic, lepas untuk unpin/uninstall.
Magnet grid ringan saat dekat titik grid. Transform GPU + hardware
layer, target smooth 120fps.

v1.23: geser kanan dari beranda tidak lagi membuka app drawer
(default lama pencarian dimigrasi ke tidak ada; aksi tetap bisa
dipilih di Settings > Gestures). Padding bawah drawer diturunkan
seperti Lawnchair supaya baris terakhir tidak terlalu tinggi.
Animasi ala video: menu aplikasi anchored segmented dari ikon
(App info/Remove/Uninstall/Customize), tekan lama ikon drawer
lalu geser untuk drag ke beranda dengan workspace preview,
placeholder sel, pill Cancel/Uninstall, dan snackbar
"Item removed · Undo". Smooth 120fps: tanpa hardware layer
drawer full-screen, badge/ikon hanya invalidate sel terlihat,
settle drawer lebih singkat, frame rate 120 diminta eksplisit.

v1.24: ikon paling bawah drawer tidak kepotong lagi. Akarnya
pembulatan dp: tinggi grid dihitung dp(total) sedangkan sel+spacing
membulat ke atas per baris, selisih menumpuk ~10dp dan baris
terakhir ter-clip; kini tinggi grid dihitung dalam px + ruang aman,
padding bawah drawer/konten dinaikkan secukupnya. Menu tekan lama
(aplikasi + beranda) jadi satu kartu utuh dengan divider, celah
antar baris tidak tembus ikon. Smooth: bitmap ikon di-cache di sel
drawer (onDraw tanpa lookup LruCache), listener drag dipasang sekali
per sel recycle, feedback tekan ikon mengecil halus.

v1.25: perbaikan audit v1.24. Listener drag sel drawer yang
dipasang sekali per recycle masih menangkap aplikasi pertama
sel itu pada ketuk/tekan lama, jadi setelah scroll drawer bisa
membuka aplikasi/menu yang salah; kini entry dibaca dari sel
saat jari lepas (seperti jalur drag). Skala feedback tekan
direset saat sel di-bind ulang, dan menu aplikasi ikut tertutup
saat tombol Home ditekan (tidak nyangkut di atas beranda).

v1.26: opsi Clear cache di halaman Statistik. Kartu CACHE di bawah
Memory/Storage berisi tombol "Clear cache semua aplikasi" dengan
konfirmasi; root KazeSU hanya diminta saat tombol dikonfirmasi,
lalu menjalankan pm trim-caches 999G (cache aplikasi yang eligible
dibersihkan Android, data/login/file pribadi tidak dihapus).
Status menampilkan proses, hasil ruang bebas yang bertambah
(diukur sebelum/sesudah), atau root ditolak/gagal; tombol nonaktif
selama proses supaya tidak dobel.
Ketuk dua kali di beranda juga dijadikan default tidur dan aktif
(migrasi sekali untuk instalasi lama; setelah itu bisa diubah lagi
di Settings > Gestures). Bila API tidur sistem ditolak ROM dan root
launcher sudah diizinkan, fallback-nya input keyevent 223 via root.

v1.27: opening intro dipasang. Animasi pembuka native (ikon anime
+ ring/glow, judul Mora LAUNCHER, tagline Ringan/Smooth/120Hz,
partikel, lalu fade ke beranda) tampil sekali pada launch pertama
instalasi baru maupun launch pertama setelah update ke v1.27,
kemudian tidak muncul lagi. Ketuk layar atau Back untuk skip;
bisa diputar lagi dari Settings > About > Opening intro.
Transform/alpha saja supaya tetap ringan dan smooth 120Hz.
v1.28: shortcut aplikasi di menu tekan lama (LauncherApps,
dinamis/statis, maks 4, hanya bila Mora Launcher launcher
bawaan), pencarian kontak (READ_CONTACTS) + file foto/video/
audio/unduhan (READ_MEDIA_*) di drawer search dengan baris
izin bila belum diberikan, toggle di Settings > Search bar,
kunci backup searchContacts/searchFiles (Java + Rust).

v1.29: perbaikan audit v1.28. Pencarian file memakai LIMIT di
sortOrder yang ditolak MediaProvider Android 11+ ("Invalid token
LIMIT", targetSdk 34) lalu tertelan catch, jadi hasil file hampir
pasti kosong; kini memakai QUERY_ARG_LIMIT, kontak memakai
LIMIT_PARAM_KEY, dan hasil file duplikat antar koleksi (mis. foto
yang juga di Unduhan) didedupe.

v1.30: style jam home screen bisa dikustomisasi. Default tetap
persis tampilan sebelumnya; delapan opsi tambahan dari preview:
Minimal Tipis, Bold Pixel, Serif Elegan, Analog, Mono Digital
(detik + baterai/storage/refresh real, update tiap detik hanya
saat style ini aktif), Outline, Rounded Cute, dan Kartu Pastel
(chip baterai/refresh/sisa storage real, tanpa cuaca palsu).
Pilih dari Settings > Home screen, Settings > At a Glance, atau
menu tekan lama beranda "Style jam". Pilihan tersimpan, langsung
diterapkan, dan ikut backup/restore (kunci clockStyle, rentang
0-8, validator Java + Rust).

v1.31: perbaikan audit v1.30. Tick jam berhenti total saat
launcher di background (onPause) dan hidup lagi di onResume;
detik Mono Digital hanya update tiap detik saat beranda
terlihat (drawer/settings/statistik terbuka cukup 20 detik,
ditick ulang saat ditutup). Data baterai/storage/glance
di-cache 15 detik dan hanya dibaca style yang menampilkannya,
jadi tick detik tidak membaca sticky broadcast + StatFs
tiap detik.

v1.32: perbaikan audit v1.31. Tick jam style non-Mono (dan Mono
saat drawer/settings/statistik terbuka) kini selaras batas menit
berikutnya + buffer 50ms, bukan delay tetap 20 detik, jadi menit
berganti tepat waktu dan wakeup lebih jarang. Tekan Home dari
drawer/statistik (onNewIntent) langsung men-tick jam, detik Mono
tidak basi menunggu tick terjadwal.

v1.33: widget jam & cuaca native, wallpaper blur otomatis, dan
icon pack eksternal. Kartu At a Glance kini menampilkan jam +
cuaca real Open-Meteo (suhu, kondisi Bahasa Indonesia, kota dari
geocoder) di atas baterai/storage; lokasi kasar hanya diminta
saat widget diketuk atau toggle dinyalakan, tidak ada prompt saat
launcher dibuka, data di-cache 30 menit dan keadaan belum
izin/memuat/gagal/data lama ditampilkan jujur. Wallpaper blur
sistem (cross-window API 31+) default otomatis: wallpaper
diburamkan hanya saat drawer/statistik/settings/menu terbuka,
beranda tetap tajam; mode Mati/Selalu dan kekuatan 20/40/70 di
Settings > General/Home screen, drawer/statistik/settings
sedikit tembus supaya blur terlihat, dan status jujur bila blur
sistem nonaktif di ROM. Icon pack eksternal terpasang ditemukan
lewat intent tema launcher umum (ADW/GO/Apex/Nova), appfilter.xml
diparse (component -> drawable + iconback/iconmask/iconupon/
scale), dipilih dari Settings > General/Home screen atau menu
tekan lama; aplikasi tak terpetakan memakai iconback pack atau
fallback mono/asli, pack dicopot otomatis kembali ke tema ikon.
Kunci backup baru iconPackPkg, wallpaperBlurMode,
wallpaperBlurRadius, widgetWeather (validator Java + Rust).

v1.34: halaman kedua + folder aplikasi. Beranda kini dua
halaman dengan indikator titik di atas dock: geser kiri dari
halaman 1 ke halaman 2, geser kiri lagi dari halaman 2 ke
Statistik, geser kanan dari halaman 2 kembali ke halaman 1,
Back dari halaman 2 kembali, dan tekan Home selalu kembali
ke halaman 1. Pin dan posisi bebas tiap halaman terpisah
(tekan lama aplikasi: Pin ke halaman 1 / Pin ke halaman 2;
drag dari drawer masuk halaman yang sedang aktif). Folder
aplikasi: buat dari menu tekan lama beranda, Settings >
Folders/Home screen, atau tekan lama aplikasi > Tambah ke
folder; sel folder menampilkan mini ikon 2x2 + badge gabungan,
ketuk membuka panel folder (grid aplikasi, Tambah/Ganti nama/
Hapus), tekan lama aplikasi di folder untuk mengeluarkan,
tekan lama folder untuk atur/pindah halaman/hapus. Kunci
backup baru pinned2, homePos2, folders (validator Java +
Rust, restore penuh atomik).

v1.35: gabungan konsep fitur Lawnchair + Nova Launcher Pro
(konsep saja, tidak ada kode Lawnchair/Nova yang disalin; lihat
NOTICE). Bentuk ikon ala Lawnchair: Bulat (default, tampilan
sebelumnya), Squircle, Kotak membulat, Tetes, Segi enam, Kotak,
diterapkan ke tema mono/asli/icon pack di beranda, dock, drawer,
saran, dan folder (Settings > General/Home screen). Tab kategori
drawer ala Nova: Semua/Sering/Sosial/Media/Game/Sistem/Lainnya,
chip digeser horizontal di atas saran, kategori dari
ApplicationInfo.category + kata kunci paket/label + flag sistem,
Sering urut jumlah launch; pencarian tetap mencari semua
aplikasi. Label ikon drawer on/off. Kunci desktop ala Nova:
drag ikon, pin/remove, folder, dock, sembunyikan, dan uninstall
dari menu dikunci sampai dibuka lagi (menu tekan lama beranda
atau Settings > Home screen). Gaya badge notifikasi: Angka
(default), Titik saja, Mati. Gestur ala Nova yang bisa dipilih
aksinya: cubit masuk (default Pengaturan), cubit keluar
(default App drawer), dua jari geser bawah (default Panel
notifikasi), dua jari geser atas (default Pencarian), di
Settings > Gestures. Kunci backup baru iconShape, badgeStyle,
lockDesktop, drawerTabs, drawerLabels, gesturePinchInAction,
gesturePinchOutAction, gestureTwoDownAction,
gestureTwoUpAction (validator Java + Rust, restore penuh atomik).
Ditambah konsep Smart Launcher di v1.35 yang sama (konsep saja,
lihat NOTICE): Smart Search di drawer menghitung ekspresi
(12*8, (3+4)/2, 50% dari pola persen postfix) dan mengonversi
satuan (10 km ke mil, 100 cm ke inci, 1 gb ke mb, 32 c ke f,
60 mph ke kmh; panjang/berat/data/suhu/kecepatan, tanpa kurs
mata uang offline), hasil diketuk untuk disalin, bisa dimatikan
di Settings > Search bar. Gelembung kategori Smart opsional di
beranda (chip Sosial/Media/Game/Sistem/Lainnya + jumlah, ketuk
membuka drawer di tab itu; Settings > Home screen, default
mati supaya beranda tetap minimal). Aksen ambient wallpaper:
warna aksen mengikuti warna utama wallpaper (WallpaperColors,
tanpa izin) untuk badge, tab, ring dock, dan titik halaman;
memilih warna aksen manual mematikannya. Tab kategori kini
menampilkan jumlah aplikasi dan isinya diurutkan pintar
(tersering dulu) ala Smart Launcher. Kunci backup tambahan
ambientAccent, smartBubbles, smartCalc (Java + Rust).

v1.36: widget Android asli (AppWidgetHost). Tambah dari menu tekan
lama beranda "Widget Android" atau Settings > Widgets: picker
semua widget home screen aplikasi terpasang, bisa dicari, ikon +
ukuran minimum tampil. Alur sistem penuh: allocateAppWidgetId,
bindAppWidgetIdIfAllowed, dialog izin bind bila ROM meminta, lalu
aktivitas konfigurasi widget bila provider punya. Widget tampil di
canvas halaman 1/2 (posisi bebas tersimpan per halaman), ketuk
diteruskan ke widget asli dan sentuhan di widget tidak memicu
swipe drawer/halaman supaya widget scroll tetap jalan. Tekan lama
lalu geser untuk memindah; tekan lama tanpa geser membuka menu
Ubah ukuran (preset dihormati resizeMode + min/max provider),
Pindah halaman, Konfigurasi widget, Hapus widget (konfirmasi,
deleteAppWidgetId). Kunci desktop mengunci tambah/geser/atur/
hapus. HostView di-cache per ID supaya rebuild canvas tidak
flicker, updateAppWidgetSize hanya saat ukuran berubah, host
startListening saat resumed dan stopListening saat pause/destroy.
Provider dicopot/nonaktif menampilkan placeholder jujur dan ID
dipertahankan sampai user menghapus. Pending bind/configure
disimpan supaya proses mati di tengah dialog tidak kehilangan ID;
pending basi >10 menit dibersihkan. Widget tidak ikut backup/
restore karena ID widget khusus perangkat/host ini; reset
beranda menghapus semua widget.

v1.37: patch audit widget v1.36.
Pending konfigurasi ulang yang basi tidak lagi menghapus widget
yang sudah terpasang; pending lama yang ditimpa pending baru
dibuang ID-nya supaya tidak bocor jadi widget yatim; reset
beranda ikut membersihkan pending. Tekan lama kini bekerja di
seluruh permukaan widget termasuk area non-klik dan placeholder
provider dicopot. Rebuild canvas (mis. badge notifikasi) ditunda
selama sentuhan widget aktif dan drag widget yang UP-nya hilang
dipulihkan di onResume, jadi rebuild tidak terkunci. HostView
basi dibuang saat provider dicopot, diikat ulang bila provider
berubah, dan kegagalan createView jadi placeholder, bukan crash.
Preset ukuran tidak mengubah dimensi yang tidak boleh di-resize
dan batas maksimum provider diterapkan terakhir.

v1.38: menu tekan lama ringkas + optimasi sweet2.
Menu beranda bukan lagi daftar 12 baris (+-624dp): header
Beranda + chip kunci, 4 tile cepat (Wallpaper, Widget,
Folder, Aplikasi), dan 4 baris (Tampilan, Aplikasi
tersembunyi, Halaman, Pengaturan) dalam kartu +-366dp
dengan ripple. Tema ikon, style jam, drag bebas, dan dot
notifikasi pindah ke submenu Tampilan; semua fungsi lama
tetap ada. Bug lama diperbaiki: kunci desktop tidak lagi
toggle sendiri saat menu dibuka, hanya saat chip diketuk.
Optimasi: hitung tab drawer + gelembung kategori satu pass
(sebelumnya parse prefs dan pindai aplikasi 7x/5x tiap
refresh), kategori drawer di-cache per aplikasi, cache
ikon dibatasi 24MB berbasis byte (sebelumnya 384 entri
bisa +-55MB), dan cache ikon dilepas saat onTrimMemory /
onLowMemory. Menu memakai satu animasi kartu tanpa stagger
per baris.

v1.39: Fase 0.1 identitas komponen + user (branch
mora-launcher-fitur). Identitas aplikasi kini per ikon launcher
dengan kunci pkg/class#userId (userId 0, disiapkan untuk work
profile), bukan per paket: aplikasi dua ikon muncul sebagai
entri terpisah dan bisa di-pin, masuk dock/folder, dan
disembunyikan per ikon. Pin, dock, folder, hidden, posisi
beranda, cache ikon, dan hitungan launch memakai kunci baru;
badge, info, copot, dan shortcut tetap per paket. Data lama
kunci paket dimigrasi otomatis ke ikon launcher pertama
paketnya (tabrakan digabung), dan backup lama tetap bisa
direstore lalu dimigrasi. Validasi backup Java + Rust menerima
format lama dan baru. Tampilan tidak berubah.

v1.40: Fase 0.2 langkah 1, refactor BackupManager (branch
mora-launcher-fitur). exportSettings, importSettings, validasi
backup, BACKUP_KEYS, sanitizePrefs, dan penanganan hasil picker
file (request 41/42) dipindah utuh dari MainActivity ke
BackupManager.java lewat interface Host kecil (activity, prefs,
toast, onBackupRestored). Perilaku 100% sama: format file,
whitelist kunci, validasi Java + Rust, restore atomik penuh
bukan merge, backup lama tetap bisa direstore, pesan toast sama.
MainActivity 10.563 -> 10.131 baris. Label About diperbarui ke
v1.40 (sebelumnya tertinggal di v1.38). Tidak ada fitur baru.

v1.41: patch audit identitas v1.39/v1.40 (branch
mora-launcher-fitur). Validator backup Java + Rust menerima
token bentuk pendek pkg/.Class, pkg/Class tanpa #userId, dan
#00, tetapi migrasi tidak menormalisasikannya ke bentuk
kanonis pkg/class.penuh#0 sehingga token itu lolos restore
namun tidak pernah cocok dengan ikon mana pun. Migrasi kini
menormalisasi token di pin, dock, hidden, posisi beranda,
folder, dan hitungan launch (tabrakan tetap digabung, posisi
komponen yang sudah ada tetap menang, token folder_ dan token
tidak valid tidak disentuh). Format backup dan tampilan tidak
berubah. Belum diuji di HP.

v1.42: Fase 0.2 langkah 2, refactor SettingsScreens (branch
mora-launcher-fitur). showSettingsList, showSettingsCategory,
semua pemilih (style jam, wallpaper blur + kekuatan, icon pack,
aksi gestur, gaya badge, bentuk ikon, warna aksen, mesin
pencari, angka), preset sweet2, dan Ekosistem Mora (root
KazeSU + modul) dipindah utuh dari MainActivity ke
SettingsScreens.java lewat interface Host; state Settings
(halaman, kategori aktif, status root, daftar modul) kini milik
SettingsScreens. Perilaku 100% sama, tidak ada fitur/preferensi
baru, backup lama tetap bisa direstore. MainActivity
10.164 -> 9.330 baris. Belum diuji di HP.

v1.43: Fase 0.2 langkah 3, refactor WidgetController (branch
mora-launcher-fitur). Picker, bind, configure, menu widget,
ukuran preset, wrapper drag/tekan lama, placeholder provider
dicopot, cache HostView, dan pending bind/configure dipindah
utuh dari MainActivity ke WidgetController.java lewat interface
Host; state widget (manager, host, pending, sentuhan/drag,
cache view/ukuran) kini milik WidgetController. Perilaku 100%
sama, tidak ada fitur/preferensi baru, backup lama tetap bisa
direstore, widget tetap tidak ikut backup. MainActivity
9.330 -> 8.378 baris. Belum diuji di HP.

v1.44: Fase 0.2 langkah 4, refactor DrawerController (branch
mora-launcher-fitur). BuildUi drawer, tab kategori + gelembung
kategori, baris saran, drag drawer mengikuti jari, dan pencarian
(skor pintar, Smart Search, saran web, kontak/file lokal)
dipindah utuh dari MainActivity ke DrawerController.java lewat
interface Host; state drawer (terbuka/drag/settle, tab aktif,
kotak pencarian, token saran/lokal, executor pencarian) kini
milik DrawerController. Perilaku 100% sama, tidak ada
fitur/preferensi baru, backup lama tetap bisa direstore.
MainActivity 8.378 -> 7.043 baris. Belum diuji di HP.

v1.45: Fase 0.2 langkah 5, refactor GestureController (branch
mora-launcher-fitur). dispatchTouchEvent level Activity, aksi
gestur, cubit masuk/keluar, dua jari geser atas/bawah, ketuk
dua kali, dan tekan lama menu beranda dipindah utuh dari
MainActivity ke GestureController.java lewat interface Host;
state sentuh (titik turun, kecepatan, swipeHandled, tekan lama,
multi-jari) kini milik GestureController. Perilaku 100% sama,
tidak ada fitur/preferensi baru, backup lama tetap bisa
direstore. MainActivity 7.043 -> 6.617 baris. Belum diuji di HP.

v1.46: Fase 0.3, unit test Java lokal logika inti (branch
mora-launcher-fitur). Logika murni dipindah apa adanya ke
CoreLogic.java (validasi/parse backup, kategori drawer, label
aksi gestur, Smart Search kalkulator/konverter, skor pencarian
fallback Java, pemilihan dock otomatis); pemanggil lama
(BackupManager, DrawerController, GestureController,
MainActivity) kini delegasi, jalur native Rust tetap
didahulukan. JUnit 4.13.2 sebagai testImplementation saja
(tidak masuk APK), 35 test di app/src/test (normal, batas,
input rusak: backup kunci asing/tipe salah, 12*8, 10 km ke
mil, kategori sistem/game/sosial). Perilaku 100% sama, tidak
ada fitur/preferensi baru, backup lama tetap bisa direstore.
Belum diuji di HP.

v1.47: Fase 0.4 tahap pertama, targetSdk/compileSdk 34 -> 35
(branch mora-launcher-fitur). Edge-to-edge wajib target 35 sudah
dipakai sejak lama (decorFitsSystemWindows false + padding inset
di beranda/drawer/Statistik/Settings); kini inset displayCutout
kiri/kanan ikut dihitung dan scrim kontras status bar dimatikan
di API 35+. Akses media sebagian Android 14+
(READ_MEDIA_VISUAL_USER_SELECTED) dideklarasikan dan dikenali
pencarian file, jadi pilihan foto/video user tidak lagi dianggap
belum izin. Predictive back TIDAK diaktifkan: di target 35 masih
opt-in dan onBackPressed masih dipanggil; migrasi callback baru
wajib di tahap target 36. Tidak ada fitur/preferensi baru, jadi
BACKUP_KEYS dan Rust tidak berubah, backup lama tetap bisa
direstore. Belum diuji di HP.

v1.48: Fase 0.4 tahap kedua, targetSdk/compileSdk 35 -> 36
(branch mora-launcher-fitur). Predictive back dimigrasi:
target 36 di Android 16 tidak lagi memanggil onBackPressed()
dan tidak mengirim KEYCODE_BACK, jadi Back kini ditangani
OnBackInvokedCallback platform (API 33+, tanpa AndroidX,
enableOnBackInvokedCallback=true di manifest) dengan urutan
yang sama persis (intro, folder, menu aplikasi, menu beranda,
Settings, Statistik, batalkan pencarian, tutup drawer,
halaman 2 ke 1; di beranda Back tetap tidak melakukan
apa-apa). API < 33 tetap lewat onBackPressed(). Audit target
36: edge-to-edge tidak bisa opt-out lagi (sudah edge-to-edge
sejak target 35, inset systemBars+displayCutout+ime tetap),
tidak ada kunci orientasi/aspect-ratio/resizeable yang
diabaikan layar besar, elegantTextHeight tidak dipakai, izin
media sebagian/lokasi kasar, notification listener,
AppWidgetHost, blur wallpaper, dan 120Hz tidak berubah.
Tidak ada fitur/preferensi baru, jadi BACKUP_KEYS dan Rust
tidak berubah, backup lama tetap bisa direstore. Belum diuji
di HP.

v1.49: Fase 1.1, scrubber huruf drawer (branch
mora-launcher-fitur). Strip vertikal #A-Z satu View custom di
tepi area scroll drawer (overlay, layout grid tidak bergeser),
sentuh/geser lompat ke huruf dengan bubble besar + haptic
ringan tiap pindah huruf; huruf kosong lompat ke huruf
berikutnya yang ada. Hanya tampil di mode urut alfabet (tab
Semua) dan sembunyi otomatis saat pencarian aktif atau tab
kategori lain. Toggle "Scrubber huruf drawer" (default mati)
dan posisi kanan/kiri di Settings -> App drawer; preferensi
drawerScrubber/drawerScrubberSide ikut backup (whitelist Java
+ Rust, sisi di-clamp 0..1, backup lama tetap bisa direstore).
Index huruf dihitung sekali saat daftar berubah (applyFilter),
onDraw tanpa alokasi, tanpa timer baru. Sentuhan scrubber
dikonsumsi penuh dan GestureController melewati MOVE selama
scrubber aktif, jadi tidak bentrok scroll/drag tutup drawer.
Logika huruf/tujuan murni di CoreLogic + ScrubberTest, test
Rust backup diperbarui. Belum diuji di HP.

v1.50: patch audit scrubber huruf drawer (lokal, belum diuji
di HP). endScrub di tengah sentuhan (drawer ditutup Back/Home
atau tab diganti jari kedua saat jari masih di strip) kini
mempertahankan kepemilikan sentuh sampai UP/CANCEL, jadi MOVE
sisa tidak ditafsirkan gestur sebagai drag buka/tutup drawer;
state scrubber yang UP/CANCEL-nya hilang dipulihkan di
ACTION_DOWN berikutnya. Warna bubble dibaca live dari aksen
(tidak basi, tanpa alokasi GradientDrawable per applyFilter),
posisi kanan/kiri memakai gravity absolut supaya label tetap
benar di locale RTL. Tidak ada fitur/preferensi baru, jadi
BACKUP_KEYS dan Rust tidak berubah, backup lama tetap bisa
direstore.

v1.51: Fase 1.2, ganti nama + ikon per aplikasi (branch
mora-launcher-fitur). Tekan lama aplikasi -> "Ubah nama &
ikon": label custom (maks 40 karakter, nama asli tetap bisa
dicari di pencarian) dan sumber ikon per aplikasi (ikut tema
global, asli, mono, icon pack terpasang tertentu, gambar
galeri, atau Reset). Label custom dipakai di drawer, beranda,
dock, folder, dan saran; urutan alfabet + scrubber mengikuti
nama tampil, kategori tab tetap dari nama asli. Data di pref
appCustom (peta kunci komponen -> label/sumber, label
base64url) ikut backup dengan whitelist Java + Rust dan test
di kedua sisi; backup lama tanpa appCustom tetap bisa
direstore, record kunci paket lama dimigrasi ke komponen.
Gambar galeri dipotong persegi + dikecilkan 192px di
background (downsample + orientasi EXIF, tanpa izin media)
dan disimpan sebagai PNG kecil di filesDir/custom-icons;
gambarnya TIDAK ikut backup (dijelaskan di dialog), restore
tanpa file itu jatuh ke tema global. Hanya cache ikon
aplikasi yang berubah yang dibuang (iconVersion per entri,
cache 24MB tetap). Kunci desktop mengunci dialog Ubah.
Belum diuji di HP.

v1.52: Fase 1.3, pin shortcut ke beranda (branch
mora-launcher-fitur). Di menu tekan lama aplikasi, baris
shortcut kini punya tombol pin (＋/✓) dan tekan lama baris
membuka dialog yang sama: pin ke halaman 1 atau 2, atau
pindah/hapus bila sudah terpin (asumsi penyederhanaan: menu
pin, bukan seret dari menu). Permintaan pin dari aplikasi
lain (ACTION_CONFIRM_PIN_SHORTCUT) ditangani dengan dialog
konfirmasi pilih halaman; Batal tidak accept dan tidak
menyimpan apa pun. Sel shortcut di beranda memakai ikon
shortcut + badge kecil ikon aplikasi asal, ketuk menjalankan,
tekan lama menu Buka/Pindah halaman/Hapus, tekan lama +
geser drag bebas dengan zona Remove saja. Shortcut yang
tidak lagi valid (aplikasi dicopot/shortcut dihapus/nonaktif)
tampil redup dengan label tersimpan dan tetap bisa dihapus;
bila Mora bukan launcher bawaan, menu aplikasi menampilkan
catatan jujur dan ketuk sel memberi toast yang sama. Data di
pref pinnedShortcuts (id lokal, paket, id shortcut + label
base64url, halaman) ikut backup dengan whitelist Java + Rust
dan test di kedua sisi; posisi bebas memakai homePos/homePos2
token shortcut_<id>, backup lama tanpa pinnedShortcuts tetap
bisa direstore. Pin/hapus/restore menyinkronkan set terpin ke
sistem (LauncherApps.pinShortcuts) supaya shortcut dinamis
tidak hilang. Kunci desktop mengunci pin/pindah/hapus.
Reset beranda ikut menghapus shortcut terpin. Belum diuji
di HP.

v1.53: Fase 1.4, ikon monochrome sebagai fallback (branch
mora-launcher-fitur). Mode mono GrapheneOS tetap memakai
pemetaan 110 aplikasi + kata kunci. Aplikasi yang belum
terpetakan kini memakai lapisan monochrome ikon adaptif
sistem (AdaptiveIconDrawable.getMonochrome, Android 13+)
digambar satu warna tinta di lingkaran putih yang sama;
bila lapisan itu tidak ada, baru inisial seperti sebelumnya.
Toggle "Ikon mono pakai monochrome sistem" di Settings >
General, default nyala, ikut backup (kunci monoSystem,
whitelist Java + Rust + test). Berlaku untuk tema mono
global dan pilihan ikon mono per aplikasi. Kerja di thread
background pemuat ikon, hasil masuk cache ikon 24MB yang
sama, tanpa RAM tambahan. Belum diuji di HP.

v1.54: Fase 2.1, halaman beranda dinamis 2..8 (branch
mora-launcher-fitur). Jumlah halaman diatur di Settings >
Home screen (2-8, default 2 = perilaku lama), tombol + di
indikator saat di halaman terakhir, halaman kosong terakhir
bisa dihapus dari Settings; mengecil ditolak jujur bila
halaman yang dibuang masih ada isinya. Titik indikator
mengikuti jumlah halaman, Home tetap balik ke halaman 1,
geser kiri halaman berikutnya dan dari terakhir ke
Statistik, geser kanan/Back halaman sebelumnya. Pin dan
posisi per halaman kunci generik pinned_<n>/pos_<n>
(n 1-based); data lama pinned/pinned2/homePos/homePos2
dimigrasi otomatis (digabung bila kunci baru sudah ada).
Backup baru header v3 memakai skema generik + homePages,
backup lama tetap bisa direstore dan dipetakan; folder,
shortcut terpin, dan widget mendukung halaman 0..7 dan
menu pindah halaman memilih dari semua halaman. Canvas
hanya membangun halaman aktif. Belum diuji di HP.

v1.55: patch audit v1.50-v1.53 (lokal, belum diuji di HP).
Picker galeri: downsample dari sisi terpanjang + batas piksel
dan tangkap OutOfMemoryError, screenshot sangat panjang/
panorama tidak lagi FC. Monochrome sistem: clip lingkaran
dan layer kosong/nyaris transparan jatuh ke inisial, bukan
lingkaran putih kosong. Label asli >40 karakter tidak lagi
terpotong jadi label custom dan Reset mengembalikan nama
asli utuh. Pin shortcut divalidasi sebelum simpan/accept
(batas 128 juga sebelum accept), label encode selalu
non-kosong supaya backup sendiri bisa direstore, sync
pinShortcuts menyaring id tak dikenal dan meng-unpin paket
yang hilang sesudah restore/reset beranda, token posisi
ikut pindah halaman dan dibersihkan dari semua halaman saat
dihapus. Tidak ada preferensi baru, BACKUP_KEYS dan Rust
tidak berubah, backup lama tetap bisa direstore.
Sisa temuan sedang sekalian dibereskan: cache appfilter
per paket (pack global dan per aplikasi tidak tertukar),
ikon gagal dimuat tidak di-retry tiap refresh 120ms
(negative cache 60 detik), rename di tengah reload tidak
hilang (generasi reload/kustomisasi + terapkan ulang saat
daftar tiba), dan migrasi appCustom token pendek kini
mengurutkan ulang daftar serta membuang cache ikon yang
berubah. Belum diuji di HP.

v1.56: Fase 2.2, resize widget tarik tepi (branch
mora-launcher-fitur). Tekan lama widget > "Ubah ukuran
(tarik tepi)" menampilkan bingkai dengan handle di 4 sisi
(hanya sisi yang diizinkan resizeMode provider; widget
tanpa resize ditolak jujur). Tarik handle: tepi snap ke
grid beranda (kolom/baris ikon), hormati minWidth/
minHeight, minResize, dan maxResize provider serta batas
canvas; label pratinjau ukuran dp + sel dan haptic ringan
tiap snap. Selama menarik hanya LayoutParams widget itu
yang berubah (tanpa rebuild canvas); lepas = ukuran +
posisi disimpan lalu updateAppWidgetOptions ke provider.
Ketuk di luar bingkai atau Back = selesai, ketuk di dalam
tidak mengetuk widget, jari kedua membatalkan tarikan,
sentuhan handle tidak memicu swipe halaman/drawer.
Preset ukuran lama tetap ada sebagai opsi cepat. Dari
menu Settings, widget di halaman lain dibuka halamannya
dulu. Kunci desktop tetap mengunci. Tidak ada preferensi
baru, BACKUP_KEYS dan Rust tidak berubah. Belum diuji
di HP.

v1.57: Fase 2.3, folder di dock + swipe-up folder (branch
mora-launcher-fitur). Folder dapat di-pin ke dock dari menu
tekan lama folder ("Pin ke dock", hormati Jumlah ikon dock;
dock penuh ditolak jujur, folder tidak diusir diam-diam oleh
pin aplikasi maupun dock otomatis tersering). Sel folder di
dock memakai mini ikon 2x2 + badge gabungan yang sama, tanpa
label seperti ikon dock lain, urutan campuran aplikasi +
folder dipertahankan. Opsi "Gaya folder" di Settings >
Folders dan Settings > Dock: Panel (default, ketuk buka isi
folder seperti sebelumnya) atau Cover (ketuk menjalankan
aplikasi pertama folder, geser atas pada folder membuka
panel; folder kosong tetap membuka panel). Swipe-up folder
gaya cover tidak membuka drawer; geser menyamping/bawah
melepas kepemilikan ke gestur halaman/notifikasi, jari kedua
membatalkannya, tekan lama folder tetap membuka menu.
Token folder_<id> di pref dock ikut backup (whitelist Java +
Rust, folderStyle di-clamp 0..1), backup lama dock hanya
aplikasi tetap bisa direstore, folder terhapus otomatis
lepas dari dock. Belum diuji di HP.

v1.58: patch audit v1.54-v1.56 (branch mora-launcher-fitur,
diterapkan sesudah Fase 2.3). Tap handle resize widget tanpa
geser tidak lagi menyimpan ukuran menyusut (termasuk di
landscape), semantik minResize diperbaiki agar widget responsif
bisa menyusut sampai minResizeWidth/Height, sisa stream sentuh
sesudah resize berakhir di tengah (Back) ditelan gestur.
Ikon galeri pada aplikasi berlabel asli >40 karakter tidak lagi
memotong nama permanen. Widget yang ditambah di halaman 3-8
tidak lagi jatuh ke halaman 2 bila proses mati saat dialog
bind/configure. Backup ekspor sendiri dengan >64 folder kini
bisa direstore. Sync shortcut lama tidak lagi meng-unpin pin
baru, update icon pack global tidak lagi dianggap dicopot, dan
halaman bisa dikecilkan walau ada pin basi aplikasi yang sudah
dicopot. Tidak ada preferensi baru, BACKUP_KEYS dan Rust tidak
berubah, backup lama tetap bisa direstore. Belum diuji di HP.

v1.59: Fase 2.4, gestur per ikon (branch mora-launcher-fitur).
Tekan lama ikon aplikasi/folder > "Gestur ikon": pilih aksi
geser atas dan geser bawah per ikon beranda/dock. Pilihan:
shortcut tertentu aplikasi itu, buka aplikasi lain, buka
folder, aksi launcher (Pencarian aplikasi, Panel notifikasi,
Statistik), atau Tidak ada. Titik aksen halus di bawah ikon
menandai ikon yang punya gestur, bisa dimatikan di Settings >
Gestures > "Titik gestur ikon" (default nyala). Arbitrase:
ambang 36dp dominan vertikal; gerak menyamping melepas ke
gestur halaman, arah tanpa aksi melepas ke drawer/notifikasi,
folder gaya cover tanpa aksi atas tetap swipe-up membuka
panel, jari kedua membatalkan, tekan lama tetap drag/menu.
Data pref iconGestures + iconGestureDot ikut backup lewat
BACKUP_KEYS + whitelist Java + validate_backup Rust, lengkap
test di kedua sisi; backup lama tetap bisa direstore dan
token lama/bentuk pendek dimigrasi. Kunci desktop mengunci
pengaturan gestur; folder terhapus membuang record gesturnya
dan target yang hilang gagal jujur via toast. Belum diuji
di HP.

v1.60: patch audit v1.57-v1.59 (branch mora-launcher-fitur).
Pinch/two-finger di atas ikon atau folder dock tidak lagi
membuka aplikasi sendiri saat jari terakhir lepas. Kunci
desktop kini juga mengunci hapus/edit folder dari panel.
Edit isi folder mempertahankan urutan lama dan tidak
membuang anggota tersembunyi/dicopot, nama folder dibersihkan
agar backup ekspor sendiri selalu bisa direstore, dan token
folder yatim tidak lagi makan slot dock atau lolos restore.
Menurunkan Jumlah ikon dock lalu pin aplikasi tidak lagi
mengusir pin lain diam-diam, swipe dari ikon yang menimpa
folder cover tidak membuka folder di bawahnya, dan tekan
lama glance/search pill tidak lagi memicu menu plus klik.
Tidak ada preferensi baru, backup lama tetap bisa direstore.
Belum diuji di HP.

v1.61: Fase 3.1, pencarian pengaturan + kalender,
plus perbaikan FC ConcurrentModificationException
thread mora-load-apps (warm-up ikon background kini
mengiterasi snapshot salinan entri, bukan list yang
disortir handler main thread; FC v1.59/v1.60)
(branch mora-launcher-fitur). Ketik bluetooth, wifi,
baterai, tampilan, dll. di drawer memunculkan maks 3
pintasan halaman Settings sistem (daftar Intent
Settings.ACTION_* statis, alias Indonesia/Inggris,
hanya tampil bila resolve di ROM). Event kalender 7
hari ke depan yang judulnya cocok tampil maks 3, ketuk
membuka event; izin READ_CALENDAR hanya diminta saat
toggle Cari kalender dihidupkan (default mati) atau
baris izin diketuk. Toggle per sumber di Settings >
Search bar (Cari pengaturan sistem default nyala,
Cari kalender default mati), debounce 250ms dan query
background sama seperti kontak/file. Pref
searchSettings/searchCalendar ikut backup lewat
BACKUP_KEYS + whitelist Java + validate_backup Rust,
lengkap test di kedua sisi; backup lama tetap bisa
direstore. Belum diuji di HP.

v1.62: Fase 3.2, sembunyikan aplikasi dengan biometrik
(branch mora-launcher-fitur). Toggle "Kunci aplikasi
tersembunyi" di Settings > App drawer (default mati):
menghidupkan wajib lolos BiometricPrompt platform
(android.hardware.biometrics, tanpa AndroidX) dengan
fallback PIN/pola/sandi perangkat, mematikan juga wajib
autentikasi. Membuka "Aplikasi tersembunyi" dari Settings,
menu tekan lama, atau aksi gestur wajib autentikasi dengan
sesi 30 detik sejak selesai mengedit; dialog daftar ditutup
dan sesi digugurkan saat launcher ke background. Aplikasi
tersembunyi tetap tidak muncul di pencarian, dan selama
kunci nyala badge notifikasi paket yang punya ikon
tersembunyi tidak ditampilkan (termasuk badge gabungan
folder). Jumlah tersembunyi tidak ditampilkan di Settings
selama terkunci, dan ekspor/restore backup digerbang
autentikasi yang sama karena backup berisi daftar
tersembunyi. Bila perangkat tidak punya kunci layar/
biometrik, toggle ditolak jujur; bila kunci layar dihapus
sesudahnya, kunci dimatikan jujur supaya daftar tidak
terkunci selamanya. Pref hiddenLock ikut backup lewat
BACKUP_KEYS + whitelist Java + validate_backup Rust,
lengkap test di kedua sisi; backup lama tetap bisa
direstore. Izin baru USE_BIOMETRIC di manifest. Belum
diuji di HP.

v1.63: Tambahan T.1, profil performa sekali ketuk
(branch mora-launcher-fitur). Settings > Ekosistem Mora
punya tile Hemat/Seimbang/Performa: Hemat = Optimize
hemat + Network balanced, Seimbang = balanced +
balanced, Performa = performance + game. Root hanya
diminta saat tile diketuk dan konfirmasi disetujui;
Optimize diganti persis urutan WebUI/Action-nya
(base_profile, profile, hapus .auto_state, apply.sh),
Network hanya baris preset=/auto_mode= di config.conf
yang diubah (Mode Auto Pintar dimatikan sesudah
konfirmasi) lalu apply.sh menerapkan ulang tuning
jaringan. Nama profil whitelist tetap, modul
hilang/nonaktif dicek dan dilewati, hasil diverifikasi
dengan membaca ulang file, kegagalan sebagian
dilaporkan jujur, tile nonaktif selama proses dengan
timeout 90 detik, tanpa reboot. Profil dasar/manual
dan efektif otomatis ditampilkan terpisah. Tidak ada
preferensi baru, backup lama tetap bisa direstore.
Belum diuji di HP.

v1.64: patch audit v1.61-v1.62 (branch mora-launcher-fitur).
Autentikasi backup/restore digeser ke sesudah file dipilih,
sebelum backup ditulis/restore di-commit, karena picker SAF
membuat sesi 30 detik gugur di onPause sehingga gerbang
sebelum picker tidak melindungi file yang dipilih sesudahnya.
Gestur ikon lama ke aplikasi/shortcut yang kini tersembunyi
dan terkunci tidak lagi meluncurkan atau menampilkan nama
target, shortcut terpin aplikasi tersembunyi ikut
disembunyikan dari beranda, dan picker widget tidak lagi
menawarkan aplikasi tersembunyi. Jumlah aplikasi di Settings
dan jumlah anggota folder hanya menghitung yang terlihat
selama kunci nyala, supaya selisihnya tidak membocorkan
jumlah tersembunyi. Penolakan permanen izin kalender kini
diberi toast arahan mengaktifkan manual di pengaturan
sistem. Hasil warm-up ikon kini di-commit di main thread
dengan cek ulang generasi, dan warm-up reload lama berhenti
saat paket berubah, supaya ikon basi tidak masuk cache
sesudah dibuang. Tidak ada preferensi baru, backup lama
tetap bisa direstore. Belum diuji di HP.

v1.65: T.2 penanda aplikasi baru + App Bubbles ala Android 17
(branch mora-launcher-fitur). Aplikasi yang dipasang < 3 hari
(firstInstallTime) dan belum pernah dibuka lewat Mora diberi
titik aksen kecil di kiri-atas ikon drawer; titik hilang setelah
dibuka, toggle di Settings > App drawer, daftar seen ikut
backup. Tekan lama ikon > Bubble membuka aplikasi sebagai
jendela melayang freeform sistem lewat root KazeSU
(enable_freeform_support + am start --windowingMode 5,
diverifikasi dumpsys task mode=freeform) plus bubble overlay
di tepi layar: maks 5 (keenam menggantikan tertua), ketuk
bubble membuka lagi, seret ke X di bawah membuang bubble.
Jujur soal batas: launcher biasa tidak bisa menjalankan
aplikasi lain melayang dan LineageOS Android 16 tidak punya
App Bubbles sistem; bila ROM menolak freeform, aplikasi
terbuka fullscreen dan toast bilang apa adanya. Bubble butuh
izin tampil di atas aplikasi lain, diminta hanya saat pertama
dipakai. Toggle + izin + hentikan semua bubble di Settings >
Gestures. Preferensi baru newAppDot/newAppSeen/appBubbles ikut
backup Java + Rust, backup lama tetap bisa direstore. Belum
diuji di HP.

v1.66: T.3 hapus massal / pilih banyak (branch
mora-launcher-fitur). Tombol "Pilih banyak" di baris All apps
drawer masuk mode tandai: ketuk ikon drawer/saran untuk
menandai (ring aksen + centang), bar aksi di bawah drawer
berisi jumlah terpilih + Copot, Sembunyikan, Folder, dan
keluar; Back, tombol Selesai/✕, atau menutup drawer keluar
mode dan membersihkan pilihan. Copot meminta konfirmasi
ringkasan jumlah + nama, lalu ACTION_DELETE bergantian satu
per paket (aplikasi multi-ikon satu paket cukup sekali);
aplikasi sistem dan Mora sendiri dilewati dengan alasan,
hasil akhir dihitung dari paket yang benar-benar hilang.
Sembunyikan menambah semua terpilih ke daftar tersembunyi.
Folder menambah semua terpilih ke folder lama atau folder
baru (batas 64 folder / 256 isi tetap dijaga, tidak ada
penambahan sebagian diam-diam). Kunci desktop mengunci
ketiga aksi. Tidak ada preferensi baru, backup lama tetap
bisa direstore. Belum diuji di HP.

v1.67: T.4 gestur tepi layar (branch mora-launcher-fitur).
Geser ke dalam dari tepi kiri/kanan beranda, zona atas/
tengah/bawah, memicu aksi pilihan seperti gestur lain
(pencarian, drawer, notifikasi, Statistik, pengaturan,
tidur/kunci layar, aplikasi tersembunyi, tidak ada).
Toggle di Settings > Gestures, default mati; lebar zona
default 16dp bisa dipilih 12/16/20/24/32dp. Hanya di
beranda (drawer/Statistik/Settings/menu terbuka tidak
memicu). Arbitrase: swipe ke dalam dominan horizontal
>= 36dp memicu aksi dan membatalkan target sel; gerak
vertikal/keluar melepas ke gestur ikon/folder/halaman/
drawer; jari kedua dan CANCEL sistem membatalkan tanpa
aksi. Jujur soal batas: gestur back sistem bisa mengambil
alih sentuhan paling tepi sebelum launcher menerimanya;
lebarkan zona bila itu terjadi. Preferensi baru
edgeGestures/edgeZoneDp + 6 aksi tepi ikut backup Java +
Rust, backup lama tetap bisa direstore. Belum diuji di HP.

v1.68: T.5 wallpaper terjadwal (branch mora-launcher-fitur).
Pilih folder gambar lewat SAF (izin baca persisten, termasuk
subfolder maks 3 tingkat / 500 gambar) di Settings > General,
interval 1/3/6/12/24 jam (24 = harian, default). Tanpa
WorkManager dan tanpa service jalan terus: jatuh tempo hanya
dicek saat launcher masuk foreground (onResume), jadi ganti
terjadi saat layar/launcher dibuka sesudah interval lewat,
bukan tepat pada jamnya bila launcher tidak dibuka. Gambar
digilir urut nama (tidak mengulang yang sama berturut-turut),
di-decode downsample terkecil yang menutupi ukuran wallpaper
sistem (dibatasi sisi 4096 / 8 megapiksel, orientasi EXIF
dihormati) di background, lalu dipasang WallpaperManager
untuk layar utama + kunci dengan crop tengah. Tombol "Ganti
wallpaper sekarang" + status terakhir diganti; memilih folder
saat auto nyala langsung menerapkan gambar pertama. Warna
ambient mengikuti wallpaper baru. Folder kosong/izin hilang
gagal jujur lewat toast (manual) dan tidak diulang otomatis
lebih sering dari 10 menit. Preferensi baru wallpaperAuto/
wallpaperFolder/wallpaperIntervalH/wallpaperLastMs/
wallpaperLastUri ikut backup Java + Rust, backup lama tetap
bisa direstore; izin persisten SAF tidak ikut backup, jadi
sesudah restore di perangkat/instalasi lain folder mungkin
perlu dipilih ulang. Belum diuji di HP.

v1.69: perbaikan dari screenshot user (branch
mora-launcher-fitur). Tombol Pilih banyak tidak lagi tampil
permanen di drawer; masuk mode pilih banyak lewat tekan lama
suatu aplikasi > Pilih banyak (aplikasi itu langsung
tertandai). Indikator titik halaman persis di tengah layar
(spacer simetris selebar tombol +). Mengurangi halaman
kosong: tombol "Hapus halaman ini" di kartu halaman kosong
terakhir, atau tekan lama titik/tombol + halaman > Hapus
halaman terakhir (hanya bila kosong, minimal 2 halaman;
juga ada di Settings > Home screen). App Bubble: ikon anak
tidak menelan sentuhan, bubble diangkat ke lapisan overlay
teratas sesudah jendela freeform muncul supaya drag selalu
sampai, ambang drag 6dp + haptic + membesar saat diseret,
posisi dijepit layar, snap tepi beranimasi, seret ke X
tetap membuang bubble. Belum diuji di HP.

v1.70: perbaikan screenshot user: centang pilih banyak utuh di dalam sel, ketuk aplikasi lain saat mode pilih banyak hanya menandai (tidak meluncurkan) di grid/saran/pencarian drawer, dan tanda + halaman digambar garis supaya sejajar vertikal persis dengan titik halaman.

v1.71: App Bubble sedekat Bubble Apps Android 17 di batas Android 16: bubble tepi maks 5, ketuk ikon membuka panel freeform, ketuk ikon lagi meminimize panel (HOME + verifikasi dumpsys, ketuk lagi membuka lagi), handle overlay di atas panel untuk menyeret jendela sungguhan (am task resize + verifikasi bounds), seret bubble ke X membuang. Batas jujur: bukan fitur sistem Android 17, minimize ikut meminimize bubble lain yang terbuka.

v1.72: Animasi App Bubble ala Android 17: bubble morph membesar (overshoot) saat panel freeform buka, menyusut saat minimize, pop masuk bubble baru, tekan mengecil, snap tepi elastis, zona X membesar halus + tarikan magnetik dan bubble menyusut ke X saat dibuang, handle/menu fade-scale. Semua transform/alpha ViewPropertyAnimator vsync mengikuti 120Hz, tanpa alokasi per frame. Panel tetap jendela freeform nyata lewat root KazeSU; batas jujur tetap: bukan Bubble Apps sistem Android 17, minimize HOME ikut meminimize bubble lain.
Patch audit v1.71 (masuk v1.72): bubble dibuang ke X sebelum panel terbuka tidak memunculkan handle yatim (flag removed, callback launch/restore telat diabaikan), handle+menu sembunyi sendiri bila panel ditutup lewat Back/recents (cek task 1,5 dtk hanya selama handle tampil), menu cepat dijepit ke layar.
v1.73: Bubble bar atas ala video Android 17 (deretan ikon bubble + X + plus di pill atas saat panel terbuka, bubble tepi disembunyikan, ketuk ikon lain ganti panel, ketuk ikon aktif/X minimize, plus membuka launcher), panel default kartu besar membulat di bawah bar. Anti-lag pindah bubble/panel: selama seret tidak ada root/am task resize, yang bergerak handle + outline pratinjau di-coalesce per frame Choreographer, panel asli dipindah sekali saat lepas; drag bubble juga coalesce per frame, metrik layar di-cache, jarak kuadrat tanpa hypot. Launcher smooth 120fps sweet2: density di-cache (dpInternal tanpa getResources per panggilan), reflection setFrameRate di-cache. Patch audit v1.71 yang belum ter-push ikut ter-push di versi ini.

v1.74: Patch audit bubble bar: handle panel tidak lagi menutupi bubble bar atas (handle di dalam tepi atas panel saat bar tampil, ketuk ikon aktif minimize jalan), ganti panel lewat bar menyembunyikan handle aplikasi lama (tidak yatim), bar 5 bubble menyusut merata supaya tombol plus tidak terpotong keluar layar.

v1.75: Tumpukan bubble tepi jadi satu window overlay container berisi semua ikon + badge plus. Drag tumpukan menggerakkan satu window saja per frame vsync, jadi semua aplikasi mengikuti bersama real-time (sebelumnya hanya ikon yang diseret yang bergerak, yang lain baru menyusul saat snap) dan tanpa IPC WindowManager per bubble yang bikin lag; snap elastis, tarikan magnetik X, dan animasi berkumpul tetap, kini transform container/anak saja.
