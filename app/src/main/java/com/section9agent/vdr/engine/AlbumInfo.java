package com.section9agent.vdr.engine;

import java.util.ArrayList;
import java.util.List;

/** One candidate release from a metadata lookup. */
public final class AlbumInfo {
    public String source;      // "MusicBrainz", "GnuDB", "Discogs", "Image"
    public String id;          // release MBID / cddb category+id / Discogs id
    public String artist, title, date, country, label, catalogNumber, barcode, genre, format;
    public String artistId, releaseGroupId, url;
    public int discNumber = 1, discTotal = 1;
    public String coverUrl;    // full size cover URL, if known
    public String thumbUrl;
    public boolean exactMatch; // matched by disc ID (not a text search)
    public final List<TrackInfo> tracks = new ArrayList<>();

    public static final class TrackInfo {
        public String title, artist, isrc, mbid, composer;
        public int lengthMs;
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        if (date != null && !date.isEmpty()) sb.append(date.length() >= 4 ? date.substring(0, 4) : date);
        if (country != null && !country.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(country);
        if (label != null && !label.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(label);
        if (catalogNumber != null && !catalogNumber.isEmpty()) sb.append(" ").append(catalogNumber);
        if (format != null && !format.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(format);
        if (discTotal > 1) sb.append(sb.length() > 0 ? " · " : "").append("Disc ").append(discNumber).append("/").append(discTotal);
        if (!tracks.isEmpty()) sb.append(sb.length() > 0 ? " · " : "").append(tracks.size()).append(" tracks");
        return sb.toString();
    }

    /** Builds an AlbumInfo from what the image itself says (cue TITLE/PERFORMER, CD-Text). */
    public static AlbumInfo fromImage(Disc d) {
        AlbumInfo a = new AlbumInfo();
        a.source = "Image";
        a.artist = d.performer;
        a.title = d.title;
        a.genre = d.genre;
        a.date = d.date;
        a.barcode = d.catalog;
        for (Track t : d.tracks) { // every track, data included, so positions match the disc
            TrackInfo ti = new TrackInfo();
            ti.title = t.title;
            ti.artist = t.performer;
            ti.isrc = t.isrc;
            ti.composer = t.songwriter;
            a.tracks.add(ti);
        }
        return a;
    }

    /**
     * The entry for a disc track. Track 1 of the release is always track 1 of the disc, whether or not it is a data
     * track: databases list a game disc's data track as track 1 too.
     */
    public TrackInfo trackFor(Disc d, Track t) {
        int i = d.tracks.indexOf(t);
        return i >= 0 && i < tracks.size() ? tracks.get(i) : null;
    }

    public boolean hasAnyText() {
        if (artist != null || title != null) return true;
        for (TrackInfo t : tracks) if (t.title != null) return true;
        return false;
    }
}
