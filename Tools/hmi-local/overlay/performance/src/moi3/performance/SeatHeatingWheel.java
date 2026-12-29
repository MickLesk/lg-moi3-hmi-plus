package moi3.performance;

import com.lge.mib3oi.dsi.base.ServiceManager;
import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.clientapi.climate2.internal.desktop.Climate2Internal;
import de.vw.mib.rsi.RsiPromise;
import de.vw.mib.rsi.framework.lowlevel.RsiAccess;
import de.vw.mib.rsi.framework.lowlevel.RsiParamsCreator;
import de.vw.mib.rsi.framework.lowlevel.RsiResource;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.osgi.framework.ServiceReference;

/**
 * Heated steering wheel: switched with the request of the factory climate screen, read back from the RSI service "hvac".
 * read() and set() block and belong to the worker; the request itself is sent from tick() on the HMI event thread.
 */
final class SeatHeatingWheel implements SeatHeatingAutomatic.Wheel {
    private static final String SWITCH="generalSettingsSteeringWheelHeaterCustomerActivationSwitchControlObject";
    private static final String LEVEL="generalSettingsSteeringWheelHeatingIntensityValueControlObject";
    private static final AtomicReference<Integer> PENDING=new AtomicReference<Integer>();
    private volatile boolean missing;

    /** HMI event thread. */
    static void tick(){
        Integer level=PENDING.getAndSet(null);
        if(level==null)return;
        try{
            ServiceReference reference=reference(ASLClientAPIRegistry.class);
            if(reference==null)return;
            try{
                ASLClientAPIRegistry registry=(ASLClientAPIRegistry)ServiceManager.bundleContext.getService(reference);
                Climate2Internal climate=registry==null?null:registry.getAPI(Climate2Internal.class,0);
                if(climate!=null)climate.requests().setSteeringWheelHeater(new Climate2Internal.Response.Adapter(),level);
            }finally{ServiceManager.bundleContext.ungetService(reference);}
        }catch(RuntimeException|LinkageError failure){System.err.println("[SEAT HEATING] steering wheel: "+failure);}
    }
    private static ServiceReference reference(Class<?> type){
        return ServiceManager.bundleContext==null?null:ServiceManager.bundleContext.getServiceReference(type.getName());
    }

    public boolean missing(){return missing;}
    public boolean set(int level){
        Integer request=Math.max(0,Math.min(3,level));
        PENDING.set(request);
        try{
            for(int i=0;i<8;i++){
                Thread.sleep(500L);
                SeatHeatingService.Seat now=read();
                if(now!=null&&now.known&&(request==0?!now.on:now.on&&now.level==request))return true;
            }
        }catch(InterruptedException stop){Thread.currentThread().interrupt();}
        finally{PENDING.compareAndSet(request,null);}
        return false;
    }
    public SeatHeatingService.Seat read(){
        try{
            ServiceReference reference=reference(RsiAccess.class);
            if(reference==null)return null;
            try{
                RsiAccess access=(RsiAccess)ServiceManager.bundleContext.getService(reference);
                if(access==null)return null;
                Map<?,?> power=named(access,"switchControls",SWITCH);
                if(power==null){missing=true;return null;}
                missing=false;
                SeatHeatingService.Seat state=new SeatHeatingService.Seat();
                state.max=3;
                if("off".equals(power.get("switchValue"))){state.known=true;return state;}
                Map<?,?> value=named(access,"valueControls",LEVEL);
                double level=value==null?Double.NaN:SeatHeatingService.num(value.get("currentValue"));
                if(level>=0&&level<=3){state.known=true;state.level=(int)level;state.on=state.level>0;}
                return state;
            }finally{ServiceManager.bundleContext.ungetService(reference);}
        }catch(InterruptedException stop){Thread.currentThread().interrupt();return null;}
        catch(Exception|LinkageError unavailable){return null;}
    }
    /** null = the car answered and does not have this element. */
    private static Map<?,?> named(RsiAccess access,String resource,String name)throws Exception{
        RsiPromise<RsiResource> promise=access.readResource("hvac",resource,new RsiParamsCreator().setLimit(300).create());
        long end=System.nanoTime()+2000000000L;
        while(!promise.isCompleted()){
            if(System.nanoTime()>end)throw new java.io.IOException("no answer");
            Thread.sleep(20L);
        }
        if(promise.hasError())throw new java.io.IOException("RSI "+promise.getStatus());
        boolean any=false;
        for(Object entry:(Iterable<?>)promise.getValue())if(entry instanceof Map){
            any=true;
            if(name.equals(((Map<?,?>)entry).get("name")))return (Map<?,?>)entry;
        }
        if(!any)throw new java.io.IOException("empty "+resource);
        return null;
    }
}
