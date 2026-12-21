package com.section9agent.vdr.engine;

/** Minute:second:frame helpers (75 frames per second). */
public final class Msf {
    private Msf() {}

    public static int parse(String s) {
        s = s.trim();
        String[] p = s.split(":");
        if (p.length == 3) return (Integer.parseInt(p[0].trim()) * 60 + Integer.parseInt(p[1].trim())) * 75 + Integer.parseInt(p[2].trim());
        if (p.length == 2) return (Integer.parseInt(p[0].trim()) * 60 + Integer.parseInt(p[1].trim())) * 75;
        return Integer.parseInt(s);
    }

    public static String format(int frames) {
        if (frames < 0) return "-" + format(-frames);
        return String.format("%02d:%02d:%02d", frames / 4500, (frames / 75) % 60, frames % 75);
    }

    /** m:ss for display. */
    public static String clock(int frames) {
        int s = Math.max(0, frames) / 75;
        return String.format("%d:%02d", s / 60, s % 60);
    }

    public static int bcd(int b) { return ((b >> 4) & 0x0F) * 10 + (b & 0x0F); }
}
