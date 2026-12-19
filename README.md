# Mora TapeCam

Kamera ala camcorder VHS / tape untuk Redmi Note 12 Pro 4G (sweet2).
Dibuat oleh Mora.

- Preview dengan overlay camcorder: REC berkedip, timestamp tanggal/jam,
  tape counter SP, indikator baterai asli, scanline + noise tape.
- Filter: VHS 1984, Hi8, Betacam, Mono CRT, Sepia Tape, Clean.
- Foto diproses filter tape (grain, scanline, chromatic shift, vignette,
  timestamp terbakar di foto) dan disimpan ke Pictures/MoraTapeCam.
- Video (maks 720p): setelah STOP, efek tape + REC + counter + timestamp
  DIBAKAR ke file video lewat transcode MediaCodec + OpenGL ES shader
  (filter warna, scanline, grain bergerak, chromatic shift, vignette,
  tracking glitch sesekali), audio AAC disalin apa adanya. Status
  "Memproses tape..." tampil selama proses; kalau transcode gagal, video
  asli bersih tetap disimpan. Filter + DATE terkunci saat REC dimulai.
  Clean + DATE off disimpan langsung tanpa proses. Hasil di
  Movies/MoraTapeCam.
- Rocker zoom W/T, flip kamera, torch, tombol tracking glitch.

Build: GitHub Actions (workflow repo tuan rumah di branch `mora-tapecam`).
APK hasil CI ada di artifact.
