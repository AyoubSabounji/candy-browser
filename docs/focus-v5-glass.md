# Focus v5 optical architecture

Technique references (no upstream shader copied):
- https://github.com/Kyant0/AndroidLiquidGlass — separate backdrop, lens, surface, sharp foreground; sampling margin.
- https://github.com/QWEA0/Liquid-Glass-Android — SDF bevel, dispersion and restrained specular.
- https://sitong-zhang.github.io/apple-liquid-glass-guide/docs/09-How-Liquid-Glass-Is-Implemented.html — alignment and effect order.
- https://developer.android.com/reference/android/view/PixelCopy — SurfaceView buffer sampling.
- https://github.com/TelegramMessenger/Telegram-Android — production glass design reference, not a dependency.

Gecko's separate surface cannot be sampled by a normal Compose layer. Keep the SurfaceView and presentation gate, subscribe to content and scroll signals, copy only the overlapping chrome rectangle with margin. One asynchronous request per glass view, max ~30 Hz, capped bitmap size, no idle animation. The shader maps actual texture to glass coordinates and refracts before tint, not labels. No page pixels written to storage.

Manual acceptance: open striped/text-rich webpage; scroll and fling; inspect edge distortion and alignment in both toolbar positions; press controls; change orientation, tab, incognito, background/foreground, toggle blur and power saver; test video/fullscreen and protected content; verify no stale page pixels. Use Perfetto/frame metrics for 90 Hz UI and compare v4 memory and battery. Surface-copy refresh is capped separately; animated content without scroll/presentation signals may not refresh continuously.
