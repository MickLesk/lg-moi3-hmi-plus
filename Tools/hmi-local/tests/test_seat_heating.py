from pathlib import Path
import shutil,subprocess,tempfile,unittest
SRC=Path(__file__).resolve().parents[1]/'overlay/performance/src/moi3/performance'
@unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
class SeatHeatingTest(unittest.TestCase):
 def test_preferences_support_and_automatic_with_a_fake_vehicle(self):
  with tempfile.TemporaryDirectory() as t:
   p=Path(t);h=p/'SeatHeatingProof.java';data=p/'data';data.mkdir()
   h.write_text(r'''package moi3.performance;
import java.nio.file.*;
import java.util.*;

/** Drives SeatHeatingAutomatic.step() against a fake vehicle service. */
public final class SeatHeatingProof {
    static int fails, oks;

    static class Car implements SeatHeatingService.Http, SeatHeatingAutomatic.Host {
        String key = "[\"keyContact\",\"ignition\"]";
        Double temp = 2.0; String tempUnit = "C", tempRestr;
        String[] sp = {"off", "off"}; Integer[] lv = {1, 1}; String[] restr = {null, null};
        boolean down, deaf; int postCode = 200; Runnable beforeSingleRead;
        long mark; List<String> posts = new ArrayList<>(), logs = new ArrayList<>();
        long mono = 1000, wall = 1798000000000L;
        SeatHeatingAutomatic e = new SeatHeatingAutomatic(new SeatHeatingService(this), this);
        SeatHeatingPreferences c = cfg(true, 5, 2, false);

        String vc(int i) {
            return "{\"id\":\"lv" + i + "\"," + (lv[i] == null ? "" : "\"currentValue\":" + lv[i] + ",") + (sp[i] == null ? "" : "\"specialState\":\"" + sp[i] + "\",")
                    + (restr[i] == null ? "" : "\"restrictionReason\":{\"id\":\"x\",\"name\":\"" + restr[i] + "\"},") + "\"minValue\":0.0,\"maxValue\":3.0,\"resolution\":1}";
        }
        public int call(String m, String p, String body, StringBuilder out) {
            if (down) { out.append("refused"); return -1; }
            if (m.equals("POST")) {
                posts.add(p.substring(p.lastIndexOf('/') + 1) + body);
                if (postCode == 200 && !deaf) { int i = p.endsWith("0") ? 0 : 1; if (body.contains("off")) sp[i] = "off"; else { sp[i] = "on"; lv[i] = body.charAt(16) - '0'; } }
                return postCode;
            }
            String d;
            if (p.startsWith("/vehicleinformation/vehicleData")) d = "[{\"id\":\"v\"" + (key == null ? "" : ",\"keyState\":" + key) + "}]";
            else if (p.startsWith("/vehicleinformation/environments")) d = "[{\"id\":\"e\",\"outsideTemperature\":{\"id\":\"t\",\"uri\":\"/vehicleinformation/valueIndications/t\"}}]";
            else if (p.startsWith("/vehicleinformation/valueIndications/t")) d = "{\"id\":\"t\"," + (temp == null ? "" : "\"currentValue\":" + temp + ",") + (tempRestr == null ? "" : "\"restrictionReason\":{\"name\":\"" + tempRestr + "\"},") + "\"unitTemperature\":\"" + tempUnit + "\"}";
            else if (p.startsWith("/hvac/rows")) d = "[{\"id\":\"r2\",\"location\":\"rearRow\"},{\"id\":\"r1\",\"location\":\"frontRow\"}]";
            else if (p.startsWith("/hvac/zones")) d = "[{\"id\":\"z9\",\"location\":\"leftSide\",\"memberOfRow\":{\"id\":\"r2\"},\"seatClimatisationSetup\":{\"id\":\"rear\"}},"
                    + "{\"id\":\"z0\",\"location\":\"leftSide\",\"memberOfRow\":{\"id\":\"r1\"},\"seatClimatisationSetup\":{\"id\":\"s0\"}},{\"id\":\"z1\",\"location\":\"rightSide\",\"memberOfRow\":{\"id\":\"r1\"},\"seatClimatisationSetup\":{\"id\":\"s1\"}}]";
            else if (p.startsWith("/hvac/seats/s")) { int i = p.charAt(13) - '0'; d = "{\"id\":\"s" + i + "\",\"seatHeatingLevel\":" + vc(i) + "}"; }
            else if (p.startsWith("/hvac/valueControls/lv")) { if (beforeSingleRead != null) { beforeSingleRead.run(); beforeSingleRead = null; } d = vc(p.charAt(22) - '0'); }
            else { out.append("404 " + p); return 404; }
            out.append("{\"status\":\"ok\",\"data\":").append(d).append("}");
            return 200;
        }
        public void log(String s) { logs.add(s); }
        public void mark(long w) { mark = w; }
        public long mark() { return mark; }
        int known = -1;
        public int ignition() { return known; }
        Car run(long ms) {
            long end = mono + ms;
            while (mono < end) { long p = e.step(c, mono, wall); p = Math.min(p, end - mono); mono += p; wall += p; }
            return this;
        }
        void restart() { e = new SeatHeatingAutomatic(new SeatHeatingService(this), this); }
        void drive(boolean on) { key = on ? "[\"ignition\"]" : "[]"; }
    }

    static class Wheel implements SeatHeatingAutomatic.Wheel {
        int level, refuse; boolean missing, silent; List<Integer> sent = new ArrayList<>();
        public SeatHeatingService.Seat read() {
            if (missing || silent) return null;
            SeatHeatingService.Seat s = new SeatHeatingService.Seat(); s.known = true; s.max = 3; s.level = level; s.on = level > 0; return s;
        }
        public boolean set(int l) { sent.add(l); if (refuse-- > 0) return false; level = l; return true; }
        public boolean missing() { return missing; }
    }
    static Car car(Wheel w, SeatHeatingPreferences c) {
        Car k = new Car(); k.e = new SeatHeatingAutomatic(new SeatHeatingService(k), k, w); k.c = c; return k;
    }
    static final String OFF = "lv0{\"specialState\":\"off\"}";
    static final long MIN = 60000;

    static void steeringAndTimer() {
        SeatHeatingPreferences c = cfg(true, 5, 2, false).withSteering(true).withSteeringLevel(3).withSeatOff(20).withSteeringOff(15);
        Wheel w = new Wheel(); Car k = car(w, cfg(true, 5, 2, false)); k.run(60 * MIN);
        is("wheel and timer off by default", w.sent + "" + k.posts, "[]" + L2);
        w = new Wheel(); k = car(w, c); k.run(MIN);
        is("cold: seat and wheel", w.sent + "" + k.posts + k.e.result, "[3]" + L2 + "driver seat.result.on 2, wheel seat.result.on 3");
        k.run(13 * MIN); is("14 min: both still on", w.sent + "" + k.posts.size(), "[3]1");
        k.run(3 * MIN); is("17 min: wheel off, seat on", w.sent + "" + k.posts.size(), "[3, 0]1");
        k.run(5 * MIN); is("22 min: seat off once", k.posts.size() + k.posts.get(1) + k.e.result, "2" + OFF + "driver seat.result.off 20, wheel seat.result.off 15");
        k.run(60 * MIN); is("then nothing more", w.sent + "" + k.posts.size(), "[3, 0]2");
        w = new Wheel(); k = car(w, c); k.temp = 9.0; k.run(60 * MIN); is("too warm: neither", w.sent + "" + k.posts, "[][]");
        w = new Wheel(); w.level = 1; k = car(w, c); k.run(14 * MIN); is("wheel already on: level kept", w.sent + "" + w.level, "[]1");
        k.run(2 * MIN); is("wheel already on: off after its time", w.sent, "[0]"); k.run(60 * MIN); is("wheel already on: off once", w.sent, "[0]");
        w = new Wheel(); w.level = 3; k = car(w, c); k.temp = 9.0; k.sp[0] = "on"; k.lv[0] = 3; k.run(16 * MIN); is("already on, too warm: wheel off, seat on", w.sent + k.sp[0], "[0]on");
        k.run(6 * MIN); is("already on, too warm: seat off as well", w.level + k.sp[0] + k.posts.size() + k.e.result, "0off1driver seat.result.off 20, wheel seat.result.off 15");
        w = new Wheel(); w.level = 3; k = car(w, c.withSeatOff(0).withSteeringOff(0)); k.sp[0] = "on"; k.run(60 * MIN); is("already on, no time chosen: untouched", w.sent + "" + k.posts, "[][]");
        w = new Wheel(); w.level = 3; k = car(w, c); k.run(5 * MIN); w.level = 2; k.run(60 * MIN); is("already on, changed by hand: stays on", w.sent, "[]");
        w = new Wheel(); k = car(w, c); k.temp = null; k.run(20000); w.level = 3; k.run(60 * MIN); is("on by hand after the start: untouched", w.sent, "[]");
        w = new Wheel(); w.level = 3; k = car(w, c.withSteering(false)); k.run(60 * MIN); is("wheel not included: untouched", w.sent, "[]");
        w = new Wheel(); k = car(w, c); k.run(5 * MIN); w.level = 1; k.lv[0] = 3; k.run(60 * MIN); is("levels changed by hand: stay on", w.sent + "" + k.posts.size(), "[3]1");
        w = new Wheel(); k = car(w, c); k.run(5 * MIN); w.level = 0; k.sp[0] = "off"; k.run(MIN); w.level = 3; k.sp[0] = "on"; k.run(60 * MIN); is("off and on again by hand: stay on", w.sent + "" + k.posts.size(), "[3]1");
        w = new Wheel(); w.missing = true; k = car(w, c); k.run(MIN); is("no heated wheel: seat only", k.posts + "" + k.e.result, L2 + "driver seat.result.on 2, wheel seat.result.locked");
        w = new Wheel(); w.silent = true; k = car(w, c); k.run(10 * MIN); is("wheel not readable: nothing sent", w.sent + "" + k.e.result, "[]driver seat.result.on 2, wheel seat.unknown");
        w = new Wheel(); w.refuse = 2; k = car(w, c); k.run(MIN); is("wheel taken at the third attempt", w.sent + "" + w.level, "[3, 3, 3]3");
        w = new Wheel(); w.refuse = 99; k = car(w, c); k.run(10 * MIN); is("wheel refused: three attempts", w.sent + "" + k.e.result, "[3, 3, 3]driver seat.result.on 2, wheel vehicle.status.rejected");
        k = car(null, cfg(true, 5, 2, false).withSeatOff(5)); k.run(MIN); k.deaf = true; k.run(60 * MIN); is("seat does not switch off: three attempts", k.posts.size(), 4);
        k = car(null, cfg(true, 5, 2, true).withSeatOff(5)); k.run(10 * MIN); is("passenger seat off as well", k.posts.size() + k.sp[0] + k.sp[1], "4offoff");
        // Short stop, the car restores both levels by itself: 10 of 20 and 15 minutes are left over for the new part.
        w = new Wheel(); k = car(w, c); k.run(10 * MIN); k.drive(false); k.run(10 * MIN); k.drive(true); k.run(3 * MIN);
        is("short stop: still on, not switched on again", w.sent + "" + k.posts.size(), "[3]1");
        k.run(4 * MIN); is("short stop: wheel off after the rest", w.sent, "[3, 0]"); k.run(6 * MIN); is("short stop: seat off after the rest", k.posts.size(), 2);
        k = car(null, cfg(true, 5, 2, false).withSeatOff(20)); k.run(10 * MIN); k.drive(false); k.sp[0] = "off"; k.run(10 * MIN); k.drive(true); k.run(10000 - 6000); k.sp[0] = "on"; k.run(9 * MIN);
        is("restored a few seconds late: one start, still on", k.posts.size(), 1); k.run(3 * MIN); is("restored late: off after the rest", k.posts.size() + k.posts.get(1), "2" + OFF);
        w = new Wheel(); k = car(w, c); k.run(10 * MIN); k.drive(false); k.run(45 * MIN); k.drive(true); k.run(60 * MIN);
        is("long stop, on again by the car: full time again, then off", w.sent + "" + k.posts.size() + k.posts.get(1), "[3, 0]2" + OFF);
        w = new Wheel(); k = car(w, c); k.run(5 * MIN); k.c = cfg(false, 5, 2, false); k.run(MIN); k.c = c; k.run(60 * MIN); is("automatic switched off in the menu: stays on", w.sent + "" + k.posts.size(), "[3]1");
    }

    static void fade() {
        SeatHeatingPreferences c = cfg(true, 5, 2, false).withSeatOff(20).withFade(true);
        String on = "\",\"specialState\":\"on\"}";
        Car k = car(null, c); k.run(MIN); is("fade starts at 3", k.sp[0] + k.lv[0], "on3");
        k.run(8 * MIN); is("9 min: 3", k.lv[0], 3); k.run(2 * MIN); is("11 min: 2", k.lv[0], 2);
        k.run(3 * MIN); is("14 min: 2", k.lv[0], 2); k.run(2 * MIN); is("16 min: 1", k.sp[0] + k.lv[0], "on1");
        k.run(3 * MIN); is("19 min: still on", k.sp[0] + k.e.result, "ondriver seat.result.on 1");
        k.run(3 * MIN); is("22 min: off", k.sp[0] + k.e.result, "offdriver seat.result.off 20");
        k.run(60 * MIN); is("three levels and off, no more", k.posts.size(), 4);
        k = car(null, c); k.run(5 * MIN); k.lv[0] = 2; k.run(60 * MIN); is("lower by hand: untouched", k.sp[0] + k.lv[0] + k.posts.size(), "on21");
        k = car(null, c); k.run(12 * MIN); k.lv[0] = 3; k.run(60 * MIN); is("higher by hand: untouched", k.sp[0] + k.lv[0] + k.posts.size(), "on32");
        k = car(null, c); k.run(12 * MIN); k.sp[0] = "off"; k.run(60 * MIN); is("off by hand: stays off", k.sp[0] + k.posts.size(), "off2");
        k = car(null, c.withSeatOff(0)); k.run(60 * MIN); is("no switch-off time: chosen level", k.lv[0] + "" + k.posts.size(), "21");
        k = car(null, c); k.run(MIN); k.deaf = true; k.run(18 * MIN); is("step not taken: three attempts", k.posts.size(), 4);
        k.deaf = false; k.run(3 * MIN); is("step not taken: still switched off", k.sp[0], "off");
        k = car(null, c.withFade(false)); k.run(MIN); k.c = c; k.run(6 * MIN); is("switched on in the drive: never up", k.lv[0], 2); k.run(10 * MIN); is("then down", k.lv[0], 1);
        k = car(null, c); k.run(8 * MIN); k.drive(false); k.run(10 * MIN); k.drive(true); k.run(MIN); is("short stop: still 3", k.lv[0] + "" + k.posts.size(), "31");
        k.run(3 * MIN); is("short stop: goes on with the rest", k.lv[0], 2);
        k = car(null, c.withSeatOff(30).withHigh(5).withMiddle(20)); k.run(4 * MIN); is("own split: 3", k.lv[0], 3); k.run(3 * MIN); is("own split: 2", k.lv[0], 2);
        k.run(17 * MIN); is("own split: still 2", k.lv[0], 2); k.run(3 * MIN); is("own split: rest at 1", k.lv[0], 1); k.run(5 * MIN); is("own split: off", k.sp[0], "off");
        k = car(null, c.withHigh(0)); k.run(MIN); is("no level 3: starts at 2", k.lv[0], 2); k.run(6 * MIN); is("no level 3: then 1", k.lv[0], 1);
        k = car(null, c.withHigh(0).withMiddle(0)); k.run(19 * MIN); is("only level 1", k.lv[0] + "" + k.posts.size(), "11");
        k = car(null, c.withSeatOff(10).withHigh(8).withMiddle(15)); k.run(9 * MIN + 30000); is("cut to the total: no level 1", k.lv[0], 2); k.run(2 * MIN); is("cut to the total: off", k.sp[0], "off");
        k = car(null, c.withSeatOff(10).withHigh(25)); k.run(9 * MIN + 45000); is("level 3 longer than the total", k.sp[0] + k.lv[0], "on3"); k.run(2 * MIN); is("still off at the total", k.sp[0] + k.posts.size(), "off2");
        for (int total : SeatHeatingPreferences.OFF_MINUTES) for (int a : SeatHeatingPreferences.STEP_MINUTES) for (int b : SeatHeatingPreferences.STEP_MINUTES) {
            SeatHeatingPreferences x = c.withSeatOff(total).withHigh(a).withMiddle(b); int last = 3; boolean down = true;
            for (int m = 0; m < total; m++) { int s = x.stage(m * MIN); down &= s <= last && s >= 1; last = s; }
            if (x.minutesAt(3) + x.minutesAt(2) + x.minutesAt(1) != total || x.minutesAt(1) < 0 || !down) is("split " + total + "/" + a + "/" + b, "wrong", "adds up");
        }
        Wheel w = new Wheel(); k = car(w, c.withPassenger(true).withSteering(true).withSteeringLevel(3).withSteeringOff(15)); k.run(12 * MIN);
        is("both seats step down, wheel does not", k.lv[0] + "" + k.lv[1] + w.level, "223");
    }

    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) oks++;
        else { fails++; System.out.println("FAIL " + what + ": got " + got + " want " + want); }
    }
    static final String L2 = "[lv0{\"currentValue\":2,\"specialState\":\"on\"}]";

    static SeatHeatingPreferences cfg(boolean on, int limit, int level, boolean passenger) {
        return SeatHeatingPreferences.DEFAULT.withAutomatic(on).withLimit(limit).withLevel(level).withPassenger(passenger);
    }

    static void preferences(Path dir) throws Exception {
        Path file = dir.resolve("seat-heating.properties");
        SeatHeatingPreferences d = SeatHeatingPreferences.load(file);
        is("factory behaviour without a file", d, SeatHeatingPreferences.DEFAULT);
        is("everything off by default", d.tap || d.hold || d.automatic || d.passenger || d.steering || d.fade || d.seatOff + d.steeringOff > 0, false);
        SeatHeatingPreferences all = new SeatHeatingPreferences(true, true, 800, true, -5, 3, true, true, 1, 20, 15, true, 15, 3);
        all.save(file);
        is("saved and loaded", SeatHeatingPreferences.load(file), all);
        Files.write(file, "tap=true\nlimit=7\nlevel=9\nholdMillis=1\n".getBytes("US-ASCII"));
        is("values outside the choices", SeatHeatingPreferences.load(file), new SeatHeatingPreferences(true, false, 400, false, 8, 3, false));
        Files.write(file, "tap=true\nlimit=cold\n".getBytes("US-ASCII"));
        is("broken file", SeatHeatingPreferences.load(file), SeatHeatingPreferences.DEFAULT);
        try (java.util.stream.Stream<Path> left = Files.list(dir)) { is("no temporary files left", left.count(), 1L); }
    }

    static void support() {
        Car k = new Car(); SeatHeatingService s = new SeatHeatingService(k); s.seats(); is("heated seats", s.unsupported, false);
        k = new Car() { public int call(String m, String p, String body, StringBuilder out) {
            int code = super.call(m, p, body, out);
            if (p.startsWith("/hvac/seats/s")) { out.setLength(0); out.append("{\"status\":\"ok\",\"data\":{\"id\":\"s\"}}"); }
            return code;
        } };
        s = new SeatHeatingService(k); s.seats(); is("both seats without heating", s.unsupported, true);
        k = new Car(); k.down = true; s = new SeatHeatingService(k); s.seats(); is("no service is not no heating", s.unsupported, false);
    }

    public static void main(String[] a) throws Exception {
        preferences(Paths.get(a[0]));
        support();
        steeringAndTimer();
        fade();
        Car k = new Car(); k.run(20000);
        is("cold: driver level 2, factory request", k.posts, L2); is("result text", k.e.result, "driver seat.result.on 2");
        k.sp[0] = "off"; k.run(3600000); is("driver switches off: stays off", k.posts.size(), 1);
        k.drive(false); k.run(120000); k.drive(true); k.run(60000); is("next start: again", k.posts.size(), 2);
        k.drive(false); k.run(29000); k.sp[0] = "off"; k.drive(true); k.run(20000);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.drive(false); k.run(5000); k.drive(true); k.run(600000); is("short key drop: same start", k.posts.size(), 1);
        k = new Car(); k.c = SeatHeatingPreferences.DEFAULT; k.run(600000); is("default off: nothing", k.posts, "[]");
        k.c = cfg(true, 5, 3, true); k.run(60000); is("switched on while driving, both seats", k.posts, "[lv0{\"currentValue\":3,\"specialState\":\"on\"}, lv1{\"currentValue\":3,\"specialState\":\"on\"}]");
        k = new Car(); k.temp = 5.0; k.run(60000); is("exactly the limit counts", k.posts.size(), 1);
        k = new Car(); k.temp = 5.5; k.run(60000); is("too warm", k.posts + "" + k.e.result, "[]seat.result.warm 5.5");
        k.temp = -3.0; k.run(600000); is("gets colder on the way: nothing", k.posts, "[]");
        k = new Car(); k.temp = -0.5; k.run(60000); is("below zero", k.posts, L2);
        k = new Car(); k.temp = 41.0; k.tempUnit = "F"; k.run(60000); is("fahrenheit 41 = 5 C", k.posts.size(), 1);
        k = new Car(); k.temp = 45.0; k.tempUnit = "F"; k.run(60000); is("fahrenheit 45 = 7 C", k.posts.size(), 0);
        k = new Car(); k.temp = null; k.run(900000); is("no temperature: nothing", k.posts + "" + k.e.result, "[]seat.result.noTemperature");
        k = new Car(); k.tempRestr = "ERROR"; k.run(900000); is("temperature with error: nothing", k.posts, "[]");
        k = new Car(); k.temp = null; k.run(60000); k.temp = 1.0; k.run(20000); is("temperature arrives after 1 min", k.posts.size(), 1);
        k = new Car(); k.temp = -40.0; k.run(5000); k.temp = 12.0; k.run(60000); is("start value jumps: not used", k.posts, "[]");
        k = new Car(); k.sp[0] = "on"; k.lv[0] = 1; k.run(60000); is("already on level 1: untouched", k.posts + "" + k.e.result, "[]driver seat.result.kept 1");
        k = new Car(); k.temp = null; k.run(20000); k.sp[0] = "on"; k.lv[0] = 3; k.run(10000); k.sp[0] = "off"; k.temp = 0.0; k.run(60000); is("driver on+off before we decide: untouched", k.posts, "[]");
        final Car q = new Car(); q.beforeSingleRead = () -> { q.sp[0] = "on"; q.lv[0] = 3; }; q.run(60000); is("press in the last moment wins", q.posts, "[]");
        k = new Car(); k.sp[0] = null; k.lv[0] = null; k.run(900000); is("state not readable: nothing", k.posts + "" + k.e.result, "[]driver seat.unknown");
        k = new Car(); k.sp[0] = "auto"; k.run(900000); is("unknown special state: nothing", k.posts, "[]");
        k = new Car(); k.restr[0] = "ENGINE"; k.run(60000); is("locked until engine runs", k.posts, "[]"); k.restr[0] = null; k.run(20000); is("then on", k.posts, L2);
        k = new Car(); k.restr[0] = "ENGINE"; k.run(900000); k.restr[0] = null; k.run(60000); is("locked for 5 min: given up", k.posts, "[]");
        k = new Car(); k.postCode = 403; k.run(900000); is("refused: one try only", k.posts.size() + "" + k.e.result, "1driver vehicle.status.rejected");
        k = new Car(); k.down = true; k.run(900000); is("service down: nothing", k.posts, "[]"); k.down = false; k.run(90000); is("service back", k.posts, L2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.restart(); k.run(600000); is("HMI restart in the same drive: nothing", k.posts.size(), 1);
        k = new Car(); k.run(3600000); k.sp[0] = "off"; k.wall += 60000; k.restart(); k.run(60000); is("HMI restart after 1 h drive: nothing", k.posts.size(), 1);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 8 * 3600000L; k.restart(); k.run(60000); is("radio boot next morning: again", k.posts.size(), 2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 8 * 3600000L; k.run(60000); is("radio slept, no off seen: again", k.posts.size(), 2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 600L * 86400000L; k.run(600000); is("clock set by GPS: nothing", k.posts.size(), 1);
        Car z = new Car(); z.run(60000); z.sp[0] = "off"; SeatHeatingPreferences on = z.c; z.c = SeatHeatingPreferences.DEFAULT; z.e.step(z.c, z.mono, z.wall); z.c = on; z.run(600000); is("off/on in the menu in one drive: nothing", z.posts.size(), 1);
        k = new Car(); k.key = null; k.run(60000); is("no key state, seats free = ignition on", k.posts, L2);
        k = new Car(); k.key = null; k.restr[0] = k.restr[1] = "KL15"; k.run(600000); is("no key state, KL15 lock = off", k.posts, "[]");
        k = new Car(); k.sp[0] = null; k.lv[0] = 0; k.run(60000); is("old style level 0 without special state", k.posts, L2);
        k = new Car(); k.deaf = true; k.run(600000); is("accepted but not taken: said, not repeated", k.posts.size() + "" + k.e.result, "1driver seat.result.offAgain");
        k = new Car(); k.run(60000); is("read back logged", k.logs.contains("left seat read back: level 2 range 0..3"), true);
        k = new Car(); k.e.look(); is("look changes nothing", "" + k.posts + k.e.driver.on + k.e.passenger.on + k.e.temp, "[]falsefalse2.0");
        k = new Car(); k.known = 0; k.run(600000); is("HMI says ignition off: nothing", k.posts, "[]"); k.known = 1; k.key = null; k.run(60000); is("HMI says ignition on", k.posts, L2);
        for (long minutes : new long[] {-60, 60}) {
            k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += minutes * 60000; k.run(600000);
            is("clock change " + minutes + " min while driving: nothing", k.posts.size(), 1);
        }
        System.out.println("Seat heating checks ok=" + oks + " fail=" + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
''',encoding='utf-8')
   files=['SeatHeatingPreferences.java','SeatHeatingJson.java','SeatHeatingService.java','SeatHeatingAutomatic.java']
   subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(p),*[str(SRC/n) for n in files],str(h)],check=True)
   subprocess.run(['java','-Xverify:all','-cp',str(p),'moi3.performance.SeatHeatingProof',str(data)],check=True)
