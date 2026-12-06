# Lumina Pro Camera v4.0.0 (SAROTECH)

**Developer:** Prashant Latta (SAROTECH)
**Package:** `com.luminapro.cam`
**Target:** Moto G31 (Android 12, Helio G85 / Mali-G52) + Android 8.0–15.0 (Infinix Hot 11 2022, Redmi 12 5G safe)

## What's New in v4.0.0
1. **Dedicated In-App Gallery (`GalleryActivity`):** Fast 3-column grid, long-press for Share & EXIF Info, single-tap opens **Lumina Studio**.
2. **Post-Processing & DSLR Portrait Studio (`PhotoEditorActivity`):**
   - **GCam HDR+** (1-Tap Auto + Strength slider, shadow lift, highlight roll-off, micro-contrast)
   - **DSLR Portrait Bokeh on ANY photo:** Offline ML Kit AI Segmentation + Edge-to-Edge Guided Mask Refinement + Aperture (`f/1.4` to `f/8.0`) + 5 Bokeh Shapes (Creamy DSLR, Swirly Biotar, Hexagonal, Cinematic Flare, Soap Bubble) + Bokeh Light Balls + Depth Falloff + Invert Focus.
   - **Google Photos + Snapseed Controls:** Exposure, Contrast, Highlights, Shadows, Whites, Blacks, Warmth, Tint, Saturation, Vibrance, Ambiance, Pop/Structure, Vignette, Film Grain, Rotate, Tap-and-Hold Before/After, and Full-Res GPU Export.
3. **Moto G31 Fixed Video Engine (`MotoG31VideoRecorder` & `MotoG31VideoConfig`):**
   - 1080p/720p, 30/24fps, 10/16/22 Mbps bitrate, Camcorder/Mic/Mute audio, Hardware EIS, Exposure Lock, Live Grading toggle, monotonic A/V timestamp sync, and clean MediaMuxer finish.
4. **Auto-Lens Detection (`LensManager`):** Safely hides missing Ultra-Wide / Macro pills on dual-camera devices.

## GitHub Actions Cloud Build (No Android Studio Needed)
1. Unzip and upload all files to a GitHub repository.
2. Open the **Actions** tab -> **Build Lumina Pro APK** -> **Run workflow**.
3. Download `LuminaPro-v4.0.0-debug-apk` from Artifacts and install on your phone.
