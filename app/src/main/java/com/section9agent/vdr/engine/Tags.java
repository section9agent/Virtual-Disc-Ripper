package com.section9agent.vdr.engine;

import java.util.ArrayList;
import java.util.List;

/** Everything we write into a ripped file's tags. */
public final class Tags {
    public String title, artist, album, albumArtist, date, genre, comment, composer, isrc;
    public String label, catalogNumber, barcode;
    /** Name of the disc image (no extension), for file and folder names only; not written as a tag. */
    public String imageName;
    public int trackNumber, trackTotal, discNumber = 1, discTotal = 1;
    public String mbAlbumId, mbTrackId, mbArtistId, mbAlbumArtistId, mbReleaseGroupId, mbDiscId, discogsReleaseId;
    public byte[] cover;
    public String coverMime = "image/jpeg";
    public int coverWidth, coverHeight;

    public Tags copy() {
        Tags t = new Tags();
        t.imageName = imageName;
        t.title = title; t.artist = artist; t.album = album; t.albumArtist = albumArtist; t.date = date;
        t.genre = genre; t.comment = comment; t.composer = composer; t.isrc = isrc; t.label = label;
        t.catalogNumber = catalogNumber; t.barcode = barcode; t.trackNumber = trackNumber; t.trackTotal = trackTotal;
        t.discNumber = discNumber; t.discTotal = discTotal; t.mbAlbumId = mbAlbumId; t.mbTrackId = mbTrackId;
        t.mbArtistId = mbArtistId; t.mbAlbumArtistId = mbAlbumArtistId; t.mbReleaseGroupId = mbReleaseGroupId;
        t.mbDiscId = mbDiscId; t.discogsReleaseId = discogsReleaseId; t.cover = cover; t.coverMime = coverMime;
        t.coverWidth = coverWidth; t.coverHeight = coverHeight;
        return t;
    }

    /** Vorbis comment lines (FLAC). */
    public String[] vorbisComments() {
        List<String> c = new ArrayList<>();
        add(c, "TITLE", title);
        add(c, "ARTIST", artist);
        add(c, "ALBUM", album);
        add(c, "ALBUMARTIST", albumArtist);
        add(c, "DATE", date);
        add(c, "GENRE", genre);
        add(c, "COMMENT", comment);
        add(c, "COMPOSER", composer);
        add(c, "ISRC", isrc);
        add(c, "LABEL", label);
        add(c, "CATALOGNUMBER", catalogNumber);
        add(c, "BARCODE", barcode);
        if (trackNumber > 0) add(c, "TRACKNUMBER", String.valueOf(trackNumber));
        if (trackTotal > 0) add(c, "TRACKTOTAL", String.valueOf(trackTotal));
        if (discNumber > 0) add(c, "DISCNUMBER", String.valueOf(discNumber));
        if (discTotal > 0) add(c, "DISCTOTAL", String.valueOf(discTotal));
        add(c, "MUSICBRAINZ_ALBUMID", mbAlbumId);
        add(c, "MUSICBRAINZ_TRACKID", mbTrackId);
        add(c, "MUSICBRAINZ_ARTISTID", mbArtistId);
        add(c, "MUSICBRAINZ_ALBUMARTISTID", mbAlbumArtistId);
        add(c, "MUSICBRAINZ_RELEASEGROUPID", mbReleaseGroupId);
        add(c, "MUSICBRAINZ_DISCID", mbDiscId);
        add(c, "DISCOGS_RELEASE_ID", discogsReleaseId);
        add(c, "ENCODEDBY", "Virtual Disc Ripper");
        return c.toArray(new String[0]);
    }

    private static void add(List<String> c, String k, String v) {
        if (v != null && !v.trim().isEmpty()) c.add(k + "=" + v.trim());
    }
}
