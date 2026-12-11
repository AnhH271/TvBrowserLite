# TV Lite Browser

A TVBro-style browser for Android TV that always runs fullscreen and uses
GeckoView (the Firefox engine) bundled inside the app, so modern websites and
scripts work even when the TV's built-in WebView is outdated.

Requires Android 8.0 or later (a GeckoView requirement).

## Build the APK with GitHub (no Android Studio needed)

1. Create a new **private** repository on github.com.
2. Upload everything in this folder, including the hidden `.github` folder.
   (If your file picker hides it, use GitHub Desktop or `git push`.)
3. Open the **Actions** tab. The "Build APK" job runs on its own; you can also start it with **Run workflow**.
4. When it finishes (about 5–10 minutes), download **TVLiteBrowser-apks** from the run page and unzip it.

Choose the APK that matches your TV:
- `app-armeabi-v7a-release.apk`: most Android TV boxes and smart TVs, including many with 64-bit chips that run 32-bit Android. Try this first.
- `app-arm64-v8a-release.apk`: newer devices with 64-bit Android (Shield, Chromecast with Google TV, recent Fire TV).
- `app-x86_64-release.apk`: emulators.

To get the newest Firefox engine later, run the workflow again. The engine version is `geckoview:+` in `app/build.gradle.kts`.

## Build with Android Studio

Open this folder in Android Studio, then use **Build › Build APK(s)**, or run `./gradlew assembleRelease`.

## Remote controls

| Key | Action |
|---|---|
| D-pad | Moves the mouse cursor (speeds up while held). Pushing against an edge scrolls the page. |
| OK | Clicks. Hold OK and move to drag (sliders). |
| Back | Goes back, or leaves video fullscreen. Press twice on the first page to exit. |
| Hold Back / Menu key | Opens the menu: address bar, home page, desktop site, auto fullscreen, cursor on/off. |
| Channel / Page up and down | Scroll one screen. |
| In fullscreen video | Arrows go to the player (seek and volume), OK plays or pauses. |

## What's included

- Immersive fullscreen at all times, with no status or navigation bar and the screen kept on.
- Auto fullscreen video: when a real video starts playing (not muted, not a short preview, not a thumbnail), it fills the screen. After you press Back, the same video isn't forced back into fullscreen. You can turn this off in the menu.
- Autoplay and DRM (Widevine) video are allowed.
- Pop-ups and `target=_blank` links open in the same page.
- Web dialogs and `<select>` drop-downs work.
- Downloads go to the Downloads folder.
- Remembers the last page and lets you set a home page.
- Appears in the Android TV launcher with a banner, and can open web links from other apps.

Signing: the app is signed with `app/tvlite.jks` (password `tvlite123`) so new builds install over old ones. Keep the repository private, or replace the key.
