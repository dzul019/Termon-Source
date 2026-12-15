---
name: motion-html-canvas
description: Pembuatan motion graphics HTML5/CSS/Canvas/SVG interaktif 60-120fps yang mandiri dan siap live preview.
---
SKILL: motion-html-canvas
TRIGGERS: @motion-html, motion-html, motion graphics, animasi html, animasi canvas, kinetic typography, live preview animasi

# Motion Graphics HTML5 Craft
1. Self-Contained: buat 1 file HTML mandiri (HTML + CSS + JS/Canvas/SVG) yang langsung jalan offline tanpa CDN rusak atau asset eksternal hilang.
2. GPU-Only 120fps: animasikan hanya `transform` (`translate3d`, `scale`, `rotate`), `opacity`, atau Canvas 2D dengan `requestAnimationFrame` + delta-time (`dt`) agar mulus di layar 60Hz maupun 120Hz.
3. Kontrol Timeline: sertakan tombol Play/Pause, Restart, dan scrubber timeline ringan agar pengguna bisa menguji setiap adegan.
4. Tipografi & Kontras: gunakan hierarki tipografi tegas, easing kurva presisi (`cubic-bezier(0.22, 1, 0.36, 1)`), staging berurutan, dan hormati `prefers-reduced-motion`.
