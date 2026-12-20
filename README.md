<img src="assets/icon.png" width="88" height="88" alt="NullBeat">

# NullBeat for Mochy Music

An unofficial [Mochy community pack](https://mochy.fun/wiki/#packs) for playing songs through [NullBeat](https://nullbeat.thevolecitor.qzz.io/) and TorBox. It adds an **audio source**, not a replacement catalog. Keep your existing catalog enabled for search, albums and playlists.

## Install

1. Download [NullBeat.mochypck](./NullBeat.mochypck) to your Android device. In Mochy, open **Settings → Modules → Module packs → Choose .mochypck or .zip**. Review the community pack and approve it.
2. On the NullBeat site, enter your TorBox key, choose quality and Atmos preferences, and select **Install Addon**. Copy the generated **manifest URL**, not the raw key or the 8spine script. If you already have that link, use it directly.
3. Open **NullBeat → Options** in Mochy, paste the link into **NullBeat manifest URL**, and enable the source. Move it above other sources in streaming order if you want to prefer it.
4. Play a song or use **Test the module**. These actions can start caching on your TorBox account. If a new track isn't ready, wait 20 seconds and try again.

**Keep the URL private.** It encodes your TorBox key. Mochy saves it as a text option, which may be visible on screen. Don't share screenshots, exports or logs containing it. If the link leaks, rotate your TorBox key and generate a new link. Only stream media you're authorized to access.

The provider uses Mochy's HTTP client to send the track ISRC, or title and first artist, to NullBeat. It tries `/resolve-isrc`, falls back to `/search` with Mochy's recording matcher, and asks `/stream/{id}` for a fresh HTTPS link. It follows the [BeatBoss addon contract](https://github.com/TheVolecitor/BeatBoss/blob/main/ADDONS.md), not the separate developer magnet API. No developer key is required.

## Network access

The [pack allowlist](src/main/assets/mochy-domains.txt) contains the NullBeat host, `api.torbox.app` and all 15 CDN hosts listed by [TorBox’s all-regions feed](https://api.torbox.app/v1/api/speedtest?region=all&test_length=short) when this pack was built. This includes the BunnyCDN redirect used during the playback test.

[Mochy accepts up to 64 exact hostnames](https://mochy.fun/wiki/#packs-make), not [TorBox’s wildcard rules](https://support.torbox.app/en/articles/13181686-accessing-torbox-with-nextdns). TorBox can rotate servers. If a new host is blocked, check the module’s network history against the feed, update the allowlist and rebuild. Share only the hostname when reporting a problem, never the full stream URL.

## Build and test

Use JDK 21, Git 2.49+ and the Android SDK with platform 37 and build tools 37.0.0. Set `JAVA_HOME` and `ANDROID_HOME`, then run:

```sh
./build.sh
```

The script checks out a pinned [mochypck SDK](https://github.com/realidkroo/mochypck) in `.sdk/`, runs offline provider tests through the Mochy bridge, builds the APK, then compiles and verifies `NullBeat.mochypck`. The first build downloads dependencies. No personal URL is needed for the build or tests.

The local build signs the embedded APK with the machine's Android debug certificate. For distribution, use your own stable signing configuration in `build.gradle.kts` and keep signing keys outside the repository. Mochy can require renewed approval if the signer changes.
