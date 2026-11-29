# Gallery

A personal photo gallery for Android, laid out like iOS Photos and dressed in Android 17's Material 3
Expressive style. Everything happens on the phone: no account, no cloud, no AI.

- **Library**: one timeline by day, with place names; pinch or tap between Years, Months, Days and All;
  All sorts by date taken, date added, name or size.
- **Collections**: Favourites, Videos, Hidden, Trash, the phone's own folders, and albums you make
  (albums live in the app; one photo can be in many).
- **Viewer**: zoom, video, swipe down to close, swipe up for details (camera, file, location),
  edge peek from the left, a favourite heart in the filmstrip, slideshow.
- **Editor**: 15 adjustments, 9 filters, crop with straighten and perspective, markup, video trim, mute
  and speed. Save replaces the photo (the original stays in the app, so Revert works) or saves a copy.
- **Select**: glide across photos like iOS, with haptics; share, add to an album, hide, trash.
- **Hidden**: photos and videos moved out of the shared folders into the encrypted vault of the
  [Files app](https://github.com/iwankurnia/files-android), shared by both apps with one PIN and
  fingerprint (from 1.1; Hidden needs Files). File managers and other apps can't see them. Items hidden
  with Gallery 1.0 move across with **Move now**. Uninstalling Files or clearing its data deletes them.
- **Search**: by place, file name, folder, date, type, and colour (worked out on the phone).
- **Map**: your photos on an OpenStreetMap map.
- **Colours** follow the system: light or dark from the phone setting, colours from the wallpaper.

## Privacy

Photos never leave the phone. The only network use is map tiles from OpenStreetMap and place names
(Android's geocoder, falling back to OpenStreetMap Nominatim); only coordinates are sent, and each place
is looked up once and remembered. Settings > Maps and place names turns all of it off. Cloud backup is
switched off; phone-to-phone transfer carries albums and settings but never the Hidden vault.

## Building

Needs the Android SDK (compileSdk 37) and JDK 17+. Minimum Android 12.

```
./gradlew :app:testDebugUnitTest      # unit tests
tools/build-apk.sh                     # local APK in dist/, bumps the build number, commits the bump
tools/release.sh                       # tag + push; GitHub Actions builds and publishes the release
```

`docs/DESIGN.md` is the design and build brief; the full design canvas is linked from it.

Test media for an emulator: `python3 tools/test-media/make_photos.py`, `swift
tools/test-media/make_videos.swift test-media/out/DCIM/Camera`, then `tools/test-media/seed-emulator.sh`
(`--remove` takes them off again).
