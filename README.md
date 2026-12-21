# Virtual Disc Ripper

An Android app that mounts CD images as **virtual drives** and rips their audio exactly like a CD ripper rips a real disc, with album lookup, tagging, cue sheets, logs and an AccurateRip check.

*Coded by Claude & Emmanuel Hoachlander.*

## What it reads

| Format | Notes |
|---|---|
| **CUE** + BIN / WAV / FLAC / MP3… | single-file and one-file-per-track, INDEX 00/01, PREGAP/POSTGAP, multi-session (Enhanced CD), CD-Text file, MOTOROLA (big-endian) |
| **CCD** + IMG (CloneCD) | TOC entries, track indexes, CD-Text (in .ccd or .cdt) |
| **MDS** + MDF (Alcohol 120%) | version 1.x (MDX / MDS 2.0 are encrypted, not supported) |
| **NRG** (Nero) | v1 and v2, DAO and TAO, CD-Text |
| **CDI** (DiscJuggler) | 2.0 / 3.0 / 3.5 (experimental) |
| **TOC** (cdrdao) | byte order detected automatically |
| **GDI** (Dreamcast) | audio tracks |
| **CHD** (MAME) | CD and GD-ROM CHDs, via libchdr |
| **ISO / BIN / IMG** on their own | ISO data images open (no audio to rip); a lone raw .bin is read as one audio track; a file named .iso that is really raw audio is detected |

Every format is mapped onto real disc addresses (LBA), so the same disc gives the same audio, the same CRCs and the same disc IDs no matter which image format it came in.

## Ripping

* FLAC (libFLAC 1.5, level 0–8, verified encoding), MP3 (LAME, CBR or VBR), WAV
* Full tags: title, artists, album, date, genre, label, catalog #, barcode, ISRC, disc #, MusicBrainz IDs, embedded front cover
* Gap handling: append to previous (EAC default), start of track, or leave out
* Hidden track one audio (pregap before track 1) saved as track 00
* Whole disc as one file + cue sheet
* Cue sheet and EAC-style log (CRC per track, AccurateRip results) next to the files
* Rips run in a background service, so you can leave the app

## Album info

* **MusicBrainz** by disc ID (exact) and TOC, plus covers from the Cover Art Archive
* **CDDB**: GnuDB (needs your email in Settings) or freedb.dbpoweramp.com
* **Discogs** by barcode or name (needs a free personal access token)
* CD-Text and cue sheet TITLE/PERFORMER are used when present

## Building

Push to `main` and the **Build Android APK** workflow builds a signed APK (download it from the run's artifacts).
Run the workflow by hand with a version number (or push a `v1.2.3` tag) to get a **draft release** with the APK attached; the in-app updater reads those releases.

The release keystore is in `keystore/` so every build can update the previous one. To use your own instead, add the repository secrets `VDR_KEYSTORE_FILE`, `VDR_KEYSTORE_PASSWORD`, `VDR_KEY_ALIAS`, `VDR_KEY_PASSWORD`.

`hosttest/` has a desktop test that builds images in every format from one audio stream and checks that they all rip bit-identically.

## Open-source code

libFLAC (BSD, Xiph.Org) · LAME (LGPL) · libchdr (BSD) with LZMA SDK, zstd and miniz · Jetpack Compose (Apache 2.0).
