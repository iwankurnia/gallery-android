# Gallery: design and build brief

Iwan's personal Android gallery: like iOS Photos in structure, Android 17 / Material 3 Expressive in look,
with his own MeeGo / BB10 touches. Design canvas (source of truth for look and flows):
https://claude.ai/artifact/4thZuq5NmkygU3noxhGN7r (Dark and Light pages; every screen is drawn there).

## Hard rules (from Iwan)

- **No AI, no cloud.** No face, object or scene recognition, no text-in-photo search (OCR), no voice, no
  automatic memories or auto-made videos, no account, no cloud backup or sync. Everything is metadata
  (dates, folders, sizes, camera EXIF, GPS numbers) or plain image processing.
- **Internet is allowed** only for map tiles and place names, keyless: osmdroid with OpenStreetMap tiles,
  Android `Geocoder` (Nominatim fallback allowed, max 1 request/s, real User-Agent). Only coordinates are
  sent, never photos. Settings > "Maps and place names" turns it all off.
- **Colours follow the system**: Material You dynamic colour + system light/dark (`GalleryTheme`). Never
  hard-code a brand colour in a screen; use `MaterialTheme.colorScheme` roles. Every screen must look right
  in both dark and light.
- **Every button is a full pill or a circle** (`CircleShape` / fully rounded). Cards and sheets use big
  corners (24-32 dp). The nine-lobe cookie (`Cookie9`, `CookieShape`) is the signature shape: folders,
  the Hidden vault, the selection count.
- **Group pills sit in the true centre** (Iwan, 2026-11-30): a pill that groups tabs or several buttons is
  centred against the screen; a lone round button that goes with it (Edit, +, Search, Play) hangs on an
  edge and never pushes the pill off-centre. Too wide to fit? Move the extra action (the editor's Save went
  top-right) or put the round button inside the pill as its centre item (the slideshow's Play).
- **Thumb-first**: main actions live in a floating pill toolbar at the bottom (`FloatingPill`) with a
  separate round FAB-like button beside it; big titles sit high (`ScreenTitle`, headlineLarge).
- British English in all UI text ("Favourites", "colour", "Customise").
- Edge-to-edge: handle insets (`WindowInsets.safeDrawing` / `systemBars`) on every screen; no content under
  the status bar except full-bleed photos.

## Architecture (already in place, don't restructure)

- `AppContainer` (`appContainer()` in composables, `context.container` elsewhere): `settings`
  (SettingsStore), `media` (MediaRepository: live `media`, `trashed`, `buckets`), `albums` (AlbumStore,
  JSON file), `places` (PlaceNames: geocoder + cache), `locations` (LocationIndex), `colours`
  (ColourIndex), `resolver` (MediaResolver: `observe(MediaSource)`), `vault` (HiddenVault).
- `MediaSource` (sealed, serialisable) describes any list; routes carry it as JSON so the viewer,
  slideshow and selection show exactly the list you came from, and Back returns there.
- Routes: `nav/Routes.kt`; wiring: `nav/AppNavHost.kt`. Screens take `NavController` plus route args.
- Changing photos you don't own (trash, restore, favourite, delete, overwrite) goes through
  `rememberMediaRequester()` (system consent dialogs; silent when "Manage media" is granted).
- Shared UI: `core/ui` (Theme, `MediaThumb`, `RoundIconButton`, `BackButton`, `FloatingPill`,
  `ScreenTitle`, `BottomScrim`, `CookieShape`, `AlbumChooserSheet`, formatters).
- Feature packages own their screens. A feature may add files only inside its own package. If it truly
  needs a core change, keep it minimal, additive, and list it in its report.

## Screens (by feature package)

### feature.browse (Library, Collections, Search, Map, lists, Folders, Settings)
- **Library** (start screen): big "Library" title + "12,480 photos · 642 videos" counts; top-right
  Select (pill) and Settings (circle). One grid, newest first, grouped by day with a header
  ("Today", "Thursday", "27 Nov 2025") and the place name from GPS when known. Bottom: a round
  Collections button, a pill segmented control **Years / Months / Days / All**, and a round Search button.
  Years = big cards per year, Months = 2 columns with month headers, Days = 3 columns (first photo of a
  day may be 2x2), All = 5 columns, flat, with a **sort bar** (Date taken, Date added, Name, Size) and a
  direction toggle (Newest/Oldest, A to Z/Z to A, Largest/Smallest). Pinch to change zoom is a bonus.
  Fast-scroll handle on the right with a date bubble. Tap opens the viewer for that list. Long-press
  starts selection (SelectRoute). Long-press on the "Library" title opens Hidden (secret entry, works
  even when Hidden is not shown in Collections).
- **Collections**: title + small faded strip of the latest photos; a row of four tonal tiles:
  Favourites (count), Videos (count), Hidden (only when Settings > Show Hidden is on; "Locked", the count
  while open, or "Needs Files"),
  Trash (count); **Device folders** (cookie-shaped covers, name, count; "See all" > Folders);
  **Albums** (2-column cards, cover, name, count; a round + opens a "New album" sheet with a name field
  that then opens the picker to choose photos). Same bottom bar as Library with Collections selected.
- **MediaListScreen**: one screen for an album, folder, Favourites, Videos, a place, search results.
  Back button, title, subtitle (count + kind, e.g. "3,904 items · DCIM/Camera"), action row
  (Slideshow, sort), 3-column grid, bottom pill (Select, Share) and, for albums only, a round + to add
  photos (SelectRoute mode=pick with albumId) and a ⋮ menu (Rename, Choose cover, Delete album; photos stay).
- **Folders**: all device folders, 3-column cookie grid.
- **Search**: title, a text field pinned at the bottom (thumb reach) with Back; chips of suggestions;
  **Places** card (small map preview with photo pins, "Open map"); **By colour** row of 7 swatches
  (red, orange, yellow, green, blue, purple, black and white) using ColourIndex; **Jump to a year**
  (counts); **Types** tiles (Videos, Screenshots, GIFs, RAW). Results open MediaListScreen with
  `MediaSource.Search`. Text matches file name, folder name and path.
- **Map**: full-screen osmdroid map (OSM tiles, set the User-Agent to the app id), clustered photo pins
  with a thumbnail and count; tap a cluster: bottom sheet with that place name, count, 4 photos, "See all"
  (MediaSource.Place). Back button and "Places" label top-left. Respect the online setting (show a calm
  "Maps are off" state).
- **Settings**: Theme (System / Light / Dark), "Match the photo on screen" (off by default; off = system
  colours), "Maps and place names", "When I tap Save" (Ask / Save / Copy), Hidden: "Show Hidden in
  Collections", "PIN and fingerprint" (set in the Files app; opens Files, or "Get Files"), plus a short
  About line. Grouped rounded rows, M3 switches.
- **Indexes** (feature.browse.index): LocationIndex reads EXIF GPS for every photo in the background
  (cache to a JSON file, only new ids each run, low priority); ColourIndex loads a tiny thumbnail
  (`ContentResolver.loadThumbnail` ~64 px), uses Palette's dominant swatch and buckets it into the 7
  colours (low saturation or lightness = MONO). Both start from `AppContainer.startBackgroundWork()`.

### feature.photo (Viewer, Info, Peek, Slideshow)
- **Viewer**: horizontal pager over the source list, starting at startId; pinch and double-tap zoom with
  pan; videos play inline (Media3 ExoPlayer, minimal controls). Tap toggles the chrome. Top: Back
  circle, date ("Today" / weekday / full date) and time + place name or folder, ⋮ circle. Bottom: a
  filmstrip of neighbours (current one wider, outlined) and a floating pill: Share, Favourite (toggle
  via MediaRequester), Details, Trash; beside it a round Edit button (EditorRoute). Trash shows a
  snackbar-style pill "Moved to Trash" with Undo and Open Trash. ⋮ menu: Add to album
  (AlbumChooserSheet), Hide and encrypt (vault.rememberHider), Copy to folder, Rename, Set as wallpaper (system
  intent), Slideshow from here (SlideshowRoute).
- **Swipe up** (or Details) opens the **Info sheet**: date and time (editable later), caption field
  (stored locally), File card (name, size, resolution, folder), Camera card (model, lens, chips f/, 1/s,
  ISO, mm, EV), Location card (small map, place name, coordinates; "Open in maps app" geo: intent,
  "Remove" location via write request + ExifInterface).
- **Swipe down** closes the viewer (MeeGo); the photo follows the finger and shrinks.
- **Edge peek** (BB10): dragging from the left edge slides the photo right and shows the previous
  screen underneath; let go to stay, keep going past ~40% to go back. Use predictive back / a custom
  edge gesture.
- "Match the photo on screen" setting on: tint the toolbar from the photo's Palette.
- **Slideshow** (manual only; nothing auto-made): full-screen, slow pan and zoom, big time and date,
  progress bar, prev/next, seconds per photo (3/5/8), loop, pause; reduced-motion respected. Close
  returns to where it came from.

### feature.editor (Editor)
- Full editor like iOS, all on the phone. Top: Cancel, Undo, Redo, Compare (hold to see original), ⋮
  (Copy edits, Paste edits, Revert to original). Photo preview in the middle. Bottom: tabs Adjust,
  Filters, Crop, Markup, and Video for videos; Save is a full pill.
- **Adjust** (15): exposure, brilliance, highlights, shadows, contrast, brightness, black point,
  saturation, vibrance, warmth, tint, sharpness, definition, noise reduction, vignette. Round tool buttons
  with a value ring; slider -100..100; tap the value to reset one. Live preview (ColorMatrix /
  RenderEffect / AGSL RuntimeShader on API 33+) and the same maths when saving full resolution.
- **Filters** (9): Original, Bright, Warm, Cool, Punchy, Faded, Mono, Silver, Ink, with a strength slider.
- **Crop**: freeform + Original, Square, 4:5, 9:16, 16:9, 3:2; draggable crop frame with corner handles
  and thirds grid; straighten, vertical and horizontal perspective (-45..45); rotate 90°; flip.
- **Markup**: pen, highlighter, pencil, eraser, colours, widths; text, shapes, arrow, blur area as
  stretch goals.
- **Video**: trim (two handles on a frame strip), mute, speed 0.5x/1x/2x, save a frame as photo; export
  with Media3 Transformer.
- **Save**: by Settings "When I tap Save": Ask shows a sheet with "Save" (replace the photo; keep the
  original in app storage so Revert works) and "Save as copy" (new file next to the original, same
  date taken and EXIF where possible). Replacing needs MediaRequester.write.

### feature.organise (Select, Trash, Hidden)
- **Select** (mode "select"): grid of the source list; tap toggles, **drag across to select many**;
  selected tiles shrink into a rounded tile with an accent rim and a check; the count sits in a cookie.
  Cancel / Select all. Bottom pill: Share, Album (AlbumChooserSheet), Hide (vault), Trash (MediaRequester).
  Inside Hidden the actions are Share, Unhide, Delete for good.
- **Pick** (mode "pick"): same grid, one big pill at the bottom "Add 3" (to albumId) or "Hide 3" (hide=true).
- **Trash**: title, "112 items. Each is deleted for good 30 days after you moved it here." Grid with a
  days-left badge (red when 7 or fewer). Tap to select; bottom: Restore all / Empty trash, which become
  "Restore 3" / "Delete 3" with a selection. Delete asks first ("Delete 3 items for good? They cannot be
  brought back."). Uses MediaStore trash (IS_TRASHED, DATE_EXPIRES).
- **Hidden (from 1.1: "Hidden needs Files")**: one shared vault, owned by the Files app (key, files,
  index, PIN); Gallery is a client through Files' signature-protected provider (files-android
  docs/VAULT_PROVIDER.md; client in `feature/organise/vault/FilesVaultClient.kt`). Gallery keeps no
  vault of its own. States: Files missing ("Get Files"; Gallery 1.0 leftovers can be unhidden with the
  old PIN); locked ("Encrypted by Files on this phone…", "Unlock in Files" opens Files' unlock screen for
  a result); open (grid, "Lock now", "23 items · locks when you leave Gallery", security and "Uninstalling
  Files…" rows, Select / Unhide pill centred, round + on the right edge; hidden-only viewer: Unhide =
  Files' take_out, Delete for good = remove). Gallery 1.0 leftovers show a "Move N items…" banner: old
  PIN, PIN handed to Files if it has none (adopt_pin), unlock in Files, then one item at a time through
  `add` (client key "gallery:<id>", size + SHA-256 checked) and the old copy deleted; when empty, the old
  vault (files, index, PIN, key) is wiped. Hiding (`HiddenVault.rememberHider`, one flow for every entry
  point, `HideFlow`): no Files = dialog, locked = unlock first, add each original, then
  MediaRequester.deleteForGood; whatever Android keeps is removed from the vault again. FLAG_SECURE while
  open; the vault is locked when Hidden is left or Gallery goes to the background.

## Build rules for every agent

- Kotlin + Compose, minSdk 31, target 37. Material 3 from the Compose BOM (material3 1.4.0).
  `@OptIn(ExperimentalMaterial3Api::class)` / Expressive APIs are fine where available.
- **Run Gradle in the foreground only, never with `&`, never through a pipe** (`| tail` hangs because the
  daemon keeps the pipe open). Redirect to a file and read it:
  `./gradlew :app:compileDebugKotlin --console=plain > /tmp/claude-501/<name>.log 2>&1; echo $?`
  Use a 10-minute timeout. Do not start extra daemons; `./gradlew --stop` when you finish.
- No new libraries beyond `gradle/libs.versions.toml` without saying so in the report.
- Unit tests for pure logic (filters, sorting, maths, crypto round-trip where JVM-testable) in
  `app/src/test`. Run `./gradlew :app:testDebugUnitTest` before you finish.
- Do not touch the emulator; the integrator tests on it.
