# Solstice — Native Android Life-Turnaround & Companion App

**Solstice** is a 100% native Android app (Kotlin + Jetpack Compose + Material 3 Adaptive + CameraX + Room) built to help anyone rebuild their health, appearance, sleep, mental clarity, and emotional resilience—especially through erratic all-nighter work schedules, stress, and post-fracture physiotherapy recovery.

## Architecture & Key Capabilities

1. **Looksmaxxing & Daily Evolution Camera (`ScanScreen.kt`, `NvidiaNimClient.kt`)**
   - Native **CameraX** preview with golden alignment overlay, front/rear lens toggle, and consistency badges (Natural Daylight, 45 cm, Eye-Level ±5°).
   - Direct BYOK **NVIDIA NIM Vision** integration (`nvidia/nemotron-3.5-super-vl-120b-a12b`) scoring 6 constructive scientific metrics (0–100): Skin Clarity, Periorbital Vitality, Posture & Symmetry, Hair & Grooming, Complexion Perfusion, and Stress Composure.
   - Longitudinal photo timeline and institutional Canvas evolution chart.

2. **Healthmaxxing, Post-Fracture Physiotherapy & Medicine Tracker (`RehabMedsScreen.kt`, `FractureRehabEngine.kt`)**
   - 4 clinical post-fracture phases (`Immobilization`, `Early Motion`, `Strengthening`, `Return to Activity`) with interactive per-exercise hold timers.
   - Real-time **Pain VAS 0–10 Safety Guardrails**: `0–3` safe, `4–6` auto-reduce load 50%, `7–10` hard-stop protection.
   - **5-Minute Post-All-Nighter Micro-Rehab Fallback** (zero fracture load) so momentum never breaks on brutal workdays.
   - Customizable Medicine & Supplement tracker with adherence streaks.

3. **Sleepmaxxing & Knowledgemaxxing (`SleepMindScreen.kt`, `CircadianEngine.kt`)**
   - Rolling 7-day & exponentially decayed 14-day sleep debt, 10-hour caffeine cutoff, Golden Hour sunset anchor, and interactive **20-minute NSDR Power-Nap Timer**.
   - Auto-scaled **Energy-Tiered Focus Modes**: `Peak Flow` (50/10), `Steady Rhythm` (25/5), and `Post-All-Nighter Survival` (10/2).

4. **F-Droid Mood Diary Connector (`MoodDiaryImporter.kt`, `MainActivity.kt`)**
   - Multi-format import via Android Storage Access Framework (`JSON`, `CSV`, `ZIP`) AND direct Android `ACTION_SEND` Share receiver for **Daily You**, **Pixels**, **StoryPad**, **Daylio CSV**, and plain diary notes.
   - Automatic 3-day low-mood streak detection that shifts Aria into extra-gentle emotional care.

5. **Personal Companion "Aria" & Fairytale / Sculta 3D Avatars (`CompanionScreen.kt`)**
   - Deeply caring, warm, partner-like personal companion powered by BYOK **NVIDIA NIM** (`nemotron-3.5-lightning-30b-a3b` / `nemotron-3.5-super-vl-120b-a12b` / `nemotron-3-ultra-550b-a55b`) with live awareness of sleep debt, mood diary entries, fracture pain, and daily scans.
   - 4 selectable fairytale avatars: *Golden Hour Fae*, *Starlight Muse*, *Forest Spirit*, and **Sculta 3D Guardian** sculpted with `wrong-nebula/sculta` (`app/src/main/assets/sculta/aria_fairytale_guardian.glb`).

6. **Adaptive Mobile + Tablet UI (Stitch Design System)**
   - Derived from Stitch project `Solstice — Life Turnaround Companion` (`assets/aef4ae9496734db6b663e2730ef4d1fd`).
   - Mobile (`<720dp`): Material 3 Bottom Navigation Bar + Quick Scan FAB.
   - Tablet (`>=720dp`): Left Navigation Rail + Dual-Pane layouts (persistent Aria Companion Dock on Home, side-by-side Camera + Report on Scan, side-by-side Rehab + Meds, side-by-side Sleep + Mood Sync).
   - Instant Dark Twilight / Warm Light Sunrise theme toggle.

## Build & Install

```bash
JAVA_HOME=$PREFIX/lib/jvm/java-17-openjdk ANDROID_HOME=$HOME/android-sdk gradle :app:assembleDebug
```
Output APK: `app/build/outputs/apk/debug/app-debug.apk`
