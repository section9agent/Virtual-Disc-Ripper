package com.section9agent.vdr.engine;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Album lookups: MusicBrainz (by disc ID / TOC / text), GnuDB / freedb (CDDB), Discogs (text / barcode). */
public final class Metadata {
    private Metadata() {}

    public static final class Settings {
        public boolean musicBrainz = true, gnudb = true, discogs = true, vgmdb = true;
        public String gnudbEmail = "";
        /** "gnudb.gnudb.org" (needs your email) or "freedb.dbpoweramp.com". */
        public String cddbServer = "gnudb.gnudb.org";
        public String discogsToken = "";
        public String appVersion = "1.0";
    }

    private static long lastMb;

    private static synchronized void mbThrottle() {
        long wait = lastMb + 1100 - System.currentTimeMillis();
        if (wait > 0) Http.sleep(wait);
        lastMb = System.currentTimeMillis();
    }

    // =============================================================== MusicBrainz

    private static final String MB = "https://musicbrainz.org/ws/2/";
    private static final String MB_INC = "artist-credits+recordings+labels+release-groups+isrcs+discids";

    public static List<AlbumInfo> musicBrainzByDisc(DiscIds ids, int allTracks, int audioTracks) throws IOException {
        mbThrottle();
        String base = MB + "discid/" + ids.musicBrainz + "?toc=" + ids.musicBrainzToc + "&cdstubs=no&fmt=json&inc=";
        // "discids" isn't an accepted option for this lookup (HTTP 400) and comes back anyway. If the server
        // ever refuses another option, ask again for just the essentials.
        Http.Response r = Http.get(base + MB_INC.replace("+discids", ""));
        if (r.code == 400) {
            mbThrottle();
            r = Http.get(base + "artist-credits+recordings");
        }
        List<AlbumInfo> out = new ArrayList<>();
        if (r.code == 404) return out;
        if (r.code != 200) {
            String why = null;
            try { why = MiniJson.s(MiniJson.parse(r.text()), "error"); } catch (RuntimeException ignored) { }
            throw new IOException("answered HTTP " + r.code + (why == null ? "" : " (" + why + ")"));
        }
        Object root = MiniJson.parse(r.text());
        List<Object> releases = MiniJson.a(root, "releases");
        boolean exact = MiniJson.s(root, "id") != null;
        for (Object rel : releases) {
            AlbumInfo a = mbRelease(rel, ids.musicBrainz, allTracks, audioTracks);
            if (a == null) continue;
            a.exactMatch = exact;
            out.add(a);
        }
        return out;
    }

    /** Text search; results have no tracks until musicBrainzRelease() is called. */
    public static List<AlbumInfo> musicBrainzSearch(String artist, String album, int allTracks, int audioTracks) throws IOException {
        StringBuilder q = new StringBuilder();
        if (album != null && !album.trim().isEmpty()) q.append("release:\"").append(album.replace("\"", "")).append('"');
        if (artist != null && !artist.trim().isEmpty()) {
            if (q.length() > 0) q.append(" AND ");
            q.append("artist:\"").append(artist.replace("\"", "")).append('"');
        }
        if (q.length() == 0) return new ArrayList<>();
        if (allTracks > 0) q.append(" AND tracks:").append(allTracks == audioTracks ? "" + allTracks : "(" + allTracks + " OR " + audioTracks + ")");
        mbThrottle();
        Http.Response r = Http.get(MB + "release?query=" + Http.enc(q.toString()) + "&limit=15&fmt=json");
        if (r.code != 200) throw new IOException("MusicBrainz search failed (HTTP " + r.code + ")");
        List<AlbumInfo> out = new ArrayList<>();
        for (Object rel : MiniJson.a(MiniJson.parse(r.text()), "releases")) {
            AlbumInfo a = new AlbumInfo();
            a.source = "MusicBrainz";
            a.id = MiniJson.s(rel, "id");
            a.title = MiniJson.s(rel, "title");
            a.artist = credit(MiniJson.a(rel, "artist-credit"));
            a.date = MiniJson.s(rel, "date");
            a.country = MiniJson.s(rel, "country");
            a.barcode = MiniJson.s(rel, "barcode");
            List<Object> li = MiniJson.a(rel, "label-info");
            if (!li.isEmpty()) {
                a.label = MiniJson.s(MiniJson.o(li.get(0), "label"), "name");
                a.catalogNumber = MiniJson.s(li.get(0), "catalog-number");
            }
            List<Object> media = MiniJson.a(rel, "media");
            if (!media.isEmpty()) a.format = MiniJson.s(media.get(0), "format");
            a.thumbUrl = "https://coverartarchive.org/release/" + a.id + "/front-250";
            a.url = "https://musicbrainz.org/release/" + a.id;
            out.add(a);
        }
        return out;
    }

    /** Full release (tracks, labels, cover) by MBID. */
    public static AlbumInfo musicBrainzRelease(String mbid, String discId, int allTracks, int audioTracks) throws IOException {
        mbThrottle();
        Http.Response r = Http.get(MB + "release/" + mbid + "?inc=" + MB_INC + "&fmt=json");
        if (r.code != 200) throw new IOException("MusicBrainz release lookup failed (HTTP " + r.code + ")");
        return mbRelease(MiniJson.parse(r.text()), discId, allTracks, audioTracks);
    }

    private static String credit(List<Object> ac) {
        StringBuilder sb = new StringBuilder();
        for (Object c : ac) {
            String n = MiniJson.s(c, "name");
            if (n == null) n = MiniJson.s(MiniJson.o(c, "artist"), "name");
            sb.append(n == null ? "" : n);
            String j = MiniJson.s(c, "joinphrase");
            if (j != null) sb.append(j);
        }
        String s = sb.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static AlbumInfo mbRelease(Object rel, String discId, int allTracks, int audioTracks) {
        AlbumInfo a = new AlbumInfo();
        a.source = "MusicBrainz";
        a.id = MiniJson.s(rel, "id");
        a.title = MiniJson.s(rel, "title");
        a.artist = credit(MiniJson.a(rel, "artist-credit"));
        List<Object> ac = MiniJson.a(rel, "artist-credit");
        if (!ac.isEmpty()) a.artistId = MiniJson.s(MiniJson.o(ac.get(0), "artist"), "id");
        a.date = MiniJson.s(rel, "date");
        a.country = MiniJson.s(rel, "country");
        a.barcode = MiniJson.s(rel, "barcode");
        Map<String, Object> rg = MiniJson.o(rel, "release-group");
        if (rg != null) {
            a.releaseGroupId = MiniJson.s(rg, "id");
            String first = MiniJson.s(rg, "first-release-date");
            if ((a.date == null || a.date.isEmpty()) && first != null) a.date = first;
        }
        List<Object> li = MiniJson.a(rel, "label-info");
        if (!li.isEmpty()) {
            a.label = MiniJson.s(MiniJson.o(li.get(0), "label"), "name");
            a.catalogNumber = MiniJson.s(li.get(0), "catalog-number");
        }
        List<Object> media = MiniJson.a(rel, "media");
        a.discTotal = Math.max(1, media.size());
        Object medium = null;
        for (Object m : media) {
            for (Object dsc : MiniJson.a(m, "discs"))
                if (discId != null && discId.equals(MiniJson.s(dsc, "id"))) medium = m;
        }
        // Which disc of a set: one listing every track first (data track included), else one listing just the audio
        for (int want : new int[]{allTracks, audioTracks})
            if (medium == null) for (Object m : media) if (MiniJson.n(m, "track-count", -1) == want) { medium = m; break; }
        if (medium == null && !media.isEmpty()) medium = media.get(0);
        if (medium == null) return null;
        a.discNumber = (int) MiniJson.n(medium, "position", 1);
        a.format = MiniJson.s(medium, "format");
        for (Object t : MiniJson.a(medium, "tracks")) {
            AlbumInfo.TrackInfo ti = new AlbumInfo.TrackInfo();
            Map<String, Object> rec = MiniJson.o(t, "recording");
            ti.title = MiniJson.s(t, "title");
            if (ti.title == null && rec != null) ti.title = MiniJson.s(rec, "title");
            ti.artist = credit(MiniJson.a(t, "artist-credit"));
            if (ti.artist == null && rec != null) ti.artist = credit(MiniJson.a(rec, "artist-credit"));
            if (rec != null) {
                ti.mbid = MiniJson.s(rec, "id");
                List<Object> isrcs = MiniJson.a(rec, "isrcs");
                if (!isrcs.isEmpty()) ti.isrc = String.valueOf(isrcs.get(0));
            }
            ti.lengthMs = (int) MiniJson.n(t, "length", 0);
            a.tracks.add(ti);
        }
        Map<String, Object> caa = MiniJson.o(rel, "cover-art-archive");
        boolean front = caa == null || !"false".equals(MiniJson.s(caa, "front"));
        if (front && a.id != null) {
            a.coverUrl = "https://coverartarchive.org/release/" + a.id + "/front-1200";
            a.thumbUrl = "https://coverartarchive.org/release/" + a.id + "/front-250";
        }
        a.url = "https://musicbrainz.org/release/" + a.id;
        return a;
    }

    // =============================================================== CDDB (gnudb / freedb)

    private static String cddbBase(Settings s) {
        String host = s.cddbServer == null || s.cddbServer.isEmpty() ? "gnudb.gnudb.org" : s.cddbServer;
        String scheme = host.contains("gnudb") ? "https://" : "http://";
        return scheme + host + "/~cddb/cddb.cgi";
    }

    private static String hello(Settings s) {
        String email = s.gnudbEmail == null ? "" : s.gnudbEmail.trim();
        String user = "anonymous", host = "localhost";
        int at = email.indexOf('@');
        if (at > 0) { user = email.substring(0, at); host = email.substring(at + 1); }
        return Http.enc(user) + "+" + Http.enc(host) + "+VirtualDiscRipper+" + Http.enc(s.appVersion);
    }

    public static List<AlbumInfo> cddb(DiscIds ids, Settings s) throws IOException {
        if (s.cddbServer.contains("gnudb") && (s.gnudbEmail == null || !s.gnudbEmail.contains("@")))
            throw new IOException("GnuDB needs your email address (Settings → GnuDB email), or switch the CDDB server to freedb.dbpoweramp.com");
        return cddb(ids, s, cddbBase(s), "GnuDB");
    }

    /** VGMdb's own disc lookup: it speaks the CDDB protocol at vgmdb.net/cddb (plain HTTP), no account needed. */
    public static List<AlbumInfo> vgmdbDisc(DiscIds ids, Settings s) throws IOException {
        return cddb(ids, s, "http://vgmdb.net/cddb/en", "VGMdb");
    }

    private static List<AlbumInfo> cddb(DiscIds ids, Settings s, String base, String source) throws IOException {
        StringBuilder q = new StringBuilder();
        q.append(ids.cddbHex()).append('+').append(ids.cddbTrackCount);
        for (int o : ids.cddbOffsets) q.append('+').append(o);
        q.append('+').append(ids.cddbSeconds);
        String url = base + "?cmd=cddb+query+" + q + "&hello=" + hello(s) + "&proto=6";
        Http.Response r = Http.get(url);
        if (r.code != 200) throw new IOException("answered HTTP " + r.code);
        String[] lines = r.text().split("\r?\n");
        List<String[]> matches = new ArrayList<>(); // {category, id, "Artist / Title"}
        if (lines.length == 0) return new ArrayList<>();
        String first = lines[0];
        int code = parseCode(first);
        boolean exact = code == 200;
        if (code == 200) {
            String[] p = first.split(" ", 4);
            if (p.length >= 4) matches.add(new String[]{p[1], p[2], p[3]});
        } else if (code == 210 || code == 211) {
            for (int i = 1; i < lines.length; i++) {
                if (lines[i].equals(".")) break;
                String[] p = lines[i].split(" ", 3);
                if (p.length >= 3) matches.add(p);
            }
        } else if (code == 202) {
            return new ArrayList<>();
        } else {
            throw new IOException(first.length() > 120 ? "unexpected answer" : first);
        }
        List<AlbumInfo> out = new ArrayList<>();
        Map<String, Boolean> seen = new LinkedHashMap<>();
        for (String[] m : matches) {
            if (out.size() >= 8) break;
            String key = m[0] + "/" + m[1];
            if (seen.containsKey(key)) continue;
            seen.put(key, true);
            Http.Response rr = Http.get(base + "?cmd=cddb+read+" + m[0] + "+" + m[1] + "&hello=" + hello(s) + "&proto=6");
            if (rr.code != 200) continue;
            AlbumInfo a = parseXmcd(rr.text(), m[0], m[1]);
            if (a != null) {
                a.exactMatch = exact;
                a.source = source;
                if (source.equals("VGMdb")) a.url = "https://vgmdb.net/";
                out.add(a);
            }
        }
        return out;
    }

    private static int parseCode(String line) {
        try { return Integer.parseInt(line.substring(0, 3)); } catch (Exception e) { return -1; }
    }

    static AlbumInfo parseXmcd(String text, String cat, String id) {
        String[] lines = text.split("\r?\n");
        if (lines.length == 0 || parseCode(lines[0]) != 210) return null;
        Map<String, StringBuilder> kv = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            if (l.equals(".")) break;
            if (l.startsWith("#")) continue;
            int eq = l.indexOf('=');
            if (eq <= 0) continue;
            String k = l.substring(0, eq).toUpperCase(Locale.ROOT);
            String v = l.substring(eq + 1).replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\");
            StringBuilder sb = kv.get(k);
            if (sb == null) kv.put(k, new StringBuilder(v)); else sb.append(v);
        }
        AlbumInfo a = new AlbumInfo();
        a.source = "GnuDB";
        a.id = cat + "/" + id;
        String dt = kv.containsKey("DTITLE") ? kv.get("DTITLE").toString() : "";
        int slash = dt.indexOf(" / ");
        if (slash >= 0) { a.artist = dt.substring(0, slash).trim(); a.title = dt.substring(slash + 3).trim(); }
        else { a.artist = dt.trim(); a.title = dt.trim(); }
        if (kv.containsKey("DYEAR")) a.date = kv.get("DYEAR").toString().trim();
        a.genre = kv.containsKey("DGENRE") ? kv.get("DGENRE").toString().trim() : cat;
        boolean various = a.artist != null && a.artist.toLowerCase(Locale.ROOT).startsWith("various");
        for (int i = 0; kv.containsKey("TTITLE" + i); i++) {
            AlbumInfo.TrackInfo t = new AlbumInfo.TrackInfo();
            String tt = kv.get("TTITLE" + i).toString().trim();
            int s = tt.indexOf(" / ");
            if (s < 0 && various) s = tt.indexOf(" - ");
            if (s > 0) {
                t.artist = tt.substring(0, s).trim();
                t.title = tt.substring(s + 3).trim();
            } else {
                t.title = tt;
                t.artist = a.artist;
            }
            a.tracks.add(t);
        }
        a.url = "https://gnudb.org/cd/" + cat.substring(0, Math.min(2, cat.length())) + id;
        return a;
    }

    // =============================================================== Discogs

    private static final String DG = "https://api.discogs.com/";

    private static String[] dgAuth(Settings s) {
        return new String[]{"Authorization", "Discogs token=" + s.discogsToken.trim()};
    }

    /** Search by barcode (if given) or free text. Results need discogsRelease() for tracks. */
    public static List<AlbumInfo> discogsSearch(String query, String barcode, Settings s) throws IOException {
        if (s.discogsToken == null || s.discogsToken.trim().isEmpty())
            throw new IOException("Discogs needs a personal access token (Settings → Discogs token). Get one free at discogs.com/settings/developers");
        String url = DG + "database/search?type=release&per_page=15&";
        if (barcode != null && !barcode.trim().isEmpty()) url += "barcode=" + Http.enc(barcode.trim());
        else url += "format=CD&q=" + Http.enc(query);
        Http.Response r = Http.get(url, dgAuth(s));
        if (r.code == 401) throw new IOException("Discogs rejected the token — check it in Settings");
        if (r.code != 200) throw new IOException("Discogs answered HTTP " + r.code);
        List<AlbumInfo> out = new ArrayList<>();
        for (Object it : MiniJson.a(MiniJson.parse(r.text()), "results")) {
            AlbumInfo a = new AlbumInfo();
            a.source = "Discogs";
            a.id = MiniJson.s(it, "id");
            String t = MiniJson.s(it, "title");
            if (t != null) {
                int d = t.indexOf(" - ");
                if (d > 0) { a.artist = stripDiscogsNum(t.substring(0, d)); a.title = t.substring(d + 3); } else a.title = t;
            }
            a.date = MiniJson.s(it, "year");
            a.country = MiniJson.s(it, "country");
            List<Object> labels = MiniJson.a(it, "label");
            if (!labels.isEmpty()) a.label = String.valueOf(labels.get(0));
            a.catalogNumber = MiniJson.s(it, "catno");
            List<Object> fmts = MiniJson.a(it, "format");
            if (!fmts.isEmpty()) {
                StringBuilder f = new StringBuilder();
                for (Object o : fmts) { if (f.length() > 0) f.append(", "); f.append(o); }
                a.format = f.toString();
            }
            a.thumbUrl = MiniJson.s(it, "thumb");
            a.coverUrl = MiniJson.s(it, "cover_image");
            a.url = "https://www.discogs.com/release/" + a.id;
            out.add(a);
        }
        return out;
    }

    public static AlbumInfo discogsRelease(String id, int allTracks, int audioTracks, Settings s) throws IOException {
        Http.Response r = Http.get(DG + "releases/" + id, dgAuth(s));
        if (r.code != 200) throw new IOException("Discogs release lookup failed (HTTP " + r.code + ")");
        Object rel = MiniJson.parse(r.text());
        AlbumInfo a = new AlbumInfo();
        a.source = "Discogs";
        a.id = id;
        a.title = MiniJson.s(rel, "title");
        a.artist = discogsArtists(MiniJson.a(rel, "artists"));
        a.date = MiniJson.s(rel, "released");
        if (a.date == null || a.date.isEmpty() || a.date.startsWith("0")) a.date = MiniJson.s(rel, "year");
        if (a.date != null) a.date = a.date.replace("-00", "");
        a.country = MiniJson.s(rel, "country");
        List<Object> genres = MiniJson.a(rel, "genres");
        List<Object> styles = MiniJson.a(rel, "styles");
        if (!styles.isEmpty()) a.genre = String.valueOf(styles.get(0));
        else if (!genres.isEmpty()) a.genre = String.valueOf(genres.get(0));
        List<Object> labels = MiniJson.a(rel, "labels");
        if (!labels.isEmpty()) {
            a.label = stripDiscogsNum(MiniJson.s(labels.get(0), "name"));
            a.catalogNumber = MiniJson.s(labels.get(0), "catno");
        }
        for (Object idf : MiniJson.a(rel, "identifiers"))
            if ("Barcode".equalsIgnoreCase(MiniJson.s(idf, "type")) && a.barcode == null)
                a.barcode = MiniJson.s(idf, "value").replaceAll("[^0-9]", "");
        for (Object img : MiniJson.a(rel, "images")) {
            if ("primary".equals(MiniJson.s(img, "type")) || a.coverUrl == null) {
                a.coverUrl = MiniJson.s(img, "uri");
                a.thumbUrl = MiniJson.s(img, "uri150");
                if ("primary".equals(MiniJson.s(img, "type"))) break;
            }
        }
        // tracks, grouped per disc when positions look like "1-3" / "CD2-4"
        Map<String, List<AlbumInfo.TrackInfo>> discs = new LinkedHashMap<>();
        for (Object t : MiniJson.a(rel, "tracklist")) addDiscogsTrack(t, discs, a.artist);
        List<String> keys = new ArrayList<>(discs.keySet());
        a.discTotal = Math.max(1, keys.size());
        String pick = keys.isEmpty() ? null : keys.get(0);
        boolean fits = false;
        for (int want : new int[]{allTracks, audioTracks})
            for (int i = 0; i < keys.size() && !fits; i++)
                if (discs.get(keys.get(i)).size() == want) { pick = keys.get(i); a.discNumber = i + 1; fits = true; }
        if (pick != null) a.tracks.addAll(discs.get(pick));
        a.url = "https://www.discogs.com/release/" + id;
        return a;
    }

    private static void addDiscogsTrack(Object t, Map<String, List<AlbumInfo.TrackInfo>> discs, String albumArtist) {
        String type = MiniJson.s(t, "type_");
        if ("heading".equals(type)) return;
        if ("index".equals(type)) {
            // index track with sub-tracks: treat as one track
            AlbumInfo.TrackInfo ti = new AlbumInfo.TrackInfo();
            ti.title = MiniJson.s(t, "title");
            ti.artist = albumArtist;
            String pos = null;
            List<Object> subs = MiniJson.a(t, "sub_tracks");
            if (!subs.isEmpty()) pos = MiniJson.s(subs.get(0), "position");
            discs.computeIfAbsent(discKey(pos), k -> new ArrayList<>()).add(ti);
            return;
        }
        String pos = MiniJson.s(t, "position");
        if (pos == null || pos.trim().isEmpty()) return;
        String lp = pos.toLowerCase(Locale.ROOT);
        if (lp.startsWith("dvd") || lp.startsWith("video") || lp.startsWith("bd")) return;
        AlbumInfo.TrackInfo ti = new AlbumInfo.TrackInfo();
        ti.title = MiniJson.s(t, "title");
        String ta = discogsArtists(MiniJson.a(t, "artists"));
        ti.artist = ta != null ? ta : albumArtist;
        discs.computeIfAbsent(discKey(pos), k -> new ArrayList<>()).add(ti);
    }

    private static String discKey(String pos) {
        if (pos == null) return "1";
        int d = pos.indexOf('-');
        if (d > 0) return pos.substring(0, d).replaceAll("[^0-9]", "");
        int dot = pos.indexOf('.');
        if (dot > 0) return pos.substring(0, dot).replaceAll("[^0-9]", "");
        return "1";
    }

    private static String discogsArtists(List<Object> arts) {
        if (arts.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arts.size(); i++) {
            Object ar = arts.get(i);
            String n = MiniJson.s(ar, "anv");
            if (n == null || n.isEmpty()) n = MiniJson.s(ar, "name");
            sb.append(stripDiscogsNum(n));
            String j = MiniJson.s(ar, "join");
            if (i + 1 < arts.size()) {
                if (j == null || j.isEmpty() || j.equals(",")) sb.append(j == null || j.isEmpty() ? " & " : ", ");
                else sb.append(' ').append(j.trim()).append(' ');
            }
        }
        return sb.toString().trim();
    }

    static String stripDiscogsNum(String s) {
        return s == null ? null : s.replaceAll("\\s*\\(\\d+\\)$", "").trim();
    }

    // =============================================================== VGMdb (game soundtracks)

    // VGMdb has no API of its own; vgmdb.info is the open-source JSON bridge to it (github.com/hufman/vgmdb)
    private static final String VG = "https://vgmdb.info/";

    /** English name if there is one, then romanised, then whatever is listed. */
    static String vgmName(Map<String, Object> names) {
        if (names == null) return null;
        for (String k : new String[]{"en", "English", "ja-latn", "Romaji"}) {
            String v = MiniJson.s(names, k);
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        for (Object v : names.values()) if (v != null && !v.toString().trim().isEmpty()) return v.toString().trim();
        return null;
    }

    private static Object vgmGet(String path) throws IOException {
        Http.Response r = Http.getOnce(VG + path);
        if (r.code != 200) throw new IOException("VGMdb service answered HTTP " + r.code);
        try {
            return MiniJson.parse(r.text());
        } catch (RuntimeException e) {
            throw new IOException("VGMdb service sent an unreadable answer");
        }
    }

    /** Album title / catalog number search. Results need vgmdbAlbum() for tracks. */
    public static List<AlbumInfo> vgmdbSearch(String query) throws IOException {
        if (query == null || query.trim().isEmpty()) return new ArrayList<>();
        return parseVgmdbSearch(vgmGet("search/albums?q=" + Http.enc(query.trim()) + "&format=json"));
    }

    static List<AlbumInfo> parseVgmdbSearch(Object root) {
        List<AlbumInfo> out = new ArrayList<>();
        for (Object it : MiniJson.a(MiniJson.o(root, "results"), "albums")) {
            String link = MiniJson.s(it, "link"); // "album/79"
            if (link == null || !link.contains("/")) continue;
            AlbumInfo a = new AlbumInfo();
            a.source = "VGMdb";
            a.id = link.substring(link.lastIndexOf('/') + 1);
            a.title = vgmName(MiniJson.o(it, "titles"));
            a.date = MiniJson.s(it, "release_date");
            a.catalogNumber = MiniJson.s(it, "catalog");
            a.format = MiniJson.s(it, "media_format");
            a.url = "https://vgmdb.net/album/" + a.id;
            out.add(a);
        }
        return out;
    }

    public static AlbumInfo vgmdbAlbum(String id, int allTracks, int audioTracks) throws IOException {
        return parseVgmdbAlbum(vgmGet("album/" + Http.enc(id) + "?format=json"), id, allTracks, audioTracks);
    }

    private static String vgmPeople(Object root, String key) {
        StringBuilder sb = new StringBuilder();
        List<Object> l = MiniJson.a(root, key);
        if (l.size() > 4) return "Various Artists";
        for (Object p : l) {
            String n = vgmName(MiniJson.o(p, "names"));
            if (n != null) sb.append(sb.length() > 0 ? ", " : "").append(n);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    static AlbumInfo parseVgmdbAlbum(Object root, String id, int allTracks, int audioTracks) {
        AlbumInfo a = new AlbumInfo();
        a.source = "VGMdb";
        a.id = id;
        a.title = vgmName(MiniJson.o(root, "names"));
        if (a.title == null) a.title = MiniJson.s(root, "name");
        String composer = vgmPeople(root, "composers");
        a.label = vgmName(MiniJson.o(MiniJson.o(root, "publisher"), "names"));
        a.artist = composer != null ? composer : vgmPeople(root, "performers");
        if (a.artist == null) a.artist = a.label;
        a.date = MiniJson.s(root, "release_date");
        a.catalogNumber = MiniJson.s(root, "catalog");
        a.format = MiniJson.s(root, "media_format");
        String cat = MiniJson.s(root, "category");
        a.genre = "Game".equals(cat) || cat == null ? "Game" : cat;
        a.coverUrl = MiniJson.s(root, "picture_small"); // the medium size; full scans can be 10 MB+
        a.thumbUrl = MiniJson.s(root, "picture_thumb");
        List<Object> discs = MiniJson.a(root, "discs");
        a.discTotal = Math.max(1, discs.size());
        int pick = 0;
        boolean fits = false;
        for (int want : new int[]{allTracks, audioTracks})
            for (int i = 0; i < discs.size() && !fits; i++)
                if (MiniJson.a(discs.get(i), "tracks").size() == want) { pick = i; fits = true; }
        a.discNumber = pick + 1;
        if (!discs.isEmpty()) for (Object t : MiniJson.a(discs.get(pick), "tracks")) {
            AlbumInfo.TrackInfo ti = new AlbumInfo.TrackInfo();
            ti.title = vgmName(MiniJson.o(t, "names"));
            ti.artist = a.artist;
            ti.composer = "Various Artists".equals(composer) ? null : composer;
            a.tracks.add(ti);
        }
        a.url = "https://vgmdb.net/album/" + id;
        return a;
    }

    /** Best guess at a title from a file name: "CyberSled (USA) [SLUS-00012].cue" -> "Cyber Sled". */
    public static String titleFromFile(String name) {
        String s = name.replaceAll("\\.[A-Za-z0-9]{1,4}$", "");
        s = s.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ").replace('_', ' ').replace('.', ' ');
        s = s.replaceAll("(?i)\\b(disc|disk|cd)\\s*\\d+\\b", " ");
        s = s.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
        return s.replaceAll("\\s+", " ").replaceAll("^[ -]+|[ -]+$", "");
    }

    // =============================================================== cover art

    public static byte[] download(String url) throws IOException {
        Http.Response r = Http.get(url);
        if (r.code != 200 || r.body.length < 100) throw new IOException("Cover download failed (HTTP " + r.code + ")");
        return r.body;
    }

    /** Applies a chosen release to per-track tags. */
    public static Tags albumTags(AlbumInfo a, DiscIds ids) {
        Tags t = new Tags();
        t.album = a.title;
        t.albumArtist = a.artist;
        t.artist = a.artist;
        t.date = a.date;
        t.genre = a.genre;
        t.label = a.label;
        t.catalogNumber = a.catalogNumber;
        t.barcode = a.barcode;
        t.discNumber = a.discNumber;
        t.discTotal = a.discTotal;
        if ("MusicBrainz".equals(a.source)) {
            t.mbAlbumId = a.id;
            t.mbAlbumArtistId = a.artistId;
            t.mbArtistId = a.artistId;
            t.mbReleaseGroupId = a.releaseGroupId;
        }
        if ("Discogs".equals(a.source)) t.discogsReleaseId = a.id;
        if (ids != null) t.mbDiscId = ids.musicBrainz;
        return t;
    }
}
