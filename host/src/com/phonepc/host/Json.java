package com.phonepc.host;

import java.util.Map;
import java.util.List;

final class Json {
    static String string(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c < 32) b.append(String.format("\\u%04x", (int)c)); else b.append(c); }
            }
        }
        return b.append('"').toString();
    }
    static String object(Map<String, ?> map) {
        StringBuilder b = new StringBuilder("{");
        for (var e : map.entrySet()) {
            if (b.length() > 1) b.append(',');
            b.append(string(e.getKey())).append(':').append(value(e.getValue()));
        }
        return b.append('}').toString();
    }
    static String value(Object o) {
        if (o == null) return "null";
        if (o instanceof String s) return string(s);
        if (o instanceof Boolean || o instanceof Number) return o.toString();
        if (o instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked") Map<String, ?> typed = (Map<String, ?>) m;
            return object(typed);
        }
        if (o instanceof List<?> l) {
            StringBuilder b = new StringBuilder("[");
            for (Object x : l) { if (b.length() > 1) b.append(','); b.append(value(x)); }
            return b.append(']').toString();
        }
        throw new IllegalArgumentException("Unsupported JSON value");
    }
    private Json() {}
}
