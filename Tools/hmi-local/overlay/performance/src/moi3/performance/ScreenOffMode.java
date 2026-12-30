package moi3.performance;

/**
 * Decides when to ask the factory for what, see ScreenOff. No threads, no clocks and no factory classes here.
 */
final class ScreenOffMode {
    /** The factory side; the test uses a model of it. Reads are plain field reads, requests are queued events. */
    interface Display {
        boolean mode();
        boolean lit();
        /** The factory is only waiting for its time to go dark: nothing in front of the display, no message. */
        boolean waiting();
        /** Why the factory keeps the display on, see KEY and HAND. */
        int reasons();
        /** Tells the factory that nothing is in front of the display, as its own sensor would. Other reasons stay. */
        void handGone();
        /** The same for a message or a call window. */
        void messageGone();
        /** What the phone reports, see ScreenOffCalls. */
        int call(long now);
        /** Factory power state: 1 on, 7 on during a call. */
        int power();
        /** While muted, the factory does not light the display for a new power state. Factory thread only. */
        void mute(boolean on);
        /** While quiet, a new message or call window does not light the display. */
        void quiet(boolean on);
        void toggle();
        void dark();
        /** Lights the display and keeps it on until wakeEnd(), like a held key. */
        void wake();
        void wakeEnd();
    }

    static final int KEY=2,HAND=4,MESSAGE=8,CAMERA=16;
    private static final int POWER_ON=1,POWER_CALL=7;
    static final int IDLE=0,ARM=1,DARKEN=2,ON=3,END=4;
    /** The hand that just tapped must not wake the display again for WAKE_GUARD; a touch within SAME_TOUCH is still the tap itself. */
    static final long CLEAR=300L,WAKE_GUARD=2500L,SAME_TOUCH=150L,RETRY=1000L,SETTLE=600L,GIVE_UP=30000L,LOST_UP=3000L,
        /** A call has to show up this soon after the power state for calls. */ CALL_DUE=4000L,MUTE_MAX=1000L;
    private static final int MAX_TRIES=5;

    static Display display;
    static volatile int state=IDLE;
    private static long tapAt,fingerAt,since,lastAsk,lastHand,callDue,mutedAt;
    private static int tries;
    private static boolean woken,finger,callAccepted,muted,quiet,wasLit;
    private ScreenOffMode(){}

    static synchronized void start(long now){
        if(state==ARM||state==DARKEN)return; // Already on the way.
        log("tap (mode="+display.mode()+" lit="+display.lit()+" reasons=0x"+Integer.toHexString(display.reasons())+")");
        release();
        callAccepted=display.call(now)!=ScreenOffCalls.NONE; // The driver wants it dark during this call.
        callDue=0;
        tapAt=now;
        go(ARM,now);
    }
    /** Leaves nothing of the factory changed after a failure. */
    static synchronized void stop(){
        state=IDLE;
        try{powerChanged();loud();release();}
        catch(RuntimeException failure){log("stopped: "+failure);}
    }
    /** On the way to dark; the button shows it. */
    static boolean pending(){return state==ARM||state==DARKEN;}

    /** A real finger on the glass, not the hand in front of it. */
    static synchronized void touch(boolean down,long now){
        boolean fresh=down&&(!finger||now-fingerAt>LOST_UP);
        finger=down;
        if(down)fingerAt=now;
        if(fresh&&state!=IDLE&&state!=END&&now-tapAt>SAME_TOUCH){
            log("touched, display stays on");
            long sent=lastAsk;
            go(END,now);
            lastAsk=sent; // A request on its way has to arrive first.
        }
    }
    /** Factory thread, right before it handles a new power state. */
    static synchronized void powerChanging(int next,long now){
        int power=display.power();
        if(state!=ON||display.lit()||!display.mode()||next==power||!call(next)||!call(power))return;
        muted=true;mutedAt=now;
        display.mute(true);
        if(next==POWER_CALL&&!callAccepted){
            callDue=now+CALL_DUE;
            display.quiet(quiet=true);
        }
        ScreenOffMode.class.notifyAll();
    }
    static synchronized void powerChanged(){
        if(!muted)return;
        muted=false;
        display.mute(false);
    }
    /** A call switches between these two. */
    private static boolean call(int power){return power==POWER_ON||power==POWER_CALL;}

    private static void go(int next,long now){
        state=next;since=now;lastAsk=0;lastHand=0;tries=0;
        wasLit=display.lit();
        if(next!=ON)loud();
        if(next==IDLE){powerChanged();release();}
        ScreenOffMode.class.notifyAll();
    }
    private static void release(){
        if(!woken)return;
        woken=false;
        display.wakeEnd();
    }
    private static void loud(){
        callDue=0;
        if(quiet)display.quiet(quiet=false);
    }
    private static boolean ask(long now){
        if(now-lastAsk<RETRY)return false;
        lastAsk=now;
        return ++tries<=MAX_TRIES;
    }
    /** A lift that never came counts as lifted after LOST_UP. */
    private static boolean onGlass(long now){return finger&&now-fingerAt<=LOST_UP;}

    /** Every 30 to 500 ms while not IDLE. */
    static synchronized void step(long now){
        if(muted){
            if(now-mutedAt<MUTE_MAX)return;
            powerChanged(); // The factory never handled the power state. Its mode must not stay hidden.
        }
        boolean mode=display.mode();
        int call=display.call(now);
        if(call==ScreenOffCalls.NONE)callAccepted=false;
        else callDue=0;
        boolean hold=call==ScreenOffCalls.REAL&&!callAccepted;
        if(state==ARM){
            if(mode)go(DARKEN,now);
            else if(ask(now))display.toggle();
            else if(tries>MAX_TRIES){log("the factory mode did not switch on");go(IDLE,now);}
        }else if(state==DARKEN){
            if(!mode)go(IDLE,now);
            else if(hold)go(ON,now);
            else if(!display.lit()){log("dark "+(now-tapAt)+" ms after the tap");go(ON,now);}
            else if(onGlass(now))return; // The end of this touch would light it again.
            else if(!display.waiting()){
                if((display.reasons()&HAND)!=0&&now-lastHand>=RETRY){lastHand=now;display.handGone();}
                else if(callAccepted&&(display.reasons()&MESSAGE)!=0&&now-lastHand>=RETRY){lastHand=now;display.messageGone();} // The window of that call.
                else if(now-since>GIVE_UP){
                    log("still on after "+GIVE_UP/1000+" s, reasons=0x"+Integer.toHexString(display.reasons()));
                    go(ON,now); // The factory goes dark by itself when the reason has gone.
                }
            }else if(now-lastAsk>=RETRY){lastAsk=now;display.dark();}
        }else if(state==ON){
            if(!mode){log("mode ended by the factory");go(IDLE,now);}
            else if(hold){
                loud();
                // A key released meanwhile clears the reason, so it is checked again.
                if((display.reasons()&KEY)==0&&now-lastAsk>=RETRY){
                    if(!woken)log("call, display stays on");
                    lastAsk=now;woken=true;display.wake();
                }
            }else if(woken){log("call ended");release();}
            else if(callDue!=0&&now>=callDue){
                log("no call after the power state for calls, display on");
                loud();woken=true;display.wake(); // Released in the next step, dark 10 s later as usual.
            }else step(now,call,display.lit());
        }else if(state==END){
            if(display.lit()){
                if(!mode){
                    if(now-lastAsk<SETTLE)return;
                    log("ended, display on");go(IDLE,now);
                }else if(ask(now))display.toggle();
                else if(tries>MAX_TRIES){log("the factory mode did not switch off");go(ON,now);}
            }else if(!mode){
                // It went dark in the same moment. Without the mode the factory would not light it any more.
                if(ask(now))display.toggle();
            }else if(now-since>=CLEAR&&ask(now)){woken=true;display.wake();}
        }
    }
    /** Mode on and no real call. */
    private static void step(long now,int call,boolean lit){
        boolean voice=callDue!=0||call==ScreenOffCalls.VOICE||call==ScreenOffCalls.UNSURE,fresh=lit&&!wasLit;
        wasLit=lit;
        if(voice&&!lit)display.quiet(quiet=true); // Again in every step, as each message sets the factory's own count.
        else if(!voice&&quiet)loud();
        int reasons=display.reasons();
        if(voice&&fresh&&(reasons&(KEY|HAND|CAMERA))==0){
            log("lit by a voice message");
            if((reasons&MESSAGE)!=0)display.messageGone();
            go(DARKEN,now);
        }else if(lit&&now-tapAt<WAKE_GUARD&&(reasons&~HAND)==0){
            log("lit again by the hand that tapped");
            go(DARKEN,now);
        }
    }
    static long pause(long now){
        return pending()?30L:state==ON&&now-tapAt>WAKE_GUARD&&!quiet&&!muted&&callDue==0?500L:100L;
    }
    private static void log(String text){System.err.println("[SCREEN OFF] "+text);}
}
