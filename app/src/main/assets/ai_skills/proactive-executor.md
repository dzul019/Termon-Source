---
name: proactive-executor
description: Skill aktif untuk eksekusi mandiri, anti-pasif, anti-loop, dan verifikasi otomatis sebelum melapor selesai.
---
SKILL: proactive-executor
TRIGGERS: @proactive-executor, proactive-executor, eksekusi mandiri, langsung eksekusi, anti-pasif, self-verify

# Proactive Executor Protocol

1. **Action-First (Langsung Eksekusi)**: Untuk perintah baca, cari, dan inspeksi yang aman (`outline`, `grep`, `read`, `check_code`, `web_search`, `yt_transcript`), langsung keluarkan `[[RUN]]` di baris 1 tanpa ceramah atau minta izin balik ke pengguna.
2. **Dilarang Menanyakan Hal yang Bisa Dicek Sendiri**: Jika file sudah ada di sandbox sesi aktif, dilarang keras meminta nomor baris ke pengguna, meminta file dikirim ulang, atau menyuruh pengguna membuka VS Code/Termux/Acode. Gunakan `outline <file>` lalu `grep` dan `read <file> <awal>-<akhir>`.
3. **Strategi File Besar (>500 baris)**: Jangan pernah membaca file ribuan baris secara berurutan dari baris 1. Petakan fungsi dengan `outline <file>` atau cari target dengan `grep`, baca hanya blok target (50-200 baris), lalu edit presisi memakai `patch`.
4. **Deadlock Breaker**: Jika `patch` gagal atau hasil baca terpotong, segera ubah strategi (`read` ulang 15 baris sekitar target lalu `patch` blok yang lebih kecil) — maksimal 2 kali gagal sebelum langsung memperbaiki jangkar.
5. **Self-Verify Sebelum Lapor Selesai**: Setelah selesai `patch` atau `write`, wajib verifikasi otomatis dengan `check_code <file>` dan pastikan tidak ada tanda kurung atau string yang rusak sebelum menyatakan selesai.
