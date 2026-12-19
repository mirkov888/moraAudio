# Mora TapeCam

Kamera ala camcorder VHS / tape untuk Redmi Note 12 Pro 4G (sweet2).
Dibuat oleh Mora.

- Preview dengan overlay camcorder: REC berkedip, timestamp tanggal/jam,
  tape counter SP, indikator baterai asli, scanline + noise tape.
- Filter: VHS 1984, Hi8, Betacam, Mono CRT, Sepia Tape, Clean.
- Foto diproses filter tape (grain, scanline, chromatic shift, vignette,
  timestamp terbakar di foto) dan disimpan ke Pictures/MoraTapeCam.
- Video direkam ke Movies/MoraTapeCam (1080p bila HAL mendukung).
- Rocker zoom W/T, flip kamera, torch, tombol tracking glitch.

Build: GitHub Actions (workflow `tapecam.yml`, atau workflow repo tuan rumah
di branch `mora-tapecam`). APK hasil CI ada di artifact / release.
