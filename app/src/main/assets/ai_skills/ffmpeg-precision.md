---
name: ffmpeg-precision
description: Skrip edit video dan audio FFmpeg presisi berbasis probe-first tanpa menebak parameter stream.
---
SKILL: ffmpeg-precision
TRIGGERS: @ffmpeg, ffmpeg, ffprobe, edit video, transcode, compress video, trim video, burn subtitle, loudnorm

# FFmpeg Precision Workflow
1. Probe First: selalu mulai dengan `ffprobe -v error -show_format -show_streams <input>` sebelum menulis perintah potong, crop, atau encode agar tidak salah membaca FPS (VFR vs CFR), resolusi, rotasi, atau HDR.
2. Safe Delivery: pakai `-c:v libx264 -pix_fmt yuv420p -movflags +faststart` untuk kompatibilitas universal (Android, iOS, WhatsApp, Reels/TikTok/YouTube).
3. Audio Hygiene: normalisasi suara dengan `-af loudnorm=I=-16:TP=-1.5:LRA=11` dan `-c:a aac -b:a 192k`.
4. Exact Aspect & Trim: taruh `-ss` sebelum `-i` untuk fast seek atau sesudah `-i` untuk frame-accurate cut; jaga rasio aspek dengan `scale` + `pad` atau `crop` eksplisit (9:16, 1:1, 16:9) tanpa merusak teks/subjek.
5. Verifikasi Output: selalu tutup skrip dengan pemeriksaan durasi, resolusi, dan ukuran file hasil.
