# XPDevs Music

![XPDevs Music icon](docs/logo.svg)

XPDevs Music is a free Android player for the Internet Archive. It streams music, audiobooks, live concerts and old time radio straight from archive.org. There is no account, no advert and no tracking. Your likes, playlists and listening history stay on your phone.

## Features

* Play anything from the Internet Archive, from a single song to a full concert
* Search by song, album, artist or collection, with filters for year, creator and media type
* Daily mixes built from what you play and what you like
* Playlists you can create, reorder, pin, keep in folders and share as a text code
* Smart playlists driven by rules such as genre, decade, liked songs or downloads
* Offline downloads in MP3, FLAC or Ogg, with resume, retry and a WiFi only option
* A player with queue control, shuffle, repeat, playback speed, a sleep timer and an equaliser
* Synced lyrics from LRCLIB, plus artist notes from Wikipedia and Wikidata
* Chromecast support and pairing with a CastOS screen
* A home screen widget, a media notification and lock screen controls
* Listening stats, a history screen and artist pages you can curate yourself
* Light and dark themes with a choice of accent colours

## Disclaimer

XPDevs Music is an independent player. It is not affiliated with, endorsed by or connected to the Internet Archive.

The app does not host, upload, sell or distribute any audio. Every recording is streamed directly from archive.org, where it was uploaded by a third party and every item remains the responsibility of the person who uploaded it.

XPDevs Music and its developers are not liable for any songs or other material uploaded to the Internet Archive by other people. That includes any copyright, licensing or legal problem with an item and any mistake in its title, artist or description. The app also cannot promise that an item stays online or plays correctly.

If you believe an item breaks your rights, the correct step is to contact the Internet Archive, because that site hosts the file. Do not contact this project about a file it does not host.

Songs that you download are stored on your own phone for your own listening. You are responsible for how you use them.

## Requirements

* Android 8.0 or newer
* A few MB of free storage
* A network connection for streaming

## Build

You need JDK 17 and Android SDK 35.

```
./gradlew :app:assembleDebug
```

The release variant is signed with the debug key on purpose, so a sideloaded build installs over an older one. Build it with:

```
./gradlew :app:assembleRelease
```

## Project layout

* `app/src/main/java/app/spotless/mobile` holds the Kotlin source
* `app/src/main/res` holds the theme, the launcher icon and the widget layout
* `app/src/test` holds the unit tests for deduplication and library logic

The package name stays `app.spotless.mobile` so that existing installs keep their library after an update.

## Credits

* Music, audiobooks and radio: the Internet Archive at archive.org
* Synced lyrics: LRCLIB
* Artist summaries: Wikipedia
* Artist portraits: Wikidata
* Original project: fjenn/spotless

## Licence

GPL 3.0. XPDevs Music is a port of fjenn/spotless, which is published under the same licence. The original project carries the full licence text.
