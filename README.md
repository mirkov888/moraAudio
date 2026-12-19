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
  dock + tombol Apps, search bar Fennec di bawah dock
- Drawer dark-teal seperti screenshot: handle, search pill, baris saran
  4 ikon, "All apps" 4 kolom ikon besar tanpa label, fast scroll
- Gestur: geser atas drawer (dari mana pun), geser bawah dari area atas
  panel notifikasi, ketuk dua kali tidur (bila ROM mengizinkan),
  tekan lama menu; tombol Apps di tengah dock juga membuka drawer
- Pin/lepas beranda & dock, sembunyikan aplikasi, info/copot aplikasi
- Menu tekan lama beranda: kartu bawah dark-teal membulat, aktif setelah
  tekan lama ±0,65 detik di area kosong beranda
- Dot notifikasi (aktifkan akses listener di pengaturan)
- Pengaturan halaman penuh ala Lawnchair: Sweet2 Tweaks (preset optimal),
  General, Home screen, At a Glance, Dock, App drawer, Search bar,
  Folders, Gestures, Backup and restore, About
- Optimasi sweet2: mode layar 120Hz, cache ikon + muat ikon background,
  sel grid di-recycle, muat aplikasi async, tanpa blur, animasi pendek,
  hardware acceleration

Build: GitHub Actions (branch mora-launcher di repo moraAudio,
workflow CI yang sudah ada), `./gradlew assembleDebug` setara lokal.
