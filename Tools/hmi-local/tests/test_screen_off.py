from pathlib import Path
import shutil,subprocess,tempfile,unittest
SRC=Path(__file__).resolve().parents[1]/'overlay/performance/src/moi3/performance'
@unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
class ScreenOffTest(unittest.TestCase):
 def test_mode_and_calls_with_a_model_of_the_factory(self):
  with tempfile.TemporaryDirectory() as t:
   p=Path(t);h=p/'ScreenOffProof.java'
   h.write_text(r'''package moi3.performance;

/** Drives ScreenOffMode against a model of the factory power management, 10 ms per tick. */
public final class ScreenOffProof {
    static int fails, oks;

    static class Factory implements ScreenOffMode.Display {
        boolean mode, lit = true, deaf; int reasons, power = 1, popups, saved; long timer = -1, now = 1000, next;
        int ons, toggles; String number, name; int callState;
        final ScreenOffCalls calls = new ScreenOffCalls();

        void backlight(boolean on) { if (on && !lit) ons++; lit = on; }
        void awake(int r) { reasons |= r; if (!mode) return; timer = -1; if (power == 1 || power == 7) backlight(true); }
        void asleep(int r) { reasons &= ~r; if (mode && reasons == 0) timer = now + (r == 4 ? 8000 : 10000); }
        void popups(int n) { if (n > popups) awake(8); else asleep(8); popups = n; }
        /** The interceptor encloses the factory's handling. */
        void power(int p) {
            if (ScreenOffMode.state == ScreenOffMode.ON) ScreenOffMode.powerChanging(p, now);
            power = p; awake(32); asleep(32);
            ScreenOffMode.powerChanged();
        }
        public boolean mode() { return mode; }
        public boolean lit() { return lit; }
        public boolean waiting() { return timer >= 0; }
        public int reasons() { return reasons; }
        public int power() { return power; }
        public void handGone() { asleep(4); }
        public void messageGone() { asleep(8); }
        public void mute(boolean on) { mode = !on; }
        public void quiet(boolean on) { if (on && popups != 1000) { saved = popups; popups = 1000; } else if (!on && popups == 1000) popups = saved; }
        public int call(long at) { calls.begin(); if (callState != 0) calls.add("1", callState, 0, number, name, at); return calls.end(); }
        public void toggle() { toggles++; if (deaf) return; mode = !mode; if (mode) asleep(256); else timer = -1; }
        public void dark() { if (timer >= 0) { timer = -1; lit = false; } }
        public void wake() { awake(2); }
        public void wakeEnd() { asleep(2); }

        void run(long millis) {
            for (long end = now + millis; now < end; now += 10) {
                if (timer >= 0 && now >= timer) dark();
                if (ScreenOffMode.state != ScreenOffMode.IDLE && now >= next) { ScreenOffMode.step(now); next = now + ScreenOffMode.pause(now); }
            }
        }
        void finger(boolean down) { if (down) awake(4); ScreenOffMode.touch(down, now); next = now; }
        /** A tap on the button; the hand stays in front of the display for two more seconds. */
        void tap() { finger(true); run(80); ScreenOffMode.start(now); run(20); finger(false); }
        void call(int state, String number, String name) { callState = state; this.number = number; this.name = name; }
    }
    static Factory fresh() {
        ScreenOffMode.stop();
        Factory f = new Factory(); ScreenOffMode.display = f; ScreenOffMode.touch(false, 0); return f;
    }
    static Factory dark() { Factory f = fresh(); f.tap(); f.run(3000); f.asleep(4); f.run(12000); f.ons = 0; check("dark before the case", !f.lit && f.mode); return f; }
    static void check(String what, boolean ok) { if (ok) oks++; else { fails++; System.out.println("FAILED " + what); } }

    /** Power state, then the call list, then the call window, as in the car. */
    static void begin(Factory f, int state, String number, String name) { f.power(7); f.run(500); f.call(state, number, name); f.run(300); f.popups(1); }
    static void end(Factory f) { f.call(0, null, null); f.popups(0); f.run(200); f.power(1); }

    public static void main(String[] args) {
        Factory f = fresh(); f.tap(); f.run(400);
        check("dark right after the tap", !f.lit && f.mode && f.toggles == 1);
        f.asleep(4); f.awake(4); f.run(500);
        check("the hand that tapped does not wake it", !f.lit);

        f = fresh(); f.tap(); f.tap(); f.tap(); f.run(3000);
        check("extra taps do no harm", f.toggles % 2 == 1 ? !f.lit && f.mode : f.lit && !f.mode);

        f = dark(); f.awake(4); f.run(1000); check("a hand wakes it", f.lit);
        f.asleep(4); f.run(9000); check("dark again after the hand", !f.lit && f.mode);

        f = dark(); f.finger(true); f.run(100); f.finger(false); f.asleep(4); f.run(30000);
        check("a touch ends the mode", f.lit && !f.mode && ScreenOffMode.state == ScreenOffMode.IDLE);

        f = dark(); f.popups(1); f.run(200); check("a message wakes it", f.lit);
        f.popups(0); f.run(11000); check("dark after the message", !f.lit);

        f = dark(); f.awake(16); f.run(60000); check("on for as long as the camera is open", f.lit);
        f.asleep(16); f.run(11000); check("dark after the camera", !f.lit);

        f = fresh(); f.awake(16); f.tap(); f.run(5000); check("camera open while tapping: stays on", f.lit);

        for (String number : new String[] {"10000000", "", null}) {
            f = dark(); begin(f, 4, number, ""); f.run(30000); f.popups(0); f.run(300); f.popups(1); f.run(20000); end(f); f.run(20000);
            check("voice message " + number + " never lights it", f.ons == 0 && !f.lit && f.mode);
            f.popups(1); f.run(200); check("a message after it does", f.lit);
        }
        f = dark(); begin(f, 4, "10000000", ""); f.run(5000); f.awake(4); f.run(300); check("a hand still wakes it during a voice message", f.lit);
        f.asleep(4); f.run(9000); check("dark again", !f.lit); f.awake(16); f.run(20000); check("the camera too", f.lit);

        f = dark(); f.call(4, "10000000", ""); f.awake(8); f.run(700); check("lit anyway by a voice message: dark at once", !f.lit);

        f = dark(); begin(f, 3, "0123456", "A"); f.run(300); check("a ringing call wakes it", f.lit);
        f.call(4, "0123456", "A"); f.popups(0); f.run(120000); check("on during the whole call", f.lit);
        end(f); f.run(11000); check("dark after the call", !f.lit && f.mode);

        f = dark(); begin(f, 3, "", ""); f.run(300); check("a withheld number rings: on", f.lit);
        f.call(4, "", ""); f.popups(0); f.run(60000); check("and stays on when answered", f.lit); end(f);

        f = dark(); begin(f, 1, "0123456", ""); f.run(300); check("an outgoing call wakes it", f.lit);
        f = dark(); begin(f, 1, "", ""); f.run(5000); check("dialling without a number is taken for a real call", f.lit);
        f = dark(); begin(f, 4, "", ""); f.run(300); f.call(4, "0123456", ""); f.run(300); check("a number that comes later wakes it", f.lit);
        f = dark(); f.power(7); f.run(3000); check("dark while waiting for the call", !f.lit); f.run(1500); check("no call at all: on, as the factory", f.lit);
        f.run(11000); check("and dark again", !f.lit);

        f = fresh(); begin(f, 4, "0123456", "A"); f.tap(); f.run(3000); check("dark during a call on request", !f.lit);
        f.run(60000); check("stays dark", !f.lit); f.ons = 0; end(f); f.run(1000); check("the end of that call does not light it", f.ons == 0);
        f = dark(); begin(f, 3, "0123456", "A"); f.run(2000); f.tap(); f.run(3000); check("tap during a call that woke it", !f.lit); end(f);

        f = dark(); begin(f, 3, "0123456", "A"); f.finger(true); f.run(100); f.finger(false); f.run(5000); end(f); f.asleep(4); f.run(30000);
        check("a touch during a call ends the mode", f.lit && !f.mode && (f.reasons & 2) == 0);

        f = dark(); ScreenOffMode.powerChanging(7, f.now); check("muted", !f.mode); f.run(1500); check("a lost power state does not leave the mode hidden", f.mode);

        f = fresh(); f.deaf = true; f.tap(); f.run(20000); check("gives up", ScreenOffMode.state == ScreenOffMode.IDLE && f.lit);

        for (String n : new String[] {"10000000", "+100000000", " 1000000 "}) check("placeholder " + n, ScreenOffCalls.placeholder(n));
        for (String n : new String[] {"100000", "110", "112", "10000001", "", null}) check("no placeholder " + n, !ScreenOffCalls.placeholder(n));
        System.out.println(oks + " ok, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
''')
   out=p/'out';out.mkdir()
   subprocess.run(['javac','--release','8','-encoding','UTF-8','-nowarn','-d',str(out),str(h),str(SRC/'ScreenOffMode.java'),str(SRC/'ScreenOffCalls.java')],check=True)
   r=subprocess.run(['java','-cp',str(out),'moi3.performance.ScreenOffProof'],capture_output=True,text=True)
   self.assertEqual(r.returncode,0,r.stdout+r.stderr[-3000:])
   print(r.stdout.strip())
if __name__=='__main__':unittest.main()
