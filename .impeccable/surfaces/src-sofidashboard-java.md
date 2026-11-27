---
version: 1
slug: "src-sofidashboard-java"
primary_target: "src/SofiDashboard.java"
related_targets: ["src/SofiUi.java","src/SofiPlayerCard.java","src/SofiAssistantSettings.java"]
---

# Sofi app shell (Android tablet, Operate)

Scope: every Sofi screen — home/voice, dialog, music, appearance, settings, voice check, mic sensitivity. Visitor mode: Operate. Audience and constraints: see PRODUCT.md (owner + family, 30 cm to 2 m, night by the bed, RU/UZ/EN).

## Direction contract
THESIS: Sofi lives on a manga page. Her state is told the way manga tells it: focus lines when she listens, a thought cloud when she thinks, a speech balloon when she speaks, a jagged burst on error, a dashed whisper balloon offline. Refuses the category default of a dark neon dashboard with glass cards and an orb.
OWN-WORLD: paper white #FAF7F0 and ink #111111 as the whole palette; Sofi's colour bust is the only full-colour image (a colour insert page); one red #D7262E reserved for stop/error. Halftone screentone for secondary panels. Panels have 3 dp ink borders with 10 dp white gutters. Dela Gothic One for state lettering and titles, Pangolin for balloon dialogue, system sans for settings and long answers. Night = inverted page (ink ground, dimmed paper lines).
STORY: from 2 m the owner sees what Sofi is doing from the balloon shape and huge lettering alone; at 30 cm they talk, read answers, control music, change settings with standard Android controls.
FIRST VIEWPORT: navigation rail at the left edge (Sofi, Dialog, Music, Settings). Left 58%: tall panel with Sofi bottom-anchored and the state effect drawn behind her. Right column: the balloon panel holding her current line, with its tail pointing at her face and the state word in huge lettering above it; under it a strip panel with now playing and controls. The primary action is a round 88 dp ink "Speak/Stop" button breaking the gutter at the bottom right of Sofi's panel.
FORM: manga page, position 1 of my grounded list (user picked IMPECCABLE’S PICK over the dealt ikat); seed:5162d057a24ef8fb
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
