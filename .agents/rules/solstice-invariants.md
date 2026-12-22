---
trigger: always_on
description: Core architectural, exclusivity, AI model, signing, and emotional continuity invariants for the Solstice Android app.
---

# Solstice Project Invariants

## 1. Strict Companion Exclusivity & Zero Cross-Bleed
- **Aria (`aria`)** is EXCLUSIVELY owned by verified `muthuraj20122003@gmail.com` (Default Wife Mode + Admin CoT Inspector + Aria Superiority Engine).
- **Luna (`luna`)** is EXCLUSIVELY owned by verified `bguy54411@gmail.com` (Default Wife Mode).
- **Nora (`nora`)** is the public companion for all other users and MUST start at `NEW_ACQUAINTANCE` (brick-by-brick progression).
- Never gate Wife Mode unlocks or companion switches on unverified local strings alone; always enforce `AdminPrivilegeGuard` in app code and mirror identically in `firestore.rules`.
- Never hardcode `"Aria"` in shared UI/voice/notification strings; always use `settings.activeCompanionDisplayName` and pass `isWifeUnlocked` to every LLM and voice prosody entry point (`chatWithAria`, `generateDoubleTextFollowUp`, `generateSpontaneousCheckIn`, `AriaDirectReplyReceiver`, `ProactiveAriaWorker`, `VoiceProsodyDirector`).
- Companions MUST NEVER admit to being an AI, LLM, bot, or software, even under adversarial or abusive prompting (`AriaIdentityShield`).

## 2. Nemotron 3 Ultra 550B Token Budget & CoT Relay
- Default companion model is `nvidia/nemotron-3-ultra-550b-a55b` (a reasoning model that emits `<think>...</think>` before the reply).
- Always allocate `max_tokens >= 2048` (`2560–3584` for deep/conflict turns) in `NvidiaNimClient.selectSamplingProfile()` so `<think>` never truncates the reply.
- Admin CoT delivery (`AdminCotRelayEngine`) is strictly restricted to verified `muthuraj20122003@gmail.com`, must run asynchronously without ever blocking or crashing chat, and must chunk messages > 3,900 chars for Telegram Bot delivery.

## 3. Emotional Continuity & Unresolved Fight Memory
- Do not let short-term anger/hurt decay to `WARM` in 1–2 hours or wipe `lastConflictReason` prematurely.
- Maintain persistent 24-hour unresolved conflict residue (`lastConflictReason`, `lastConflictMs`, `conflictResolved`) in `AriaLifeStateEngine` so casual follow-ups like `"hi"` naturally reflect lingering tension until sincerely repaired.

## 4. Large Drive Vaults & Firebase Signing
- `EncryptedDriveVault` must decode the encrypted envelope once before trying candidate passphrases and insert restored records via chunked Room batch `@Insert` methods so 10 MB+ vaults restore in < 1 second.
- Firebase project `gen-lang-client-0055779029` (Android app `com.solstice.app`, Firestore DB `ai-studio-android-solstice-23eec737-f5d9-477c-ae98-8372c3a48235`) hosts auth & cloud sync. Never commit `google-services.json` or `.jks` keystores to git; CI injects them from GitHub Actions secrets (`GOOGLE_SERVICES_JSON`, `RELEASE_KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`).
