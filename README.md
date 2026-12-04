# KOKORO 心 — a dual-screen launcher for the AYN Thor

Kokoro (Japanese for "heart") is a frontend in the Flat Y2K style from the THOR-404 mockups: flat colour fields, thick outlines, hard drop shadows and chamfered corners. It uses both of the Thor's screens. The menu goes on one screen and a "showcase" with art, stats and big type goes on the other.

Kotlin + Jetpack Compose, single module, no third-party libraries.

---

## Install with Obtainium (recommended)

1. Install [Obtainium](https://github.com/ImranR98/Obtainium) on the Thor.
2. **Add app** → paste this repo's GitHub URL → **Add**.
3. Obtainium installs the latest release. When a new version is tagged, it shows up as an update.

Every push to `main` is built by GitHub Actions and published to **Releases** as `v0.2.0-b<build>`. The **Actions** tab shows whether a build compiled.

## Build & install (Android Studio)

1. Install **Android Studio** (Ladybug or newer) on your Mac.
2. **File → Open…** and pick this `Kokoro` folder. Let Gradle sync. The first sync downloads the Android SDK pieces and takes a few minutes.
3. On the Thor: **Settings → About → tap Build number 7×**. Then go to **Developer options → USB debugging: on**.
4. Plug the Thor in, pick it in the device dropdown and press **Run ▶**.
   *Or:* **Build → Build App Bundle(s)/APK(s) → Build APK(s)** and copy `app/build/outputs/apk/debug/app-debug.apk` to the Thor.

### First launch
- Press **A** on the "File access needed" panel and switch on **All files access**. The launcher needs this to read ROM folders and music anywhere on internal storage or an SD card.
- To make it your home screen: **START → Settings → Set as home screen**.

---

## Folders

```
/storage/emulated/0/ROMs/          ← or ROMs on an SD card (Settings → ROM folder cycles what it finds)
├── snes/        Super Mario World (USA).sfc
├── gba/
├── psx/         game.m3u  (+ the .cue/.chd it lists are hidden automatically)
├── nds/
└── …            same folder names as ES-DE / Cocoon: nes, snes, n64, gb, gbc, gba, nds, n3ds,
                 gc, wii, switch, psx, ps2, psp, genesis, segacd, sega32x, mastersystem, gamegear,
                 saturn, dreamcast, pcengine, neogeo, ngp, arcade, atari2600, atari7800, lynx,
                 wonderswan, virtualboy
```

**Box art and screenshots:** any of these work. File names must match the ROM name.
- `ROMs/snes/media/covers/<rom>.png`, also `media/boxart`, `media/box2dfront`, `images/`
- `ROMs/snes/media/screenshots/<rom>.png`, also `media/snaps`
- ES-DE scrapes: `ES-DE/downloaded_media/snes/covers|screenshots/`

**Music:** `Kokoro/music/` or `Music/` on internal storage.

---

## Controls

| Button | Everywhere |
|---|---|
| D-pad / left stick | Move |
| A | Open / play |
| B | Back |
| X | Search (home) · Game options (game list) · Delete (keyboard) |
| Y | Apps (home) · Favourite (game list) · Space (keyboard) |
| L1 / R1 | Page up / down |
| START | Quick menu |
| SELECT | Swap which screen gets the menu |

Touch works on both screens: tap to select, tap again to open.

If your face buttons are in Nintendo layout, change **Settings → Button layout**.

---

## Emulators

Each system has a default and you can change it per system (**Settings → Emulators**, or **X → Emulator** on any game).

| Profile | Package(s) | How the ROM is passed |
|---|---|---|
| RetroArch | `com.retroarch.aarch64`, `com.retroarch` | `ROM` path + `LIBRETRO` core + `CONFIGFILE` |
| DuckStation | `com.github.stenzek.duckstation` | `bootPath` (content URI) |
| NetherSX2 | `xyz.aethersx2.android` | `bootPath` (content URI) |
| PPSSPP | `org.ppsspp.ppsspp(gold)` | ACTION_VIEW |
| Dolphin | `org.dolphinemu.dolphinemu` | `AutoStartFile` |
| melonDS | `me.magnum.melonds` | `uri` |
| DraStic | `com.dsemu.drastic` | `GAMEPATH` |
| Azahar / Lime3DS | `org.azahar_emu.azahar`, `io.github.lime3ds.android` | ACTION_VIEW |
| Flycast | `com.flycast.emulator` | ACTION_VIEW |
| Eden | `dev.eden.eden_emulator` | ACTION_VIEW |
| M64Plus FZ | `org.mupen64plusae.v3.fzurita` | ACTION_VIEW |

RetroArch cores must be downloaded inside RetroArch first (Online Updater → Core Downloader). The core names Kokoro expects are listed in `Systems.kt` (e.g. `snes9x`, `mgba`, `genesis_plus_gx`).

To add or fix an emulator, edit `Emulators.kt` (the profile) and `Systems.kt` (which systems can use it).

---

## What's new in 0.7.6
- **Treat-as-game apps launch like games** from anywhere (Apps, Home, dock, folders): loading screen, play time and Now Playing.
- **One menu for all images**:
  - X on an app → ICON & FULL IMAGE… (or ART & IMAGES… for apps treated as games).
  - It holds the app icon, full image, a SHOW FULL IMAGE on/off switch, and whether the icon sits on top of the image.
  - For game-apps it also has every game slot: box art, grid icon, hero, logo, screenshot, GIF, video and jingle.
- **Game-apps look like games everywhere**: the top screen shows the full game showcase (box art, GIF corner, stats, video panel, hero wallpaper, jingle), and Apps, Home, the dock and folders use their game art. X opens the game menu, and APP OPTIONS… there leads to the app menu.
- **KOKOMANAGER (0.8)**: KOKORO's replacement for the AYN menu. Press the AYN button and it opens over the bottom screen, above any game.
  - **POWER**: performance mode (Standard / Performance / High), fan (Off / Quiet / Smart / Sport / Custom), custom fan speed, direct power, clean memory, and a per-game profile.
  - **SCREEN**: bottom screen off, brightness, volume, stick lights, controller style (Xbox / Odin / off).
  - **QUICK**: Wi-Fi, Bluetooth, airplane mode, Do Not Disturb, screenshot of the top screen, which menu the AYN button opens.
  - **APPS**: ClusterTune (left/right switches profiles, A opens it), Proton VPN (A quick-connects or disconnects, shows when the VPN is up), Blip, Bifrost, system settings and KOKORO settings. Apps open on the top screen.
  - **Stick lights + Bifrost**: with Bifrost installed, STICK LIGHTS cycles through your saved Bifrost presets (or hands the lights back to Bifrost). In Bifrost, turn on *Allow third-party LED control* and *Let apps start presets and reactive modes*. Game profiles remember the preset too.
  - Live stats: battery, CPU and GPU temperature, RAM, clock and what's playing.
  - **Per-game profiles**: save a performance + fan setting for a game; KOKORO switches to it when the game starts and puts things back when you return.
  - Long-press the AYN button to turn the bottom screen off; press it again to turn it back on.
  - Uses the Thor's built-in root helper (PServerBinder), so no root, Shizuku or PC is needed. While KOKOMANAGER is on, AYN's stock menu is paused; turn **KOKOMANAGER** off in Settings → SYSTEM to bring it back (it also comes back after a reboot if KOKORO is uninstalled).
- **KOKOMANAGER 0.8.3**: each tab has rows for things you adjust and tall quick buttons for on/off and one-press actions. Stats now show battery, CPU, GPU (load, clock, temp), power draw in watts and RAM. POWER SEPARATION is the Thor's direct-power toggle. SCREENSHOT (QUICK tab) picks top, bottom or both screens with left/right; both saves one image with the top screen above the bottom. AYN's own menu no longer pops up on top: while KOKOMANAGER is on, AYN's menu app is switched off (Settings → SYSTEM → KOKOMANAGER brings it back; do that before uninstalling KOKORO).
- **VOID.EXE theme (0.8.2)**: HEART.EXE inverted, black and white like WITCHING HOUR. Settings tabs now sit closer together and always show their whole name.
- **More emulators (0.8.1)**: KOKORO now finds emulators by their app name too, so forks work without knowing their package. New: ARMSX3 and RPCSX (PS3), Azahar Plus and Citra (3DS), ARMSX2 (PS2), Cemu (Wii U), Eden Duo and Nyushu (Switch), Droid Deck (Steam / PC), GBA Duo (GBA/GB/GBC), hakuX (Xbox), PPSSPP Duo (PSP), PokeDaisy (Pokemon games and ROM hacks), Xendroid+ (Xbox 360). New systems: PS3 (`ps3`), Wii U (`wiiu`), Xbox (`xbox`), Xbox 360 (`xbox360`), Steam/PC (`steam`), and a POKEMON & ROM HACKS shelf (`pokemon` or `romhacks` folder) that opens in PokeDaisy. Each system defaults to the first of its emulators that's installed; change it per system in Settings → GAMES → EMULATORS. If an emulator won't take a file directly, KOKORO opens it so you can pick the game there.
- **ICON LOOK**: Settings → LOOK → ICON LOOK: STAMP turns app icons into one-colour marks in the theme's ink (threshold, then a lighter-colour blend so the dark parts drop out). ICON THRESHOLD sets the cut-off. Each app's ICON & FULL IMAGE menu has an ICON LOOK row: AUTO, NORMAL, STAMP or STAMP INVERTED (for dark logos on light squares).
- **Edge swipe for notifications**: swipe in from the right edge of either screen, over any app, to open notifications (Settings → SYSTEM → EDGE SWIPE: KOKORO only, everywhere but games, or everywhere).
- **0.7.7 stability**:
  - Black box: crashes are written to `Kokoro/crash-log.txt`, and any UI freeze over 4 seconds is written to `Kokoro/freeze-log.txt` (what it was stuck on, plus memory use).
  - GIFs decode at tile size and only redraw when their frame changes, so they use far less memory and battery.
  - The KOKOBOARD shortcut stops watching controller buttons while a game runs, so games get input directly.
  - The first boot screen runs 1.5x longer.
- **Scraping uses your names**: iiDB and libretro art searches try a renamed game's new name first, then its file name. Renaming a game also lets the automatic scraper try it again.
- **MUSIC settings tab**:
  - LAUNCHER MUSIC on/off.
  - MUSIC FOLDER: pick any folder in the file manager, or go back to the default.
  - SHUFFLE, MUSIC VOLUME, MUSIC DURING GAMES (pause or keep playing), RESCAN MUSIC, and OPEN MUSIC PLAYER.
- **ROM FOLDER opens the file manager** too (press A); left/right still cycles through the folders KOKORO found.
- **Renamed games keep their name everywhere**: the loading screen, Now Playing, LAST SESSION / CONTINUE and the welcome-back message all use your name. Renaming an app you treat as a game renames the game too.
- **Pin games to Home**: X on any game (in a folder, system list or collection) → ADD TO HOME. The game's icon art fills the tile, and the top screen shows its full showcase.

## What's new in 0.7.5
- **ART FROM FILES** (X on any game, including Android games): one menu with every art slot (box art, grid icon, hero background, logo, screenshot, GIF, gameplay video, jingle). A picks a file and X removes it. These are the same slots iiDB fills, so Android games can have the full set without iiDB.
- **Full images for apps**: X on any app → FULL IMAGE FROM FILE. The picture fills the whole tile in Apps, on Home, in the dock and in folders, and the app showcase, instead of the small icon. Android games use it as their cover and background until they have real art. RESET ICON & IMAGE undoes it.
- **Notifications drawer**: swipe in from the right edge of the bottom screen (or tap the bell) to open it, and drag it back to the right to close it. Swipe any notification sideways to clear it.
- **Tile art is clipped to the tile shape**: custom art on Home tiles, apps and folders sits inside the tile's own shape (chamfer, rounded, circle, squircle or hexagon) with an even bevel, instead of spilling out as a rectangle. GIFs are clipped the same way.
- **Even bevels**: pictures inside panels now follow the exact shape of the black border, with a slightly thicker, even gap all the way round (the big showcase art, game covers, the video panel, art-grid tiles, and custom tile art).

## What's new in 0.7.4
- **LOW RAM MODE** (Settings → GAMES): for heavy games.
  - When a game starts, KOKORO drops its cached art, iiDB thumbnails, players and sounds, stops all background motion, and keeps the bottom screen MINIMAL or OFF.
  - It also hands memory back whenever Android says it's running low.
- **NOW PLAYING SCREEN**: FULL (GIF and wallpaper), MINIMAL (near-black text, nothing moving) or OFF (pure black, so AMOLED pixels are off; tap twice to return).
- **Double-tap START** opens KOKORO's settings from anywhere.
- **ALWAYS LITE**: run KOKORO light all the time, with a smaller art cache and no video previews, GIFs, wallpaper or background motion.

## What's new in 0.7.3
- **Settings in tabs**: LOOK, GAMES, ART, CONTROLS, KOKOBOARD and SYSTEM. Flip between them with L2/R2, a sideways swipe, or by tapping a tab.
- **TREAT AS A GAME**: X on any app → TREAT AS A GAME. It moves into an ANDROID GAMES system folder and gets everything a game gets:
  - play time, Recent and Most Played, badges;
  - favorites, folders and smart folders, renaming;
  - iiDB art (box art, icon, hero, logo, GIFs, video, jingles) plus covers, screenshots and GIFs from files;
  - the launch animation and Now Playing.
  Its art is stored in Kokoro/android. To undo, X on the app → TREAT AS AN APP.

## What's new in 0.7.2
- **Rename anything**: games (X → RENAME), apps (X → RENAME, also changes them on Home and the dock), and every home tile, folder and system folder (X on the tile → RENAME). Leave the name empty to go back to the original. Renamed games search iiDB (and libretro) by your new name first, then by the file name.
- **WITCHING HOUR**: a black and orange Halloween theme. It's dark mode, with pumpkin-orange accents and bone-white text.

## What's new in 0.7.1
- **Trackpad cursors** (Settings → CURSOR): ARROW, HEART, KUNAI, KATANA, SPADE, SHURIKEN, all in your theme colors. CURSOR FROM FILE lets you use your own image. Each cursor clicks at its tip.
- **Art roles**: box art is the big cover, the **icon** is what grid tiles show, the **hero** is the full-screen background, plus logos, screenshots, videos, GIFs and jingles. Auto-scrape now fetches icons and heroes too, and an icon is never used as the cover.
- **Art picker**: the triggers (L2/R2) switch between box art, icon, hero, logo, video and the rest; L1/R1 page through the grid.
- **Folder art grid**: system folders, collections and your own folders can show a grid of full-bleed icon art in your tile shape, with nothing on top. Set it everywhere with Settings → FOLDER VIEW, or per folder with X on its home tile → VIEW.
- **Minimal text entry**: naming folders and tiles no longer opens Android's dialog. A slim KOKORO-themed bar on the showcase shows what you're typing, and KOKOBOARD docks on the menu screen. START or DONE confirms; B deletes, or cancels when the box is empty. KOKOBOARD also never opens Android's full-screen text page in other apps.
- **KOKOBOARD clipboard**: a CLIPBOARD tab with SELECT ALL / COPY / CUT / PASTE and your last 15 copies. Tap one to paste it. L2 cycles ABC → ?123 → CLIPBOARD. The history stays in memory only and is never saved to storage.
- **KOKOBOARD shortcut**: L3 + R3 (configurable) pops the trackpad open from anywhere, sends an open keyboard to the other screen, or closes the trackpad. Needs TRACKPAD CLICKS on.
- **KOKORO's Search uses KOKOBOARD**: same keys and look, built into the page. The d-pad picks keys, A types, X is space, Y is shift, B deletes, L1 switches to symbols, R1 or RESULTS jumps to the matches, and UP from the top row goes to the results.
- **New themes**: GREENSCREEN (green) and SOFTSERVE (creme).

## What's new in 0.7
- **KOKOBOARD**: KOKORO's own keyboard for every app, themed with your KOKORO palette.
  - It always opens on the bottom screen. TO TOP SCREEN / TO BOTTOM SCREEN moves it (SELECT on a controller).
  - Layouts: ABC, ?123 and a second symbols page. Shift: tap once for one capital, tap again for caps lock. DEL repeats while held, and there are cursor arrows. The enter key shows the app's action (SEARCH, SEND, GO...).
  - Controller: the d-pad picks a key, A types, B deletes, X is space, Y is shift, L1/R1 move the cursor, START is enter, L2 switches to symbols, and R2 opens the trackpad.
  - **Trackpad mode**: one finger moves a cursor on the other screen, a quick tap clicks, and two fingers scroll. There are CLICK / HOLD / BACK buttons too.
  - You can also open the trackpad from the START menu without a text box.
  - Setup: Settings → KOKOBOARD → A walks you through it (turn it on, pick it, allow display over apps). Turn on TRACKPAD CLICKS for clicking.
- **Smoother swiping**: pages follow your finger, flip as soon as you've dragged far enough, and a quick flick flips them. On the top screen, swipes step through items as you drag.

## What's new in 0.6
- **Finger navigation**:
  - On the bottom screen, swipe left or up for the next page, right or down for the previous one, and in from the left edge to go back.
  - On the top screen, swipe up from the bottom edge to reach the dock.
- **Folders**:
  - START → NEW FOLDER. Then on any game or app, press X → FOLDERS… to add or remove it. Games and apps can be mixed.
  - **Smart folders** (START → NEW SMART FOLDER) fill themselves. Pick a system, what to collect (favorites, played, never played, played in the last 2 weeks) and a sort order, and optionally require a word in the name.
- **Custom tiles**:
  - Press X on any home tile, including emulator/system folders and collections, to open its options.
  - You can set full-panel art from a file (GIFs animate), switch the title and icon off, pick a different icon, rename it, or reset it.
- **GIFs**:
  - Frameless animated art hangs off the bottom-right corner of the cover on the top screen, and fills the Now Playing screen.
  - Sources are iiDB's animated art or your own file (X → GIF FROM FILE). Files are stored in `<system>/media/gifs`.
- **Game wallpaper**: the highlighted game's art fills the top screen behind everything at 30% (Settings → GAME WALLPAPER).
- **Jingles**: game theme tunes from iiDB (or your own files in `<system>/media/jingles`) play on highlight, on launch, both, or never (Settings → GAME JINGLES). The launcher music ducks while one plays.
- **iiDB matching rebuilt**:
  - KOKORO now searches iiDB by the game's name and prefers the hit on the right platform, falling back to the resolver.
  - It pulls box art, screenshots, logos, videos, animated art and jingles.
  - Every request is logged to `Kokoro/iidb-log.txt`, so if a game still won't match, that file says why.

## What's new in 0.5
- **Blueprint consoles**: every system folder gets a line drawing of its hardware family (handheld, clamshell, cartridge, disc, tower, hybrid, arcade, headset). They're faint on the tile and large behind the showcase, tinted to your theme.
- **Dock**: 5 app slots along the bottom of the top screen.
  - Add an app with X on it → ADD TO DOCK (works from Apps or Home).
  - Tap to open. R2 puts the cursor on the dock: left/right to choose, A to open, L1/R1 to reorder, B to leave.
- **Quickstep is gone for good**:
  - The bottom screen is now registered in the only way Android accepts for a second-screen home. The old setup made Android silently fall back to Quickstep.
  - The home button on either screen takes you to the first page of KOKORO's home grid, closing any menus.
  - If KOKORO isn't your default home app, it asks once with Android's one-tap dialog.
- **Notifications, KOKORO style**:
  - Grant access once (Settings → NOTIFICATIONS).
  - Every app's notifications then show up as:
    - a bell with a count in the status bar;
    - a notification centre, opened by pulling down on the status bar, tapping the bell, or from the START menu (A opens, X clears one, Y clears all);
    - pop-up banners on the top screen (can be turned off);
    - count badges on app tiles and the dock.
- **Choose your art (iiDB)**: on any game, press X → CHOOSE ART & VIDEO.
  - You can browse every cover, screenshot, hero, logo and video iiDB has, grouped by type (L1/R1 switches type).
  - The top screen previews your selection large.
  - A uses it in its natural slot, and Y uses any image as the cover.
- **No more banner covers**:
  - Auto-scraping now prefers plain box art over iiSU's bordered `iisu_boxart`.
  - Settings → REDO COVERS (NO BANNERS) replaces the covers you already have in one pass.
- **Covers fill their frame** (cropped to fit instead of letterboxed).
- **Gameplay video**:
  - The bottom-right panel of the game showcase is bigger, and plays a muted, looping clip when one exists.
  - It looks for clips in `<system>/media/videos/<rom>.mp4`, ES-DE's `downloaded_media/<system>/videos`, or ones downloaded from iiDB.
  - Without a clip, it shows the screenshot.
- **Icons per page**: Settings → ICONS PER PAGE, from 3×2 (6) up to 6×4 (24) for Home and Apps.
- **Tile shapes**: Soft Chamfer, Rounded, Circle, Squircle, Hexagon, or Random (each tile keeps its own shape). Settings → TILE SHAPE.
- **Page turning with the d-pad and sticks**: go past the end of a row to reach the next page; go past the start to return. L1/R1 still work.
- **Settings → SYSTEM SETTINGS** opens the real Android settings.
- **Smoother feel**:
  - Tiles lift with a spring and colours ease between states.
  - Pages slide when you turn them, and folders zoom in and out when you open or leave them.
  - A haptic tick on every move (Settings → HAPTICS).
  - Faster stick repeat.
  - The showcase no longer recomposes every frame.
- **Faster in and out**: LAUNCH SPEED (0.6s, 1s or 1.5s; default 1s), a shorter boot, and the option to turn the boot animation off.
- **Your setup survives updates**:
  - Settings, favourites, stats, sorting, pins, hidden items and your iiDB key back up to `Kokoro/kokoro-backup.json`.
  - That backup is restored automatically after a reinstall.
  - Custom app icons now live in `Kokoro/icons`.
  - Art is stored next to your ROMs, so it was never lost.
- **Auto art**: after a scan, new games get their art fetched quietly in the background. Misses are remembered in `Kokoro/scrape-misses.txt` so they aren't retried.

## What's new in 0.4

- **The bottom screen belongs to KOKORO.** It now runs a real activity on the second display, registered as that display's home (SECONDARY_HOME). With KOKORO set as the default home app, the stock launcher can't take it over, and KOKORO takes the screen back every time you return.
- **Now Playing** on the bottom screen while a game runs: art, title and a session timer.
- **Hide**: hide any app or game from its options menu. **Settings → Hidden items** brings them all back.
- **Top-screen touch**: swipe to move, and tap the big tile, PLAY, a cover (opens options), an app icon, the cassette or a theme swatch.

## What's new in 0.3

- **App options** (X on any app): open, add to or remove from home, change icon from a file, reset icon, app info. Pinned apps show up as tiles on the home grid.
- **Sort mode**: long-press any home tile, app or game (or press **L2**) to pick it up. Move it with the d-pad or by dragging, or tap the spot to drop it. A finishes. Each list keeps its own order.
- **iiDB is the main art source**: get a free key at accounts.iisu.network, copy it on the Thor, then **Settings → iiDB API key → A** to paste it (or put it in `Kokoro/iidb_key.txt`). The scraper tries iiSU box art and box art, screenshots and logos first, then falls back to libretro thumbnails.
- **Showcase backdrop**: giant slow-turning rings and the current page's glyph or system code, blown up at low opacity in the empty space on the right.
- **6 new loading screens**: Koi Pond, Mech, Ninja, Night Bloom, Player 2 and Last Stand. That makes 15 in rotation.

## What's new in 0.2

- **9 loading screens**, a random one for every launch: Stripes, Arrow Rush, Pipe Dream, Orbit, Fatal Error, Incoming Call, Heartbeat, Boarding Pass and Sticker Slap. To always use one, go to **Settings → Loading screen**.
- **Artwork from files**: on any game press **X → Cover from file / Screenshot from file**. The image is saved as `<system>/media/covers|screenshots/<rom>.png`, so Cocoon and ES-DE can use it too.
- **Online scraping** from the libretro thumbnail database, which is free and needs no account. Use **X → Scrape art online** for one game, or **Settings → Scrape missing art** for the whole library (press it again to stop). It tries the exact name first, then a fuzzy title match. Arcade, Neo Geo and Switch games aren't covered yet.
- **QWERTY search keyboard**, staggered like a real one. D-pad up and down jumps to the nearest key.
- **Ambient motion**: a shooting star, twinkles, an orbiting star, marching chevrons and blinking dots, all kept in the empty space between the frame and the content. You can turn it off in **Settings → Ambient motion**.
- **Rounder kit**: pill chips, rows, buttons and toasts; round button badges; and soft-chamfer panels (two corners cut, two rounded). There's also an outlined logotype style for big titles.
- **Theme names**: Afterglow, Frostbyte, Bluescreen and Hotwire.

## Themes

| Theme | Kit palette |
|---|---|
| HEARTBOLT | Pink |
| AFTERGLOW | Amber |
| STORMHEART | Lavender |
| HEART.EXE | White |
| FROSTBYTE | Aqua |
| BLUESCREEN | Cobalt |
| HOTWIRE | Red |

To rename one, edit the third field of its line in `Palette.kt`.

## What's in v0.1

- Boot screen on both displays, with a jingle
- **Home**: paged tile grid with Favorites, Recent, Most Played, every system that has games, Apps, Music, Stats, Search and Settings. The showcase screen shows the selected tile big, with play share and last played.
- **Game list** per system or collection, with box art and screenshot on the showcase, play stats, favourites and per-game options
- **Launch transition** with loading stripes, then it hands off to the emulator. Play time is recorded when you come back.
- **Android app drawer** with icons
- **Search** with an on-screen keyboard (physical keyboards work too) across games and apps
- **Settings**: all 7 themes, swap screens, which screen games open on, button layout, UI sounds, launcher music, ROM folder, emulators, rescan, file access, set as home
- **Stats & badges**: total time, sessions, top 5 games, and 12 local achievements with an unlock pop-up
- **Music**: jukebox with a cassette display, equaliser, shuffle and optional background music while browsing
- **Quick menu** on START, a clock and battery status bar, and UI sounds

## Check these on the Thor first
1. **Which screen is which.** By default the launcher shows the showcase on the screen Android starts it on, and the menu on the other. If it comes out backwards, press **SELECT**. The choice is saved.
2. **Emulator hand-off.** The launch intents follow the conventions other frontends use, but emulator updates sometimes change them. If one fails, the toast names it. Send me the message and the emulator version.

## Next up
- Notifications tray (needs a notification-listener permission)
- RetroAchievements (needs your RA username and API key)
- Per-platform folder art and icon overlays, built the same way as the Cocoon theme
- Scraper for box art
- A design canvas of every screen
