package moi3.performance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Minimal JSON reader (objects -> HashMap, arrays -> ArrayList, numbers -> Double). Throws RuntimeException on bad input. */
final class SeatHeatingJson {
    private final String s;
    private int i;

    private SeatHeatingJson(String s) {
        this.s = s;
    }

    static Object parse(String s) {
        SeatHeatingJson j = new SeatHeatingJson(s);
        j.ws();
        return j.value();
    }

    private void ws() {
        while (i < s.length() && s.charAt(i) <= ' ') {
            i++;
        }
    }

    private boolean next(char c) {
        ws();
        if (s.charAt(i) == c) {
            i++;
            return true;
        }
        return false;
    }

    private void expect(char c) {
        if (!next(c)) {
            throw new IllegalArgumentException("expected " + c + " at " + i);
        }
    }

    private Object value() {
        ws();
        char ch = s.charAt(i);
        if (ch == '{') {
            i++;
            Map<String, Object> m = new HashMap<String, Object>();
            if (next('}')) {
                return m;
            }
            do {
                ws();
                String k = string();
                expect(':');
                m.put(k, value());
            } while (next(','));
            expect('}');
            return m;
        }
        if (ch == '[') {
            i++;
            List<Object> l = new ArrayList<Object>();
            if (next(']')) {
                return l;
            }
            do {
                l.add(value());
            } while (next(','));
            expect(']');
            return l;
        }
        if (ch == '"') {
            return string();
        }
        if (s.startsWith("true", i)) {
            i += 4;
            return Boolean.TRUE;
        }
        if (s.startsWith("false", i)) {
            i += 5;
            return Boolean.FALSE;
        }
        if (s.startsWith("null", i)) {
            i += 4;
            return null;
        }
        int st = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
            i++;
        }
        return Double.valueOf(s.substring(st, i));
    }

    private String string() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = s.charAt(i++);
            if (c == '"') {
                return b.toString();
            }
            if (c != '\\') {
                b.append(c);
                continue;
            }
            char e = s.charAt(i++);
            switch (e) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                default: b.append(e);
            }
        }
    }
}
