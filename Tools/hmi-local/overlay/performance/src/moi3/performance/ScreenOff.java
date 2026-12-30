package moi3.performance;

import com.lge.mib3oi.dsi.base.ServiceManager;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxy;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyFactory;
import de.vw.mib.asl.framework.api.dsiproxy.DSIProxyInterceptor;
import de.vw.mib.input.InputManager;
import de.vw.mib.input.listener.InteractionListener;
import java.nio.file.*;
import org.dsi.ifc.powermanagement.DSIPowerManagementListener;
import org.osgi.framework.ServiceReference;

/**
 * Screen off with one tap while the sound goes on. Other modules may call request().
 *
 * The factory has such a mode, but it only goes dark 10 s after it was switched on, every hand in front of the display
 * restarts that time, and a second request switches the mode off again. This class switches the mode on once, asks the factory
 * to go dark as soon as the finger has left the glass, ignores extra taps and ends the mode at the next real touch.
 * A hand, a message or the camera still wakes the display for a while, as the factory intends.
 *
 * A phone reports the recording of a voice message as a call. The factory lights the display at the start and at the end of
 * every call, because the power state changes and the call window opens, and goes dark again 10 s later even if the call goes on.
 * Here the display stays dark while a voice message is recorded, and stays on for the whole of a real call.
 */
public final class ScreenOff {
    private static Thread worker;

    private static StartStopPreference preference;
    private static boolean listening,watching,failed;
    private ScreenOff(){}

    // Settings and connection to the factory. HMI event thread.

    static Path file(){
        String explicit=System.getProperty("moi3.screenoff.settings.file","");
        if(!explicit.isEmpty())return Paths.get(explicit);
        return Boolean.getBoolean("moi3.oncar")?Paths.get("/vw/moi3-hmi-trial/screen-off.properties"):
            Paths.get(System.getProperty("moi3.local.root","")+"/tmp/screen-off.properties");
    }
    /** The button in the notification center. */
    static boolean enabled(){return preference!=null&&preference.loaded()&&preference.enabled();}
    static boolean available(){return preference!=null&&preference.loaded()&&!preference.saving();}
    static void toggle(){if(available())preference.save(!enabled());}

    static void tick(){
        if(failed)return;
        try{
            if(preference==null)preference=new StartStopPreference(file());
            if(!listening)listen();
            if(!watching)watch();
            ScreenOffDisplay.connectPhone();
            ScreenOffButton.tick(enabled());
        }catch(RuntimeException|LinkageError failure){
            failed=true;log("disabled: "+failure);
        }
    }
    private static void listen(){
        InputManager input=service(InputManager.class);
        if(input==null)return;
        input.addInteractionListener(new InteractionListener(){
            public void userInteractionStarted(int type,int location){if(type==INTERACTION_TYPE_TOUCH)ScreenOffMode.touch(true,System.currentTimeMillis());}
            public void userInteractionStopped(int type,int location){if(type==INTERACTION_TYPE_TOUCH)ScreenOffMode.touch(false,System.currentTimeMillis());}
        });
        listening=true;
    }
    /** The interceptor runs before and after the event is queued for the factory thread, so both tasks enclose it there. */
    private static void watch(){
        DSIProxy proxy=DSIProxyFactory.getDSIProxyAPI()==null?null:DSIProxyFactory.getDSIProxyAPI().getDSIProxy();
        if(proxy==null)return;
        proxy.addListenerInterceptor(DSIPowerManagementListener.class,new DSIProxyInterceptor(){
            public boolean before(String type,int instance,int method,final Object[] args){
                if(ScreenOffMode.state==ScreenOffMode.ON&&powerState(args)){
                    final int next=(Integer)args[0];
                    ScreenOffDisplay.enqueue(new Runnable(){public void run(){ScreenOffMode.powerChanging(next,System.currentTimeMillis());}});
                }
                return true;
            }
            public void after(String type,int instance,int method,Object[] args){
                if(ScreenOffMode.state!=ScreenOffMode.IDLE&&powerState(args))ScreenOffDisplay.enqueue(new Runnable(){public void run(){ScreenOffMode.powerChanged();}});
            }
        });
        watching=true;
    }
    /** Only the power state has three numbers: state, event and valid flag. */
    private static boolean powerState(Object[] args){
        return args!=null&&args.length==3&&args[0] instanceof Integer&&args[1] instanceof Integer&&Integer.valueOf(1).equals(args[2]);
    }

    static <T> T service(Class<T> type){
        if(ServiceManager.bundleContext==null)return null;
        ServiceReference reference=ServiceManager.bundleContext.getServiceReference(type.getName());
        return reference==null?null:type.cast(ServiceManager.bundleContext.getService(reference));
    }
    static void log(String text){System.err.println("[SCREEN OFF] "+text);}

    // Going dark. Any thread; one worker that lives only while the mode was switched on from here.

    /** A tap on a screen-off button. */
    public static void request(){
        synchronized(ScreenOffMode.class){
            if(ScreenOffMode.display==null)ScreenOffMode.display=ScreenOffDisplay.find();
            if(ScreenOffMode.display==null)return;
            ScreenOffMode.start(System.currentTimeMillis());
            if(ScreenOffMode.state!=ScreenOffMode.IDLE&&worker==null)work();
        }
    }
    private static void work(){
        Thread thread=new Thread(new Runnable(){public void run(){
            synchronized(ScreenOffMode.class){
                try{
                    boolean shown=true;
                    while(ScreenOffMode.state!=ScreenOffMode.IDLE){
                        ScreenOffMode.step(System.currentTimeMillis());
                        if(shown!=ScreenOffMode.pending()){shown=ScreenOffMode.pending();ScreenOffButton.repaintLater();}
                        if(ScreenOffMode.state!=ScreenOffMode.IDLE)ScreenOffMode.class.wait(ScreenOffMode.pause(System.currentTimeMillis())); // A tap or a touch ends the pause.
                    }
                }catch(InterruptedException done){ScreenOffMode.stop();}
                catch(RuntimeException|LinkageError failure){log("stopped: "+failure);ScreenOffMode.stop();}
                worker=null;
            }
        }},"HMI+ screen off");
        thread.setDaemon(true);
        worker=thread;
        thread.start();
    }
}
