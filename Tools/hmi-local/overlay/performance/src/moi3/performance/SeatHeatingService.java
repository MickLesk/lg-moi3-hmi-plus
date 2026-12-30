package moi3.performance;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vehicle values over the local RSI (ViWi) server, the same services the factory climate bar uses:
 *   vehicleinformation/vehicleData.keyState                 ignition
 *   vehicleinformation/environments.outsideTemperature      outside temperature
 *   hvac/rows, zones, seats.seatHeatingLevel                seat heating level per front seat
 *   seating/seats.seatbeltBuckleState                       belt buckle of the front passenger
 *   hvac/generalSettings.steeringWheelHeatingIntensity      steering wheel heating with levels
 *   hvac/generalSettings.steeringWheelHeaterCustomerActivation  steering wheel heating that is only on or off
 * Blocking calls: only from the worker thread.
 */
final class SeatHeatingService {
    static final String BASE = System.getProperty("moi3.seatheating.rsi", "http://127.0.0.1:443/api/v1");

    /** Transport, replaced by the tests. Returns the HTTP code (-1 = no answer) and appends the body to out. */
    interface Http {
        int call(String method, String path, String body, StringBuilder out);
    }

    /** One heater (front seat or steering wheel) as the car reports it. */
    static final class Seat {
        String id;
        /** Heating is on. Only meaningful if known. */
        boolean on;
        /** The state is unambiguous. */
        boolean known;
        /** The car refuses changes at the moment (e.g. ignition off); reason in restriction. */
        String restriction;
        int level, min, max;
        /** Steering wheel only: a plain on/off control without levels. */
        boolean plain;
        /** Steering wheel only: value of level 3 and distance between two levels. */
        double top = 3, step = 1;

        public String toString() {
            return (known ? on ? "level " + level : "off" : "unknown") + (restriction == null ? "" : " restricted " + restriction)
                    + " range " + min + ".." + max;
        }
    }

    private final Http http;
    /** last problem in words, for the log */
    String problem = "";
    /** the car has its own automatic seat heating (seatHeatingIntelligentUsage); only logged */
    boolean factoryAuto;
    /** both front seats were described by the car and neither has a heating level: nothing to offer in the settings */
    volatile boolean unsupported;
    /** the climate unit answered and has no steering wheel heating: its rows are not offered */
    volatile boolean noWheel;

    SeatHeatingService(Http http) {
        this.http = http;
    }

    // ------------------------------------------------------------------ values

    /** 1 ignition on, 0 off, -1 unknown */
    int ignition() {
        Object d = get("/vehicleinformation/vehicleData/?$expand=1");
        Map<?, ?> m = first(d);
        Object k = m == null ? null : m.get("keyState");
        if (!(k instanceof List)) {
            if (m != null) {
                problem = "no keyState";
            }
            return -1;
        }
        return ((List<?>) k).contains("ignition") ? 1 : 0;
    }

    /** Outside temperature in °C, NaN = not (yet) reported. */
    double outside() {
        Map<?, ?> env = first(get("/vehicleinformation/environments/?$expand=1"));
        if (env == null) {
            return Double.NaN;
        }
        Map<?, ?> t = resolve(env.get("outsideTemperature"), "/vehicleinformation/valueIndications/");
        if (t == null) {
            problem = "no outsideTemperature";
            return Double.NaN;
        }
        if (restriction(t) != null) {
            problem = "outsideTemperature restricted " + restriction(t);
            return Double.NaN;
        }
        double v = num(t.get("currentValue"));
        Object u = t.get("unitTemperature");
        if (u instanceof String && ((String) u).toLowerCase().replace("°", "").startsWith("f")) {
            v = (v - 32) / 1.8;
        }
        if (!(v >= -50 && v <= 60)) {
            problem = "outsideTemperature " + v;
            return Double.NaN;
        }
        return v;
    }

    /** Front seats {left, right}; an entry is null if the car does not offer it. */
    Seat[] seats() {
        Seat[] r = new Seat[2];
        int described = 0;
        String front = null;
        for (Object o : list(get("/hvac/rows/?$expand=1"))) {
            if (o instanceof Map && "frontRow".equals(((Map<?, ?>) o).get("location"))) {
                front = id(o);
            }
        }
        if (front == null) {
            problem = "no front row";
            return r;
        }
        for (Object o : list(get("/hvac/zones/?$expand=1"))) {
            if (!(o instanceof Map)) {
                continue;
            }
            Map<?, ?> z = (Map<?, ?>) o;
            int side = "leftSide".equals(z.get("location")) ? 0 : "rightSide".equals(z.get("location")) ? 1 : -1;
            if (side < 0 || !front.equals(id(z.get("memberOfRow")))) {
                continue;
            }
            String sid = id(z.get("seatClimatisationSetup"));
            Map<?, ?> seat = sid == null ? null : first(get("/hvac/seats/" + sid));
            if (seat == null) {
                described += sid == null ? 1 : 0;
                continue;
            }
            described++;
            factoryAuto |= seat.get("seatHeatingIntelligentUsage") != null;
            r[side] = seat(resolve(seat.get("seatHeatingLevel"), "/hvac/valueControls/"));
        }
        if (r[0] == null && r[1] == null) {
            problem = "no seat heating level";
        }
        unsupported = r[0] == null && r[1] == null && described == 2 && problem.equals("no seat heating level");
        return r;
    }

    /**
     * Belt buckle of the right front seat, the one seats() returns second: 1 locked, 0 unlocked, -1 not readable.
     * The row comes as memberOfRow (service definition 0.3.0 of the MIB3) or in the name (ICAS3 units). A car without this
     * service or with other values stays at -1.
     */
    int passengerBelt() {
        for (Object o : list(get("/seating/seats/?$expand=1"))) {
            Map<?, ?> seat = first(o);
            if (seat == null || !"right".equals(seat.get("location"))
                    || !"row1".equals(seat.get("memberOfRow")) && !String.valueOf(seat.get("name")).startsWith("row1")) {
                continue;
            }
            Map<?, ?> buckle = resolve(seat.get("seatbeltBuckleState"), "/seating/switchIndications/");
            Object value = buckle == null || restriction(buckle) != null ? null : buckle.get("switchValue");
            if ("locked".equals(value) || "unlocked".equals(value)) {
                return "locked".equals(value) ? 1 : 0;
            }
            problem = "seatbeltBuckleState " + buckle;
            return -1;
        }
        if (problem.isEmpty()) {
            problem = "no right front seat in seating";
        }
        return -1;
    }

    /** Steering wheel heating, null if the car does not offer it or does not answer. */
    Seat wheel() {
        Map<?, ?> g = first(get("/hvac/generalSettings/?$expand=1"));
        if (g == null) {
            return null;
        }
        Object levels = g.get("steeringWheelHeatingIntensity"), activation = g.get("steeringWheelHeaterCustomerActivation");
        noWheel = levels == null && activation == null;
        if (noWheel) {
            problem = "no steering wheel heating";
            return null;
        }
        Map<?, ?> v = levels == null ? null : resolve(levels, "/hvac/valueControls/");
        // Without specialState the intensity is only a preset; the on/off control then does the switching.
        if (activation != null && (v == null || v.get("specialState") == null)) {
            return plain(resolve(activation, "/hvac/switchControls/"));
        }
        return wheel(v);
    }

    /** Factory rule (SteeringWheelHeaterConverter): the three levels are the three highest values of the range. */
    private static Seat wheel(Map<?, ?> v) {
        Seat s = seat(v);
        if (s == null) {
            return null;
        }
        double max = num(v.get("maxValue")), step = num(v.get("resolution"));
        s.top = Double.isNaN(max) ? 3 : max;
        s.step = step > 0 ? step : 1;
        s.min = 1;
        s.max = 3;
        if (s.known && "on".equals(v.get("specialState"))) {
            s.on = true;
            s.level = (int) Math.round(3 - (s.top - num(v.get("currentValue"))) / s.step);
        }
        return s;
    }

    private static Seat plain(Map<?, ?> v) {
        if (v == null || id(v) == null) {
            return null;
        }
        Seat s = new Seat();
        s.id = id(v);
        s.plain = true;
        s.restriction = restriction(v);
        s.min = s.max = 1;
        s.on = "on".equals(v.get("switchValue"));
        s.known = s.on || "off".equals(v.get("switchValue"));
        s.level = s.on ? 1 : 0;
        return s;
    }

    /** Fresh state of the steering wheel, read with the same control as before. */
    Seat wheel(Seat old) {
        return old.plain ? plain(first(get("/hvac/switchControls/" + old.id))) : wheel(first(get("/hvac/valueControls/" + old.id)));
    }

    int heatWheel(Seat s, int level) {
        if (s.plain) {
            return post("/hvac/switchControls/" + s.id, "{\"switchValue\":\"on\"}");
        }
        double v = s.top - (3 - level) * s.step;
        return post("/hvac/valueControls/" + s.id, "{\"currentValue\":" + (v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v)) + ",\"specialState\":\"on\"}");
    }

    /** Switch off like the factory: only the state changes, the car keeps the level. */
    int off(Seat s) {
        return s.plain ? post("/hvac/switchControls/" + s.id, "{\"switchValue\":\"off\"}")
                : post("/hvac/valueControls/" + s.id, "{\"specialState\":\"off\"}");
    }

    /** Fresh state of one seat, null if it does not answer. */
    Seat seat(String id) {
        return seat(first(get("/hvac/valueControls/" + id)));
    }

    /**
     * Factory rule (seat_climate Utils.toggleCyclicValueControls): specialState on/off says whether the heating runs,
     * currentValue is only the level and keeps its last value while off. Without specialState only 0 is a safe "off".
     */
    static Seat seat(Map<?, ?> v) {
        if (v == null || id(v) == null) {
            return null;
        }
        Seat s = new Seat();
        s.id = id(v);
        s.restriction = restriction(v);
        double cur = num(v.get("currentValue"));
        s.min = (int) (Double.isNaN(num(v.get("minValue"))) ? 0 : num(v.get("minValue")));
        s.max = (int) (Double.isNaN(num(v.get("maxValue"))) ? 3 : num(v.get("maxValue")));
        Object sp = v.get("specialState");
        boolean hasLevel = cur >= 0 && cur <= 10;
        if ("off".equals(sp) || sp == null && hasLevel && cur == 0) {
            s.known = true;
        } else if (hasLevel && (sp == null || "on".equals(sp))) {
            s.known = true;
            s.on = cur > 0;
            s.level = (int) Math.round(cur);
        }
        return s;
    }

    /** Switch on exactly like the factory button: level and specialState "on" in one request. */
    int heat(String id, int level) {
        return post("/hvac/valueControls/" + id, "{\"currentValue\":" + level + ",\"specialState\":\"on\"}");
    }

    private int post(String path, String body) {
        StringBuilder out = new StringBuilder();
        int code = http.call("POST", path, body, out);
        if (code < 200 || code >= 300) {
            problem = "POST http " + code + " " + cut(out.toString(), 160);
        }
        return code;
    }

    // ------------------------------------------------------------------ JSON helpers

    /** content of "data", null on any error (reason in problem) */
    Object get(String path) {
        StringBuilder out = new StringBuilder();
        int code = http.call("GET", path, null, out);
        if (code != 200) {
            problem = "GET " + path + " http " + code + " " + cut(out.toString(), 120);
            return null;
        }
        try {
            Object j = SeatHeatingJson.parse(out.toString());
            return j instanceof Map ? ((Map<?, ?>) j).get("data") : null;
        } catch (RuntimeException e) {
            problem = "GET " + path + " bad json";
            return null;
        }
    }

    static List<?> list(Object d) {
        return d instanceof List ? (List<?>) d : java.util.Collections.emptyList();
    }

    static Map<?, ?> first(Object d) {
        if (d instanceof List) {
            d = ((List<?>) d).isEmpty() ? null : ((List<?>) d).get(0);
        }
        return d instanceof Map ? (Map<?, ?>) d : null;
    }

    /** Expanded object as it is, a bare link is fetched. */
    private Map<?, ?> resolve(Object o, String res) {
        Map<?, ?> m = first(o);
        if (m == null || m.containsKey("currentValue") || m.containsKey("specialState") || m.containsKey("switchValue") || m.containsKey("restrictionReason")) {
            return m;
        }
        String id = id(m);
        Map<?, ?> e = id == null ? null : first(get(res + id));
        if (e != null && e.get("id") == null) {
            Map<Object, Object> c = new HashMap<Object, Object>(e);
            c.put("id", id);
            return c;
        }
        return e;
    }

    static String id(Object o) {
        if (!(o instanceof Map)) {
            return null;
        }
        Object id = ((Map<?, ?>) o).get("id");
        if (id instanceof String) {
            return (String) id;
        }
        Object uri = ((Map<?, ?>) o).get("uri");
        if (!(uri instanceof String)) {
            return null;
        }
        String u = (String) uri;
        u = u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
        return u.substring(u.lastIndexOf('/') + 1);
    }

    /** null = free. As in the factory code, a present reason means "not changeable". */
    static String restriction(Map<?, ?> m) {
        Object r = m.get("restrictionReason");
        if (r == null || r instanceof List && ((List<?>) r).isEmpty() || r instanceof Map && ((Map<?, ?>) r).isEmpty()) {
            return null;
        }
        Map<?, ?> f = first(r);
        Object n = f == null ? r : f.get("name");
        return n == null ? "yes" : String.valueOf(n);
    }

    static double num(Object o) {
        return o instanceof Number ? ((Number) o).doubleValue() : Double.NaN;
    }

    static String cut(String s, int n) {
        s = s.replace('\n', ' ');
        return s.length() > n ? s.substring(0, n) + "..." : s;
    }

    // ------------------------------------------------------------------ transport

    /** Local server only. Redirects (the server answers 307 for some services) keep method and body. */
    static final class Net implements Http {
        public int call(String method, String path, String body, StringBuilder out) {
            String url = BASE + path;
            for (int hop = 0; hop < 3; hop++) {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
                    c.setConnectTimeout(1500);
                    c.setReadTimeout(2500);
                    c.setInstanceFollowRedirects(false);
                    c.setUseCaches(false);
                    c.setRequestMethod(method);
                    c.setRequestProperty("Accept", "application/json");
                    if (body != null) {
                        c.setDoOutput(true);
                        c.setRequestProperty("Content-Type", "application/json");
                        OutputStream os = c.getOutputStream();
                        os.write(body.getBytes("UTF-8"));
                        os.close();
                    }
                    int code = c.getResponseCode();
                    String loc = c.getHeaderField("Location");
                    if (code >= 301 && code <= 308 && code != 304 && loc != null) {
                        URL to = new URL(new URL(url), loc);
                        if (!"127.0.0.1".equals(to.getHost()) && !"localhost".equals(to.getHost())) {
                            out.append("redirect to ").append(to.getHost());
                            return -1;
                        }
                        url = to.toString();
                        continue;
                    }
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    if (in != null) {
                        ByteArrayOutputStream b = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0 && b.size() < 512 * 1024) {
                            b.write(buf, 0, n);
                        }
                        in.close();
                        out.append(new String(b.toByteArray(), "UTF-8"));
                    }
                    return code;
                } catch (Exception e) {
                    out.append(e.toString());
                    return -1;
                } finally {
                    if (c != null) {
                        c.disconnect();
                    }
                }
            }
            out.append("too many redirects");
            return -1;
        }
    }
}
