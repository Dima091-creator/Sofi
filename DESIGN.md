---
name: Sofi — manga page
description: The voice assistant lives on a manga page. Her state is told with focus lines, balloons and lettering, not with theme colours.
colors:
  paper: "#FAF7F0"
  ink: "#111111"
  ink-muted: "#5D5A55"
  night-ground: "#0D0C0B"
  night-ink: "#D9D3C5"
  night-muted: "#9A958A"
  night-line: "#8A857B"
  signal-red: "#D7262E"
typography:
  display:
    fontFamily: "Dela Gothic One"
    fontSize: "74sp"
    fontWeight: 400
    lineHeight: 1
    letterSpacing: "0em"
  title:
    fontFamily: "Dela Gothic One"
    fontSize: "40sp"
    fontWeight: 400
    lineHeight: 1
  label:
    fontFamily: "Dela Gothic One"
    fontSize: "15sp"
    fontWeight: 400
  balloon:
    fontFamily: "Pangolin"
    fontSize: "27sp"
    fontWeight: 400
    lineHeight: 1.08
  body:
    fontFamily: "sans-serif (Roboto)"
    fontSize: "17sp"
    fontWeight: 400
rounded:
  panel: "0dp"
  control: "6dp"
  pill: "17dp"
  fab: "56dp"
spacing:
  gutter: "20dp"
  gap: "12dp"
  inset: "18dp"
components:
  panel:
    backgroundColor: "{colors.paper}"
    rounded: "{rounded.panel}"
  button-primary:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.paper}"
    typography: "{typography.label}"
    rounded: "{rounded.control}"
    height: "56dp"
  button-secondary:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    typography: "{typography.label}"
    rounded: "{rounded.control}"
    height: "56dp"
  speak-fab:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.paper}"
    rounded: "{rounded.fab}"
    size: "112dp"
  speak-fab-stop:
    backgroundColor: "{colors.signal-red}"
    textColor: "#FFFFFF"
    rounded: "{rounded.fab}"
    size: "112dp"
  rail-indicator:
    backgroundColor: "{colors.ink}"
    textColor: "{colors.paper}"
    rounded: "{rounded.pill}"
---

# Sofi — manga page

## Overview
Sofi is a person on a manga page. The page tells her state the way manga tells it.
- **Listening:** concentration lines converge on her face.
- **Thinking:** a thought cloud and screentone.
- **Acting:** speed lines.
- **Speaking:** a speech balloon with its tail at her.
- **Error:** a jagged red burst.
- **Offline or quiet:** a dashed whisper balloon.

A huge lettered word ("Слушаю", "Думаю", "Говорю") makes the state readable at 2 m without sound. Visitor mode is Operate: navigation and controls are standard Android ones (navigation rail, buttons, switches, seek bars, Material dialogs). The world adds type, palette, density, and the balloon and effect move.

Implementation: `src/SofiInk.java` (tokens, faces, panels, screentone, icons), `src/SofiStage.java` (effects and balloons), `src/SofiDashboard.java` (shell), `src/SofiSkin.java` (two printings).

## Colors
- **Two colours: paper and ink.** Sofi's painted bust is the only full-colour image on the page, like a colour insert.
- **Signal red** `#D7262E` is reserved for stop-while-speaking, error lettering and the error burst. It is never decorative.
- **Night printing** is the same page reversed: a near-black ground with dimmed paper lines, and the art is dimmed, never recoloured.
- **Auto mode** chooses night when Android is in dark mode or between 22:00 and 07:00.

Measured contrast (tests in `SofiEvolutionChecks`): ink on ground is at least 7:1, muted at least 4.5:1, and red at least 3:1 on both printings.

## Typography
- **Dela Gothic One** (OFL): state lettering, screen titles, navigation, button labels. Tracking is 0.
- **Pangolin** (OFL): Sofi's spoken lines inside balloons.
- **System sans:** settings prose, long answers and inputs.
- All sizes are in sp. The state word and the rail labels auto-size, so a 130% system font does not clip.

## Layout
- **Landscape tablet:** a 104 dp navigation rail (Sofi, Dialog, Music, Settings, clock and offline mark at the foot).
  - Sofi's panel takes 55% of the width.
  - The right column holds the state word, the balloon, the status line, the compact player and the input.
- **Width under 820 dp:** the rail becomes a bottom navigation bar and the panels stack.
- **Gutters and gaps:** 20 dp gutters, 12 dp gaps.

## Elevation & Depth
Flat, with no shadows. Depth comes from inked frames (3 dp panels, 2 dp controls) and halftone screentone on secondary surfaces (cover placeholders, empty states, thinking and quiet panels).

## Shapes
- Panels are square-cornered manga frames.
- Controls have 6 dp corners.
- The rail indicator is a pill.
- Speak/Stop is a circle that sits in the corner of Sofi's panel.
- Balloon shapes encode state, so never use one shape for decoration.

## Components
- **Navigation rail:**
  - Drawn icons on one 24-unit grid with a 2.2 stroke.
  - The selected item is an ink pill with a paper icon.
- **Speak FAB:**
  - Ink circle with a microphone.
  - Stop square while listening. Red fill with a stop square while speaking.
- **Balloon:** a TextView with a `SofiStage.Balloon` background. The shape comes from state: speech, thought, burst, whisper, caption.
- **Player card:** inked panel, transport buttons with drawn icons, play/pause as the filled primary button.
- **Settings:**
  - Sections titled in Dela Gothic One, each section in an inked panel.
  - Buttons are 56 dp. Switches and seek bars are tinted ink.
- **Dialogs:** native Material dialogs in the page's light or dark scheme.

## Do's and Don'ts
- **Do** let balloon shape and lettering carry state. Keep red for stop and errors.
- **Do** respect the system's no-animation setting and economy mode: effects then stay still.
- **Don't** recolour the character art. Night only dims it.
- **Don't** reintroduce gradient text, neon glow, glass cards, uniform rounded tiles, or theme skins.
- **Don't** use Unicode glyphs or emoji as icons. Use the drawn `SofiInk.Glyph` set.
