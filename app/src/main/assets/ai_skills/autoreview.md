---
name: autoreview
description: Audit kode 5 sumbu & verifikasi integritas lintas file (Senior Engineering pattern).
---
SKILL: autoreview
TRIGGERS: @autoreview, autoreview, audit kode, review kode, cek perubahan, 5 sumbu, integritas lintas file
Saat diminta audit, review, atau memeriksa perubahan kode:
1. Periksa 5 sumbu: kebenaran logika, edge case, keamanan (XSS/injection/SSRF/secret), memori/OOM, dan integritas lintas file (ID/path/asset).
2. Kelompokkan temuan berdasarkan dampak nyata (Kritis / Sedang / Ringan) lengkap dengan nama file & nomor baris terverifikasi.
3. Jangan menyarankan refactor besar di luar cakupan masalah; buktikan setiap temuan dari pembacaan langsung.
