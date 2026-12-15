---
name: scroll-craft-web
description: Koreografi animasi scroll web premium dengan performa tinggi tanpa scroll-jacking.
---
SKILL: scroll-craft-web
TRIGGERS: @scroll-craft, scroll-craft, animasi scroll, scroll animation, parallax, scrollytelling, sticky section

# Scroll-Craft Web Choreography
1. Zero Scroll-Jacking: jangan pernah membajak scroll native browser atau mengunci scrollbar. Gunakan `IntersectionObserver` dan pembacaan `scrollY` yang di-throttle lewat `requestAnimationFrame`.
2. Compositor-Only Motion: animasikan hanya `transform: translate3d(...)`, `scale`, dan `opacity`; jangan memicu reflow (`top`, `left`, `height`, `margin`) saat scroll.
3. Narrative Pacing: pakai sticky container + progress ratio `[0..1]` per seksi untuk transisi halus antar bab, dan pastikan layout mobile tetap responsif dengan fallback bersih saat `prefers-reduced-motion: reduce`.
