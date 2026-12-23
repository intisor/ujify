# Tazun — Design System (`DESIGN.md`)

Single source of truth for **Tazun** across Web (`tazun.intitech.dev`), Android (`.apk`), and Windows (`.exe`).

## 1. Brand Identity
- **Name:** Tazun (balance, clarity, intentional listening)
- **Tagline:** *Love the music. Guard the lyrics.*
- **SEO Positioning:** Real-time explicit lyric filter for Spotify, YouTube Music, and Apple Music.
- **Logo Motif (Signal Beam):**
  - Left incoming waveform (`#A9B6AD`): raw upcoming track
  - Center crisp white vertical beam (`#F1F6F2`): the lyric check
  - Right outgoing smooth emerald wave (`#6DE398`): clean music that plays
  - Container: rounded square (`rx=10` on `40×40`), deep forest fill (`#12271A`), hairline border (`#42694D`)
  - Canonical SVG: `figma make landing page 2/public/tazun-mark.svg` & `Alify.Spotify/wwwroot/tazun-mark.svg`
- **Sonic Logo:** `tazunzunzun.m4a` (4-hit rhythmic cadence on logo tap)

## 2. Color Palette (Dark Mode)

| Token | Hex | Usage |
|---|---|---|
| `--color-base` | `#0B0F0D` | Primary deep obsidian background |
| `--color-panel` | `#121714` | Elevated cards, modals, panels |
| `--color-line` | `#242E28` | Hairline 1px borders and dividers |
| `--color-ink` | `#F4F8F5` | Primary headings and body text |
| `--color-muted` | `#C2CEC6` | High-contrast secondary copy and captions |
| `--color-green` | `#1DB954` | Primary action accent & clean state |
| `--color-mint` | `#6DE398` | Highlights, links, active status badges |
| `--color-amber` | `#F59E0B` | Flagged/skipped badges & streak highlights |
| `--color-danger` | `#EF4444` | Critical lyric violation lines |

## 3. Typography
- **Display / Headings:** `Plus Jakarta Sans` (700–800 weight, tight tracking `-0.04em` to `-0.06em`)
- **Body / UI:** `Inter` (400–600 weight)
- **Mono / Labels / Stats:** `IBM Plex Mono` (500–600 weight, uppercase micro-labels `0.14em` tracking)

## 4. Surface Texture & Shape
- **Background Noise:** Subtle `tazun-grain.svg` film grain (`feColorMatrix` alpha `0.14`, offset `-0.04`) — adds analog depth without washing out `#0B0F0D` surfaces or hurting text readability.
- **Border Radius:** Crisp `3px` for buttons, inputs, and architectural panels; `10px`–`16px` for icon marks and mobile cards.
- **No AI Slop:** No neon rainbow gradients, cluttered shields, or synthetic stock graphics.

## 5. Platform Parity Rules
- **Web (`tazun.intitech.dev`):** Live real-music search (iTunes previews + LRCLIB lyrics + Cloudflare Workers AI), interactive 3D phone & vinyl deck, compact lyric checker.
- **Android (`Tazun.apk`):** Universal Mode (`MediaSession`) + Spotify integration, persistent release keystore for seamless in-place updates (`applicationId` stays `com.alify.spotify`).
- **Windows (`Tazun.exe`):** Self-contained single-file executable with embedded `wwwroot` dark-mode dashboard matching these exact tokens.
