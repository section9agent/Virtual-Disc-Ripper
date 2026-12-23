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

## Downloads and other shared folders

Android 11+ won't let the system folder picker choose the **Downloads** folder. Turn on **All files access** (Library → *Allow all files access*, or Settings → File access); the app then reads Downloads, or your whole phone storage, directly, and can also save rips to `Music/Virtual Disc Ripper` or `Download/Virtual Disc Ripper`. On Android 8–10 this is the normal storage permission prompt.

## Ripping

* FLAC (libFLAC 1.5, level 0–8, verified encoding), MP3 (LAME, CBR or VBR), WAV
* Full tags: title, artists, album, date, genre, label, catalog #, barcode, ISRC, disc #, MusicBrainz IDs, embedded front cover
* Gap handling: append to previous (EAC default), start of track, or leave out
* Hidden track one audio (pregap before track 1) saved as track 00
* Whole disc as one file + cue sheet
* Optionally everything in one zip named after the disc image
* Cue sheet and EAC-style log (CRC per track, AccurateRip results) next to the files
* Rips run in a background service, so you can leave the app

## Game Music

The **Game Music** tab scans a mounted game disc (Sega CD, PlayStation, PlayStation 2, Dreamcast, and Saturn) and saves the music it finds as a plain zip in `Game Music/`:

* Streamed audio files (ADX, AFS, AIX, HCA, ACB/AWB, VAG, VPK, ADS/SS2, XA, STR, PSS, SFD, …) keep their names and folders from the disc, **unconverted**, for playback through vgmstream
* PS1 XA files keep their full 2352-byte sectors behind a RIFF "CDXA" header, the same way a PC copies them (needs a raw image: bin/cue, CCD or CHD)
* CD audio tracks go in `CD Audio/` as WAV (bit-exact samples)

Every item has a **preview** button before you save: CD audio plays straight from the image, game formats play through a built-in copy of [vgmstream](https://github.com/vgmstream/vgmstream) (ADX, XA, VAG, ADS, HCA, …; formats needing ffmpeg/Vorbis/MP3 aren't included in the app). Classic CRI AFS archives are split so each track inside can be previewed; the zip still keeps the AFS untouched. Tick or untick anything (All / None, or by group) before pressing Save.

The Dreamcast GD-ROM file system (absolute sector numbers in the high-density area) is handled. Sequenced music (SEQ/VAB, HD/BD/SQ, MLT…) is counted but not included; it needs PSF/PSF2/DSF rips.

## Album info

* **MusicBrainz** by disc ID (exact) and TOC, plus covers from the Cover Art Archive
* **CDDB**: GnuDB (needs your email in Settings) or freedb.dbpoweramp.com
* **VGMdb** (game soundtracks) by name, through the open-source [vgmdb.info](https://github.com/hufman/vgmdb) bridge
* **Discogs** by barcode or name (needs a free personal access token)
* CD-Text and cue sheet TITLE/PERFORMER are used when present

## Building

Push to `main` and the **Build Android APK** workflow builds a signed APK (download it from the run's artifacts).
Run the workflow by hand with a version number (or push a `v1.2.3` tag) to get a **draft release** with the APK attached; the in-app updater reads those releases.

The release keystore is in `keystore/` so every build can update the previous one. To use your own instead, add the repository secrets `VDR_KEYSTORE_FILE`, `VDR_KEYSTORE_PASSWORD`, `VDR_KEY_ALIAS`, `VDR_KEY_PASSWORD`.

`hosttest/` has a desktop test that builds images in every format from one audio stream and checks that they all rip bit-identically.

## Open-source code

libFLAC (BSD, Xiph.Org) · LAME (LGPL) · vgmstream (ISC) · libchdr (BSD) with LZMA SDK, zstd and miniz · Jetpack Compose (Apache 2.0).
