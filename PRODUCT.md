# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users
- Primary: the owner (Uzbekistan; speaks Uzbek, Russian, English; Uzbek is the priority language). Uses Sofi on a Xiaomi Pad 6 (11", landscape, Android 14).
- Situations (all confirmed): tablet on a desk stand at 1–2 m; across the room like a smart speaker, glanced at while doing other things; held in hands for typing and tapping; at night by the bed.
- Secondary: family members and guests occasionally. Labels must be plain and self-explanatory, with no internal jargon.

## Product Purpose
Sofi is a personal voice assistant. The owner speaks a command or question; Sofi acts on the device (timers, alarms, volume, flashlight, apps, navigation), controls Yandex Music, remembers facts and notes, and answers via a cloud model (Groq/Gemini) with a local offline fallback. Success means the command works on the first try, the result is verified, and the owner can see from a distance what Sofi is doing.

## Positioning
A personal, three-language (UZ/RU/EN) assistant with a character, Sofi. It only reports success after the action is verified. It works offline for local commands and asks before dangerous actions.

## Operating Context
- Voice first: the wake word «Софи», tap-to-talk, barge-in (stop speaking), and confirmations by "yes/no" (ha/yo'q, да/нет).
- Text input is secondary.
- The live state (listening / thinking / acting / speaking / error / offline) must read at 2 m and without sound.
- Music plays in Yandex Music; Sofi shows and controls the MediaSession.
- Night use by the bed: the screen must not dazzle.

## Capabilities and Constraints
- Screens and functions that must stay:
  - home and voice;
  - dialog with history and new-chat;
  - music (player, controls, like);
  - timers, alarms and reminders through the agent;
  - memory and notes;
  - confirmations;
  - stop speaking;
  - settings (speech, microphone sensitivity, voice check, TTS, cloud AI keys, Yandex access, dialog, device, appearance, diagnostics);
  - voice check;
  - personal dictionary;
  - night volume.
- Built by patching a decompiled APK: views are created in Java code (no XML layouts), no new libraries without the owner's permission. Rendering is via Android Views and Canvas.
- Must stay smooth on the Xiaomi Pad 6 and must not crash on old Android 11 devices. Animations are bounded and switch off in economy mode.
- State comes from `SofiEvents` (IDLE, LISTENING, THINKING, ACTING, SPEAKING, ERROR + emotion, online) and from `MainActivity.setPhase` via `SofiDashboard.phase`.

## Brand Commitments
- Name: **Sofi** (spoken «Софи»).
- The Sofi character (anime-style girl with headphones and a violet jacket, asset `src/mascot/sofi.webp`, 675×900 transparent bust) is **mandatory**; its presentation can change. There is only this one art asset. Emotions are currently drawn as eye and mouth overlays.
- Voice: friendly, short, honest; never claims success without proof.

## Evidence on Hand
- Owner concept sketches (AI-generated mood boards): `C:\Users\Dilmurod\Downloads\photo_1..14_2026-11-25_07-12-44.jpg`. These are mood evidence, not an approved spec.
- No other character art, emotion art or photography exists. Do not fabricate additional character poses as if they existed.

## Product Principles
1. Presence over panels: Sofi is a someone in the room, not a dashboard.
2. State is truth: what the screen shows equals what Sofi is actually doing.
3. Voice first, touch second, text third.
4. Honest results: verified, partial, needs confirmation, failed.
5. Works for a glance at 2 m, for a hand at 30 cm, and in the dark.

## Accessibility & Inclusion
Large touch targets (≥56 dp for primary actions), high contrast in bright light, a dim night mode, state never conveyed by color alone, and RU/UZ/EN labels.
