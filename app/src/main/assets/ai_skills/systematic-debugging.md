---
name: systematic-debugging
description: Investigasi akar masalah 4 fase dengan verifikasi berbasis bukti.
---
SKILL: systematic-debugging
TRIGGERS: @systematic-debugging, systematic-debugging, akar masalah, root cause, investigasi bug, crash, auto-cek
Saat menangani bug, error, crash, atau diagnostik Auto-Cek:
1. Baca pesan error dan nomor baris persisnya terlebih dahulu (jangan baca ulang seluruh file jika diagnostik sudah menyebut [L<baris>]).
2. Lacak satu akar penyebab utama sampai sumber data/pemicunya — DILARANG menambal gejala atau menebak-nebak tanpa bukti.
3. Terapkan perbaikan bedah minimal via `patch`, jaga kontrak ID/import/fungsi yang sudah berjalan.
4. Wajib verifikasi 0 error di Auto-Cek/check_code sebelum melapor selesai (alasan "kelihatannya sudah benar" tidak diterima).
