SKILL: concise-ui-craft
TRIGGERS: @concise-ui-craft, concise-ui-craft, concise code, clean ui, scroll motion, native-first, micro-motion

# Concise Code, Clean UI & Scroll Motion

## 1. Minimal Native-First Code
- Solve the exact task with the fewest lines of clean, readable code.
- Prefer built-in platform, browser, or standard-library primitives (e.g., native `<input type="date">`, native `<dialog>`, standard collection helpers) over custom 50-line reimplementations.
- Never add speculative abstractions, unused options, or wrapper layers unless requested.

## 2. Intentional & Clean UI
- Avoid generic purple/indigo neon gradients, clichéd hero buzzwords, and emoji clutter.
- Use a strict 4-step typography scale, consistent border radii, and high-contrast adaptive Light/Dark palettes.
- Every interactive control must provide clear tactile feedback (ripple, press scale, or hover state) and clear hierarchy.

## 3. Smooth Scroll & Micro-Motion (Scroll-Craft)
- For web/HTML artifacts, use subtle CSS transitions and `IntersectionObserver` reveals (160ms-280ms `cubic-bezier(0.22, 1, 0.36, 1)`) instead of heavy JS animation loops.
- Always respect `prefers-reduced-motion: reduce`.
