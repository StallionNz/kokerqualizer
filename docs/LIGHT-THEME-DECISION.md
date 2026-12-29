# Light theme — decision prep (audit batch 4)

Status: **not implemented; needs Jacques's pick.** This file is the prep so
the pick is informed, not a shipped feature.

## Current state (measured 2026-12-29)

- 6 themes, all dark/OLED (`EqStore.themePalette`): AMOLED Neon, Pure OLED,
  Night Red, Studio Amber, Cyber Cyan, Pure Mono. Palette is 8 tokens
  (bg, card, elev, border, text, secondary, muted, accent) applied via
  mutable statics in `UiStyle`.
- 323 hardcoded `0xAARRGGBB` literals across `java/` (visualizers, knobs,
  pills, dialogs). Many are accent/glow colours that work on either
  background; text/surface literals are the ones that break on light.
- Platform theme parent is `Theme.Material.NoActionBar` (light) with a dark
  `windowBackground` override, so cold start is already handled.

## Options

1. **Add one light palette as theme 7 (recommended if wanted).**
   New `themePalette` case (bg `#F6F7F9`, card `#FFFFFF`, elev `#ECEFF4`,
   border `#CBD5E1`, text `#0F172A`, secondary/muted `#475569` for AA on
   white, accent darkened green `#15803D` — neon `#39FF14` fails contrast
   on white). Then audit the hardcoded literals: convert text/surface ones
   to `UiStyle` tokens, keep glow/visualizer colours. Effort: M (palette S,
   literal sweep + screenshot pass M). Risk: visualizer/knob canvases assume
   dark; they can stay dark panels inside a light shell (common pattern).
2. **Follow system day/night.** Same palette work plus `uiMode` handling
   (currently not in `configChanges`, so activities recreate — acceptable)
   and a settings choice (Dark / Light / System). Effort: M-L.
3. **Stay dark-only (status quo).** OLED/car-night positioning is coherent;
   README/screenshots already sell it. Cost: daylight readability and
   users who require light mode. Effort: zero.

## Recommendation

Option 1 if Jacques wants it, scoped as: palette + token sweep for
text/surfaces only + dark canvas panels retained + screenshot verification
on device before release. Do not half-ship by palette alone — the 323
literals guarantee unreadable spots (white text on white cards).
