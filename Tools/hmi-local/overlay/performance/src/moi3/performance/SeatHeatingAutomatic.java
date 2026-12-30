package moi3.performance;

/**
 * The decision, free of threads and clocks (tests drive step() directly).
 *
 * Once per ignition cycle: ignition on -> outside temperature seen twice and cold enough -> every chosen front seat whose
 * heating is certainly off gets the chosen level. A passenger seat set to "when belted" waits for the belt until the
 * window ends. The steering wheel is an optional third heater with the same rules. Afterwards nothing is switched on until
 * the ignition was off again. A heater switched on here can be switched off after a chosen time, but only while it still
 * runs on the level set here: any other state means the driver changed it, and the driver's own setting always wins.
 * Anything unclear (no temperature, state not readable, seat locked) = do nothing.
 */
final class SeatHeatingAutomatic {
    /** What happened in this start: a translation key with its value, or one such pair per front seat. */
    static final class Outcome {
        final String key;
        final Object value;
        final Outcome driver, passenger;

        Outcome(String key, Object value) {
            this(key, value, null, null);
        }

        Outcome(String key, Object value, Outcome driver, Outcome passenger) {
            this.key = key;
            this.value = value;
            this.driver = driver;
            this.passenger = passenger;
        }

        public String toString() {
            return driver == null && passenger == null ? key + (value == null ? "" : " " + value)
                    : "driver " + driver + (passenger == null ? "" : ", passenger " + passenger);
        }
    }

    /** Everything the engine needs from outside. */
    interface Host {
        void log(String s);

        /** Survives an HMI restart: "this drive is done" and the running switch-off timers, 0 = cleared. */
        void mark(long wallMs, String timers);

        long mark();

        String timers();

        /** 1 ignition on, 0 off, -1 not known here (then the vehicle service is asked) */
        int ignition();
    }

    static final long POLL_WAIT = 10000L, POLL_CHECK = 5000L, POLL_DONE = 30000L, POLL_BROKEN = 60000L;
    /** give up this long after ignition on (or after switching the feature on) */
    static final long WINDOW = 5 * 60000L;
    /** an HMI restart within this time belongs to the same drive */
    static final long SAME_DRIVE = 12 * 60000L, MARK_EVERY = 5 * 60000L;
    /** a smaller jump of the wall clock is the clock or time zone being set while driving, not a sleeping radio */
    static final long CLOCK_SET = 3 * 3600000L;
    private static final int WAIT = 0, CHECK = 1, DONE = 2;
    private static final int DRIVER = 0, PASSENGER = 1, WHEEL = 2, HEATERS = 3;
    private static final int OFF_TRIES = 3;
    private static final long SETTLE = 25000L;

    private final SeatHeatingService rsi;
    private final Host host;
    private int phase = WAIT, offSeen, failures;
    private boolean firstStart = true, wasOn, cold;
    private long since, markedAt, lastMono, lastWall;
    private double lastTemp = Double.NaN;
    private final SeatHeatingService.Seat[] base = new SeatHeatingService.Seat[HEATERS];
    private final boolean[] settled = new boolean[HEATERS];
    /** seats switched in this start whose new state has not been read back yet */
    private final SeatHeatingService.Seat[] verify = new SeatHeatingService.Seat[HEATERS];
    private final Outcome[] did = new Outcome[HEATERS];
    /** switch-off timers: level set here (0 = no timer), when it was set, failed attempts */
    private final int[] timed = new int[HEATERS], tries = new int[HEATERS];
    private final long[] onSince = new long[HEATERS];
    private String lastProblem = "", lastLook = "";

    /** shown in the menu */
    volatile Outcome result = new Outcome("seat.result.waiting", null), wheelResult = result;
    volatile double temp = Double.NaN;
    volatile SeatHeatingService.Seat driver, passenger, wheel;
    /** front passenger belt as last read: 1 locked, 0 unlocked, -1 not readable */
    volatile int belt = -1;

    SeatHeatingAutomatic(SeatHeatingService rsi, Host host) {
        this.rsi = rsi;
        this.host = host;
    }

    /** One look at the car for the open settings page, changes nothing. */
    void look() {
        int ign = ignition();
        String p1 = rsi.problem;
        rsi.problem = "";
        double t = rsi.outside();
        temp = t;
        SeatHeatingService.Seat[] s = rsi.seats();
        driver = s[0];
        passenger = s[1];
        String p2 = rsi.problem;
        rsi.problem = "";
        belt = rsi.passengerBelt();
        String p3 = rsi.problem;
        wheel = rsi.wheel();
        String seen = "ignition=" + ign + " outside=" + t + " driver=" + s[0] + " passenger=" + s[1]
                + " wheel=" + (rsi.noWheel ? "none" : String.valueOf(wheel)) + " passengerBelt=" + belt + (belt < 0 ? " (" + p3 + ")" : "")
                + (rsi.factoryAuto ? " factory-automatic=yes" : "") + (p1.isEmpty() && p2.isEmpty() ? "" : " problem=" + p1 + " / " + p2);
        if (!seen.equals(lastLook)) {
            lastLook = seen;
            host.log(seen);
        }
    }

    /** Returns the pause until the next step in ms. mono = monotonic ms, wall = clock ms. */
    long step(SeatHeatingPreferences c, long mono, long wall) {
        if (!c.automatic) {
            wasOn = false;
            forgetTimers();
            if (phase == CHECK) {
                phase = WAIT;
            }
            return Long.MAX_VALUE;
        }
        if (phase == DONE && slept(mono, wall)) {
            phase = WAIT;
            forgetTimers();
            host.mark(0, "");
            host.log("time gap, taken as a new start");
        }
        lastMono = mono;
        lastWall = wall;
        if (!wasOn) {
            wasOn = true;
            if (phase == WAIT) {
                say(new Outcome("seat.result.waiting", null));
            }
        }
        int ign = ignition();
        if (ign < 0) {
            failures++;
            note(rsi.problem);
            if (failures == 6 && phase != DONE) {
                say(new Outcome("seat.result.noService", null));
            }
            if (phase == CHECK) {
                if (mono - since > WINDOW) {
                    finish(new Outcome("seat.result.noService", null), wall, mono);
                }
                return POLL_CHECK;
            }
            return failures < 6 ? POLL_WAIT : POLL_BROKEN;
        }
        failures = 0;
        if (ign == 0) {
            // two looks: a short drop while the engine is cranked is not a new start
            if (phase != WAIT && ++offSeen >= 2) {
                phase = WAIT;
                forgetTimers();
                host.mark(0, "");
                host.log("ignition off, ready for the next start");
            }
            firstStart = false;
            return POLL_WAIT;
        }
        offSeen = 0;
        if (phase == WAIT) {
            boolean first = firstStart;
            firstStart = false;
            long age = wall - host.mark();
            if (first && age >= 0 && age < SAME_DRIVE) {
                host.log("ignition on, but this drive was already handled " + age / 1000 + " s ago (HMI restart)");
                resumeTimers(host.timers(), age, mono);
                finish(new Outcome("seat.result.done", null), wall, mono);
                return POLL_DONE;
            }
            phase = CHECK;
            since = mono;
            lastTemp = Double.NaN;
            cold = false;
            forgetTimers();
            for (int i = 0; i < HEATERS; i++) {
                base[i] = null;
                settled[i] = !wanted(i, c);
                verify[i] = null;
                did[i] = null;
            }
            say(new Outcome("seat.result.checking", null));
            host.log("ignition on: limit " + c.limit + " °C, level " + c.level + ", passenger " + c.passenger
                    + (c.wheel ? ", wheel level " + c.wheelLevel : "") + ", off after " + c.seatOff + "/" + c.wheelOff + " min");
        }
        confirm();
        if (runTimers(c, mono)) {
            mark(wall, mono);
        }
        if (phase == DONE) {
            if (mono - markedAt >= MARK_EVERY) {
                mark(wall, mono);
            }
            return POLL_DONE;
        }
        return check(c, mono, wall);
    }

    /** No key state from the car: the climate unit itself locks the seats with the reason KL15 while the ignition is off. */
    private int ignition() {
        rsi.problem = "";
        int ign = host.ignition();
        if (ign >= 0) {
            return ign;
        }
        ign = rsi.ignition();
        if (ign < 0 && "no keyState".equals(rsi.problem)) {
            for (SeatHeatingService.Seat s : rsi.seats()) {
                if (s != null && s.restriction != null && s.restriction.contains("KL15")) {
                    return 0;
                }
                if (s != null && s.known && s.restriction == null) {
                    return 1;
                }
            }
        }
        return ign;
    }

    /**
     * The radio slept, or the automatic was off for a while, since the last step: "ignition off" may have been missed.
     * A jump of more than 30 days is the clock being set, not a pause.
     */
    private boolean slept(long mono, long wall) {
        long ran = mono - lastMono, jump = wall - lastWall - ran;
        return ran > SAME_DRIVE || jump > CLOCK_SET && jump < 30L * 86400000L;
    }

    private long check(SeatHeatingPreferences c, long mono, long wall) {
        boolean late = mono - since > WINDOW;
        for (int i = PASSENGER; i < HEATERS; i++) {
            if (!settled[i] && !wanted(i, c)) {
                settle(i, null);
            }
        }
        // the seats first: the state right after the start is what "the driver changed something" is measured against
        SeatHeatingService.Seat[] s = java.util.Arrays.copyOf(rsi.seats(), HEATERS);
        if (!settled[WHEEL]) {
            s[WHEEL] = rsi.wheel();
            if (rsi.noWheel) {
                settle(WHEEL, null);
            }
        }
        for (int i = 0; i < HEATERS; i++) {
            if (settled[i] || s[i] == null || !s[i].known) {
                continue;
            }
            if (s[i].on) {
                settle(i, kept(s[i]));
            } else if (base[i] == null) {
                base[i] = s[i];
            }
        }
        if (allSettled()) {
            finish(null, wall, mono);
            return POLL_DONE;
        }
        double t = rsi.outside();
        temp = t;
        double prev = lastTemp;
        lastTemp = t;
        // "cold" is decided once per start: a seat still waiting for its belt is not judged by a later temperature
        if (!cold && (Double.isNaN(t) || Double.isNaN(prev) || Math.abs(t - prev) > 2)) {
            if (Double.isNaN(t)) {
                note(rsi.problem);
            }
            if (late) {
                finish(new Outcome("seat.result.noTemperature", null), wall, mono);
                return POLL_DONE;
            }
            return POLL_CHECK;
        }
        if (!cold && t > c.limit) {
            finish(new Outcome("seat.result.warm", rounded(t)), wall, mono);
            return POLL_DONE;
        }
        cold = true;
        for (int i = 0; i < HEATERS; i++) {
            if (settled[i]) {
                continue;
            }
            if (base[i] == null || s[i] == null || !s[i].known || s[i].restriction != null) {
                if (s[i] != null && s[i].restriction != null) {
                    note(name(i) + " restricted: " + s[i].restriction);
                } else if (s[i] == null || !s[i].known) {
                    note(name(i) + " not readable: " + s[i] + " " + rsi.problem);
                }
                if (late) {
                    settle(i, new Outcome(s[i] != null && s[i].restriction != null ? "seat.result.locked" : "seat.unknown", null));
                }
                continue;
            }
            if (i == PASSENGER && c.passenger == SeatHeatingPreferences.PASSENGER_BELTED) {
                rsi.problem = "";
                belt = rsi.passengerBelt();
                if (belt < 0) {
                    note("passenger belt not readable: " + rsi.problem);
                }
                if (belt != 1) {
                    if (late) {
                        settle(i, new Outcome(belt == 0 ? "seat.result.notBelted" : "seat.result.noBelt", null));
                    }
                    continue;
                }
            }
            heat(i, s[i], i == WHEEL ? c.wheelLevel : c.level, t, mono);
            // An HMI restart while another heater still waits must not switch this one a second time.
            if (settled[i]) {
                mark(wall, mono);
            }
        }
        if (allSettled()) {
            finish(null, wall, mono);
            return verify[DRIVER] != null || verify[PASSENGER] != null || verify[WHEEL] != null ? POLL_CHECK : POLL_DONE;
        }
        return POLL_CHECK;
    }

    /** One look a few seconds after switching: did the car take it? Only reported, never repeated (it may be the driver's hand). */
    private void confirm() {
        for (int i = 0; i < HEATERS; i++) {
            if (verify[i] == null) {
                continue;
            }
            SeatHeatingService.Seat s = again(i, verify[i]);
            verify[i] = null;
            host.log(name(i) + " read back: " + s);
            if (s != null && s.known && !s.on) {
                later(i, new Outcome("seat.result.offAgain", null));
            }
        }
    }

    // ------------------------------------------------------------------ switch off after a time

    /** Only heaters switched on in this start. Returns true if a timer ended, so the drive marker is written again. */
    private boolean runTimers(SeatHeatingPreferences c, long mono) {
        boolean changed = false;
        SeatHeatingService.Seat[] all = null;
        for (int i = 0; i < HEATERS; i++) {
            if (timed[i] == 0) {
                continue;
            }
            int minutes = i == WHEEL ? c.wheelOff : c.seatOff;
            if (minutes == 0) {
                timed[i] = 0;
                changed = true;
                continue;
            }
            if (mono - onSince[i] < SETTLE) {
                continue; // the car may need a moment to report the new level
            }
            if (i != WHEEL && all == null) {
                all = rsi.seats();
            }
            SeatHeatingService.Seat s = i == WHEEL ? rsi.wheel() : all[i];
            if (s == null || !s.known) {
                continue; // not readable now, next round
            }
            if (!s.on || s.level != timed[i]) {
                host.log(name(i) + " changed by hand (" + s + "), stays as it is");
                timed[i] = 0;
                changed = true;
                continue;
            }
            if (mono - onSince[i] < minutes * 60000L || s.restriction != null) {
                continue;
            }
            int code = rsi.off(s);
            boolean ok = code >= 200 && code < 300;
            host.log(name(i) + " -> off after " + minutes + " min (http " + code + ")" + (ok ? "" : " " + rsi.problem));
            if (ok) {
                later(i, new Outcome("seat.result.timed", minutes));
            }
            if (ok || ++tries[i] >= OFF_TRIES) {
                timed[i] = 0;
                changed = true;
            }
        }
        return changed;
    }

    private void forgetTimers() {
        for (int i = 0; i < HEATERS; i++) {
            timed[i] = tries[i] = 0;
        }
    }

    /** One entry per timer: heater:level:ms since it was switched on. Independent of the clock being set. */
    private String timers(long mono) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < HEATERS; i++) {
            if (timed[i] != 0) {
                b.append(b.length() == 0 ? "" : " ").append(i).append(':').append(timed[i]).append(':').append(mono - onSince[i]);
            }
        }
        return b.toString();
    }

    private void resumeTimers(String text, long age, long mono) {
        forgetTimers();
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            for (String entry : text.split(" ")) {
                String[] p = entry.split(":");
                int i = Integer.parseInt(p[0]), level = Integer.parseInt(p[1]);
                long ran = Long.parseLong(p[2]);
                if (i >= 0 && i < HEATERS && level > 0 && level <= 10 && ran >= 0) {
                    timed[i] = level;
                    onSince[i] = mono - ran - age;
                }
            }
            host.log("switch-off timers continued: " + text);
        } catch (RuntimeException e) {
            forgetTimers();
            host.log("switch-off timers not readable: " + text);
        }
    }

    private void mark(long wall, long mono) {
        markedAt = mono;
        host.mark(wall, timers(mono));
    }

    // ------------------------------------------------------------------ helpers

    private static boolean wanted(int i, SeatHeatingPreferences c) {
        return i == DRIVER || (i == PASSENGER ? c.passenger != SeatHeatingPreferences.PASSENGER_NEVER : c.wheel);
    }

    private static String name(int i) {
        return i == DRIVER ? "left seat" : i == PASSENGER ? "right seat" : "steering wheel";
    }

    private SeatHeatingService.Seat again(int i, SeatHeatingService.Seat s) {
        return i == WHEEL ? rsi.wheel(s) : rsi.seat(s.id);
    }

    private static Outcome kept(SeatHeatingService.Seat s) {
        return s.plain ? new Outcome("common.on", null) : new Outcome("seat.result.kept", s.level);
    }

    private boolean allSettled() {
        return settled[DRIVER] && settled[PASSENGER] && settled[WHEEL];
    }

    /** The same text for the seats and the steering wheel. */
    private void say(Outcome text) {
        result = wheelResult = text;
    }

    private void sayEach() {
        result = new Outcome("seat.result.seats", null, did[DRIVER], did[PASSENGER]);
        wheelResult = did[WHEEL] == null ? new Outcome("common.off", null) : did[WHEEL];
    }

    /** Something changed after switching on. While a heater still waits, finish() builds the text from did[]. */
    private void later(int i, Outcome what) {
        did[i] = what;
        if (phase == DONE && did[DRIVER] != null) {
            sayEach();
        }
    }

    /** One attempt per seat and start. The state is read again right before, so a press on the seat button in between wins. */
    private void heat(int i, SeatHeatingService.Seat seen, int level, double t, long mono) {
        SeatHeatingService.Seat now = again(i, seen);
        if (now == null || !now.known || now.restriction != null) {
            return; // next round
        }
        if (now.on) {
            settle(i, kept(now));
            return;
        }
        int lv = Math.max(Math.max(1, now.min), Math.min(now.max, level));
        int code = i == WHEEL ? rsi.heatWheel(now, lv) : rsi.heat(now.id, lv);
        boolean ok = code >= 200 && code < 300;
        host.log(name(i) + " -> level " + lv + " at " + t + " °C (http " + code + ")" + (ok ? "" : " " + rsi.problem));
        verify[i] = ok ? now : null;
        if (ok) {
            timed[i] = lv;
            tries[i] = 0;
            onSince[i] = mono;
        }
        settle(i, !ok ? new Outcome("vehicle.status.rejected", null) : now.plain ? new Outcome("common.on", null) : new Outcome("seat.result.on", lv));
    }

    private void settle(int i, Outcome what) {
        settled[i] = true;
        did[i] = what;
    }

    /** text = why nothing more is done, null = tell what happened to each heater. */
    private void finish(Outcome text, long wall, long mono) {
        phase = DONE;
        offSeen = 0;
        mark(wall, mono);
        if (text == null) {
            sayEach();
        } else {
            say(text);
        }
        host.log("done for this start: " + result + (wheelResult == result ? "" : ", wheel " + wheelResult));
    }

    private void note(String p) {
        if (p != null && !p.isEmpty() && !p.equals(lastProblem)) {
            lastProblem = p;
            host.log("waiting: " + p);
        }
    }

    /** One decimal; the translation formats it for the selected language. */
    static double rounded(double t) {
        return Math.round(t * 10) / 10.0;
    }
}
