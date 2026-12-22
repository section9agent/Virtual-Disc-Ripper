package com.section9agent.vdr.engine;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Minimal HTTP GET with a proper User-Agent (MusicBrainz and Discogs require one). */
public final class Http {
    private Http() {}

    public static String userAgent = "VirtualDiscRipper/1.0 ( https://github.com/section9agent/Virtual-Disc-Ripper )";

    public static final class Response {
        public int code;
        public byte[] body;
        public String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    public static Response get(String url, String... headers) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                Response r = once(url, headers);
                if (r.code == 503 || r.code == 429) { // rate limited: wait and retry
                    sleep(1500L * (attempt + 1));
                    continue;
                }
                return r;
            } catch (IOException e) {
                last = e;
                sleep(800);
            }
        }
        if (last != null) throw last;
        throw new IOException("Server busy, try again in a moment");
    }

    /** One attempt only, for services that may be down (so a lookup doesn't stall on retries). */
    static Response getOnce(String url, String... headers) throws IOException { return once(url, 8000, headers); }

    private static Response once(String url, String... headers) throws IOException { return once(url, 15000, headers); }

    private static Response once(String url, int connectMs, String... headers) throws IOException {
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", userAgent);
        c.setRequestProperty("Accept", "application/json, text/plain, */*");
        for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
        Response r = new Response();
        r.code = c.getResponseCode();
        // follow cross-protocol redirects (http->https) manually
        if (r.code == 301 || r.code == 302 || r.code == 303 || r.code == 307 || r.code == 308) {
            String loc = c.getHeaderField("Location");
            if (loc != null) return once(new URL(u, loc).toString(), connectMs, headers);
        }
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            try (InputStream is = in) {
                byte[] b = new byte[16384];
                int n;
                while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            }
        }
        r.body = bo.toByteArray();
        return r;
    }

    public static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }
}
