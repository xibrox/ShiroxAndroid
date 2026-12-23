# Shirox for Android and Android TV

One APK for phones, tablets and Android TV, in Kotlin and Jetpack Compose, on top of the shared
Rust core, [shirox-core](https://github.com/xibrox/shirox-core) (the same core the Apple app can adopt
through UniFFI).

## Download

[Shirox.apk](https://github.com/xibrox/ShiroxAndroid/releases/download/latest/Shirox.apk), for phones, tablets
and TVs with Android 7 or newer. It's built from the newest code on every push to `main`. Android asks to
allow installing from the app you open it with; a newer APK installs over the old one and keeps everything.

## What works

- Home rows (Trending, This Season, Last Season, Popular, Top Rated), Search and anime detail
  from AniList, through the Rust core.
- Modules: add one by its JSON link (Home, Modules). The script runs in QuickJS inside the Rust
  core, with the same `fetchv2`/`fetch`/`soraFetch`, timers and helpers the Apple app gives
  modules. Watch on a show's page searches the module, lists episodes and finds streams.
- `networkFetch` for modules that need a real page: a hidden, muted web view that collects the
  addresses the page requests. It never sees the AniList sign-in's cookies.
- When a module's site wants a Cloudflare check, the app opens the site's page for the user to pass
  it, and the module goes on with that pass until the app restarts.
- Playback with Media3 (HLS, also under a disguised name, the module's headers, subtitles).
- Continue Watching on Home and progress on the episode list, kept by the core's `WatchLibrary`
  in `files/library.json`: an episode resumes where it stopped on the same stream, and past 90%
  it counts as watched and the card moves to the next episode. When an episode ends, the next
  one starts on the same stream.
- A long press on a Continue Watching card (or OK held on a remote) takes the show off the row.
- Settings: Auto Next Episode, which title language AniList titles show in, and the module list
  with Check for Updates (installs again any module whose manifest has a new version).
- AniList sign-in (Settings), on AniList's own page inside the app with the Apple app's client,
  so it works on a TV without a browser. Past 90% of an episode the core's `track_episode` moves
  the AniList entry along with the Apple app's rules (rewatches, completing, never lowering
  progress). The token is kept in `noBackupFilesDir`, out of Android's cloud backups.
- Library (signed in to AniList): the user's anime and manga lists by status, with progress. A
  manga opens on the module it's linked to, or is looked up on one and linked there.
  A show's or manga's page shows its entry and changes its status and progress.
- Manga from manga modules (Search, Manga): the chapters, and a reader that scrolls a chapter as one
  strip or turns it page by page in either direction, with zoom. Where each manga was left is kept to the spot on the page, in `library.json` too, and shows
  as Continue Reading on Home.
- A manga is matched to AniList by its exact title, or linked by hand on its page, and finishing a
  chapter raises its progress there. It is never lowered, and a manga without a match isn't tracked.
  Read on its page goes on from there when that is further than what was read in the app.
- Motion lives in `Motion.kt`: press effect, focus ring, placeholders, posters flying between screens (not on
  TVs) and a remote's place being remembered. Android's "Remove animations" setting turns it all off.
- TVs have their own Home, details page and side menu (`TvHome.kt`, `Tv.kt`); the other screens are shared. Use the
  app's own `Button`, `FilterChip` and so on (`Buttons.kt`), not Material's: on a TV they light up under the remote.
  Rows and grids keep the focused poster in one place (`Pinned`), so its title is never cut off.
- The player's controls are the app's own (`PlayerControls.kt`), for remote and touch. Screenshots of a TV show
  its video as black; `dumpsys SurfaceFlinger --latency` on the SurfaceView tells whether frames arrive.
- Subtitles (`Subtitles.kt`): styled scripts (.ass, .ssa), beside the video or inside an MKV, are drawn by libass
  with their own fonts; plain ones take the size, color, background and position from Settings. Both can be moved
  in time. Tracks and timing are remembered for each show.
- Openings, recaps, credits and previews are skipped, or offered with a button, where their times are known
  (Anira, IntroDB, TheIntroDB, through the core). Holding OK or a finger plays at double speed.
- Downloads: with Download switched on, choosing an episode or chapter keeps it on the device. Media3 runs
  one queue for both, in the background, and goes on where it stopped; an episode is kept in the best
  quality with its subtitles. All of it is in `no_backup/downloads`, which Android's backups leave out.
- Touch and TV remote: posters, buttons and chips show where focus is, and the app shows up in
  the Android TV launcher with a banner.

Not yet: scores and removing list entries, MyAnimeList and Simkl, downloading a whole season at once, translations.

## Building

The core is built from the folder next to this one, so clone both side by side:

```sh
git clone https://github.com/xibrox/shirox-core.git
git clone https://github.com/xibrox/ShiroxAndroid.git
```

Needs the Android SDK with NDK 27.1.12297006, JDK 17, and Rust with the Android targets:

```sh
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
./gradlew assembleDebug          # builds the core for arm64-v8a, armeabi-v7a, x86_64 first
./gradlew testDebugUnitTest      # calls the core through the Kotlin bindings on the Mac
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`scripts/build-core.sh` runs before every build: it compiles the core with `cargo ndk` and
generates the Kotlin bindings into `app/build/rust/`. The core's own tests: `cd ../shirox-core && cargo test`.

Releases are signed with Shirox's own key: `shiroxKeystore` and `shiroxKeystorePassword` in
`~/.gradle/gradle.properties`, or the `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` secrets on GitHub. Without them
a build is signed with Android's debug key and can't install over the released app.

## License

[PolyForm Noncommercial 1.0.0](LICENSE)

Styled subtitles use [libass-android](https://github.com/peerless2012/libass-android) (MIT), which includes
[libass](https://github.com/libass/libass) (ISC), FreeType, FriBidi (LGPL 2.1), HarfBuzz and Fontconfig.
