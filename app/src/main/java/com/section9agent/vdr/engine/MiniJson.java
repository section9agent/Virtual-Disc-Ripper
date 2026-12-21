package com.section9agent.vdr.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tiny JSON reader (objects -> Map, arrays -> List, numbers -> Double/Long, true/false/null). */
public final class MiniJson {
    private final String s;
    private int i;

    private MiniJson(String s) { this.s = s; }

    public static Object parse(String text) {
        MiniJson p = new MiniJson(text);
        p.ws();
        Object v = p.value();
        return v;
    }

    private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }

    private Object value() {
        ws();
        if (i >= s.length()) throw new IllegalArgumentException("Unexpected end of JSON");
        char c = s.charAt(i);
        switch (c) {
            case '{': return obj();
            case '[': return arr();
            case '"': return str();
            case 't': i += 4; return Boolean.TRUE;
            case 'f': i += 5; return Boolean.FALSE;
            case 'n': i += 4; return null;
            default: return num();
        }
    }

    private Map<String, Object> obj() {
        Map<String, Object> m = new LinkedHashMap<>();
        i++;
        ws();
        if (s.charAt(i) == '}') { i++; return m; }
        while (true) {
            ws();
            String k = str();
            ws();
            i++; // :
            m.put(k, value());
            ws();
            char c = s.charAt(i++);
            if (c == '}') return m;
        }
    }

    private List<Object> arr() {
        List<Object> l = new ArrayList<>();
        i++;
        ws();
        if (s.charAt(i) == ']') { i++; return l; }
        while (true) {
            l.add(value());
            ws();
            char c = s.charAt(i++);
            if (c == ']') return l;
        }
    }

    private String str() {
        StringBuilder sb = new StringBuilder();
        i++;
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': sb.append('\n'); break;
                    case 't': sb.append('\t'); break;
                    case 'r': sb.append('\r'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default: sb.append(e);
                }
            } else sb.append(c);
        }
    }

    private Object num() {
        int st = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        String n = s.substring(st, i);
        if (n.isEmpty()) throw new IllegalArgumentException("Bad JSON at " + st);
        if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
        return Long.parseLong(n);
    }

    // ---- helpers for walking parsed data
    @SuppressWarnings("unchecked")
    public static Map<String, Object> o(Object v, String k) {
        if (!(v instanceof Map)) return null;
        Object r = ((Map<String, Object>) v).get(k);
        return r instanceof Map ? (Map<String, Object>) r : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> a(Object v, String k) {
        if (!(v instanceof Map)) return new ArrayList<>();
        Object r = ((Map<String, Object>) v).get(k);
        return r instanceof List ? (List<Object>) r : new ArrayList<>();
    }

    @SuppressWarnings("unchecked")
    public static String s(Object v, String k) {
        if (!(v instanceof Map)) return null;
        Object r = ((Map<String, Object>) v).get(k);
        if (r == null) return null;
        if (r instanceof Double) {
            double d = (Double) r;
            if (d == Math.rint(d)) return String.valueOf((long) d);
        }
        return String.valueOf(r);
    }

    public static long n(Object v, String k, long def) {
        String r = s(v, k);
        if (r == null) return def;
        try { return Long.parseLong(r); } catch (NumberFormatException e) {
            try { return (long) Double.parseDouble(r); } catch (NumberFormatException e2) { return def; }
        }
    }
}
