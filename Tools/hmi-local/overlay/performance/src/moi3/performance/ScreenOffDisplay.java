package moi3.performance;

import de.vw.mib.asl.baseservice.phone.callhandling.CallHandlingAPI;
import de.vw.mib.asl.baseservice.phone.callhandling.CallInformation;
import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;
import de.vw.mib.asl.framework.internal.framework.ServiceManager;
import de.vw.mib.asl.internal.system.AslTargetSystemPowerManagementHandling;
import de.vw.mib.asl.internal.system.SystemAccessor;
import de.vw.mib.genericevents.ThreadSwitchingTarget;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Display-off mode of the factory power management. Every change uses the factory's own events on its own thread, the ones its
 * API, its key handling and its timer send. "Hand gone" and "message gone" are the calls its own listeners make.
 *
 * Two private fields are written, and only while the display is dark and a call begins, goes on or ends: the mode is hidden
 * while the factory handles the new power state, and the count of messages is kept high so that a call window is not a new one.
 * Power states and sound are not touched.
 */
final class ScreenOffDisplay implements ScreenOffMode.Display {
    private static final int TOGGLE=1073743193,KEY_DOWN=4300044,KEY_UP=4300045,DARK_TIMER=100001;
    private static final Members MEMBERS=Members.find();

    private final AslTargetSystemPowerManagementHandling target;
    private ScreenOffDisplay(AslTargetSystemPowerManagementHandling target){this.target=target;}

    /** False when this software has another power management; there is no switch and no button then. */
    static boolean supported(){return MEMBERS!=null;}
    /** Null until the factory power management is up. */
    static ScreenOffDisplay find(){
        AslTargetSystemPowerManagementHandling target=supported()?SystemAccessor.getPowerManagementTarget():null;
        return target==null?null:new ScreenOffDisplay(target);
    }

    private static final class Members {
        final Field mode,lit,timer,reasons,power,messages;
        final Method asleep;
        private Members()throws ReflectiveOperationException{
            mode=field("displayNightMode",boolean.class);
            lit=field("backlightOn",boolean.class);
            timer=field("displayNightModeTimerActive",boolean.class);
            reasons=field("activeDisplayOnReasons",int.class);
            power=field("powerManagementState",int.class);
            messages=field("currentCountOfDisplayedPopups",int.class);
            asleep=AslTargetSystemPowerManagementHandling.class.getDeclaredMethod("putDisplayAsleep",int.class);
            asleep.setAccessible(true);
        }
        static Members find(){
            try{return new Members();}
            catch(ReflectiveOperationException|LinkageError other){ScreenOff.log("not supported by this software: "+other);return null;}
        }
        private static Field field(String name,Class<?> type)throws ReflectiveOperationException{
            Field field=AslTargetSystemPowerManagementHandling.class.getDeclaredField(name);
            if(field.getType()!=type)throw new NoSuchFieldException(name+" is "+field.getType());
            field.setAccessible(true);
            return field;
        }
    }

    private boolean is(Field field){
        try{return field.getBoolean(target);}catch(IllegalAccessException failure){throw new IllegalStateException(failure);}
    }
    private void send(int event){
        int id=target.getTargetId();
        target.sendSafe(ASLFrameworkFactory.getASLFrameworkAPI().getServices().getEventFactory().newEvent(id,id,event));
    }
    public boolean mode(){return is(MEMBERS.mode);}
    public boolean lit(){return is(MEMBERS.lit);}
    public boolean waiting(){return is(MEMBERS.timer);}
    private int number(Field field){
        try{return field.getInt(target);}catch(IllegalAccessException failure){throw new IllegalStateException(failure);}
    }
    /** Bits: 1 speech, 2 key, 4 hand or finger, 8 message, 16 camera, 32 power state, 64 media. */
    public int reasons(){return number(MEMBERS.reasons);}
    public int power(){return number(MEMBERS.power);}
    private void gone(int reason){
        try{MEMBERS.asleep.invoke(target,reason);}catch(ReflectiveOperationException failure){throw new IllegalStateException(failure);}
    }
    public void handGone(){gone(ScreenOffMode.HAND);}
    public void messageGone(){gone(ScreenOffMode.MESSAGE);}
    public void mute(boolean on){
        try{MEMBERS.mode.setBoolean(target,!on);}catch(IllegalAccessException failure){throw new IllegalStateException(failure);}
    }

    private static volatile CallHandlingAPI phone;
    private final ScreenOffCalls calls=new ScreenOffCalls();
    /** HMI event thread. The attributes themselves may be read from any thread. */
    static void connectPhone(){
        if(phone!=null)return;
        ASLClientAPIRegistry registry=ScreenOff.service(ASLClientAPIRegistry.class);
        if(registry!=null)phone=registry.getAPI(CallHandlingAPI.class,0);
    }
    public int call(long now){
        CallHandlingAPI source=phone;
        CallHandlingAPI.Attributes attributes=source==null?null:source.attributes();
        CallInformation.List list=attributes==null||!attributes.isCallInformationListValid()?null:attributes.getCallInformationList();
        CallInformation[] all=list==null?null:list.toArray();
        calls.begin();
        if(all!=null)for(CallInformation call:all)if(call!=null)
            calls.add(call.getCallID(),call.getState(),call.getType(),call.getNumber(),call.getName(),now);
        return calls.end();
    }

    private static final int MANY=1000;
    private int messages;
    public void quiet(final boolean on){
        if(on&&number(MEMBERS.messages)==MANY)return;
        enqueue(new Runnable(){public void run(){
            try{
                int count=number(MEMBERS.messages);
                if(on&&count!=MANY){messages=count;MEMBERS.messages.setInt(target,MANY);}
                else if(!on&&count==MANY)MEMBERS.messages.setInt(target,messages);
            }catch(IllegalAccessException failure){ScreenOff.log("messages: "+failure);}
        }});
    }
    /** On the factory thread that owns the power management, in order with its events. */
    static void enqueue(final Runnable task){
        ThreadSwitchingTarget factory=ServiceManager.aslThreadSwitch;
        // Power states have a high priority there, tasks have to use the same queue.
        if(factory!=null)factory.enqueueHighPrio(()->{task.run();return "HMI+ screen off";});
    }
    public void toggle(){send(TOGGLE);}
    public void dark(){target.stopTimer(DARK_TIMER);send(DARK_TIMER);}
    public void wake(){send(KEY_DOWN);}
    public void wakeEnd(){send(KEY_UP);}
}
