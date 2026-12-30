package moi3.rearcamera;

import de.vw.mib.app.appadapter.AppAdapterSystemServices;
import de.vw.mib.appadapter.parking2.ControllerBase;
import de.vw.mib.appadapter.parking2.display.DisplayContentController;
import de.vw.mib.appadapter.parking2.util.DisplayContentUtil;
import de.vw.mib.asl.clientapi.carparking.display.DisplayContent;
import de.vw.mib.genericevents.ThreadSwitchingTarget;
import java.lang.reflect.Field;
import java.util.Optional;

/**
 * Called from the patched parking classes (see patcher/PatchRearCamera.java). With the setting off every hook returns the
 * factory value and nothing is sent.
 */
public final class RearCameraHooks {
    private static final RearCameraSession session=new RearCameraSession();
    private RearCameraHooks(){}

    /** End of DisplayContentViewModel.updateDisplayContent(). */
    public static void displayContent(DisplayContentController controller,boolean valid,DisplayContent content){
        try{
            boolean parking=valid&&content!=null&&DisplayContentUtil.isDisplayContentParkingActivation(content);
            int request=RearCameraSession.NONE,before=session.reported();
            if(parking){
                Optional<DisplayContentUtil.Content> match=DisplayContentUtil.instance().findMatchingContent(content);
                if(match.isPresent())request=match.get().getRequest();
            }
            boolean running=controller!=null&&controller.getAppState()==DisplayContentController.AppState.RUNNING;
            boolean send=session.update(RearCameraModule.enabled(),parking,request,running);
            if(before!=session.reported())RearCameraModule.log("camera view "+before+" -> "+session.reported());
            if(send)request(controller);
        }catch(RuntimeException|LinkageError failure){RearCameraModule.log("display content: "+failure);}
    }
    /** End of DisplayContentController._mda_displayParkingAcknowledged(). */
    public static void acknowledged(DisplayContentController controller){
        try{if(session.acknowledged(RearCameraModule.enabled()))request(controller);}
        catch(RuntimeException|LinkageError failure){RearCameraModule.log("acknowledge: "+failure);}
    }
    /** Start of DisplayContentController.changePopup(). -1 matches no content, so the factory sends nothing. */
    public static int popup(int popup){return session.popup(RearCameraModule.enabled(),popup);}
    /** Parking2ActivityImpl: state of the car graphic window, on state entry and on every display update. */
    public static int windowState(int leftContent,int mainContent){
        return RearCameraSession.windowState(RearCameraModule.enabled(),leftContent,mainContent);
    }
    /** AppScriptWidget: the small car graphic needs parking sensor activity, which full screen does not report. */
    public static boolean sensorsActive(boolean value){return value||RearCameraModule.enabled();}
    /** AppScriptWidget: dark panel behind the car graphic. */
    public static boolean darkPanel(boolean value){return value&&!RearCameraModule.enabled();}

    /**
     * Sends the same request as the factory swipe. It is queued on the thread that delivers the swipe, never sent from
     * inside the display update.
     */
    private static void request(final DisplayContentController controller){
        ThreadSwitchingTarget target=target(controller);
        if(target==null){RearCameraModule.log("parking thread unavailable, factory view kept");return;}
        target.enqueue(new Runnable(){public void run(){
            try{
                if(!RearCameraModule.enabled()||!session.stillNeeded())return;
                RearCameraModule.log("requesting full-screen camera");
                controller._mda_changePopup(RearCameraSession.CAMERA);
            }catch(RuntimeException|LinkageError failure){RearCameraModule.log("request: "+failure);}
        }});
    }
    private static ThreadSwitchingTarget target(DisplayContentController controller){
        try{
            Field field=ControllerBase.class.getDeclaredField("systemServices");
            field.setAccessible(true);
            AppAdapterSystemServices services=(AppAdapterSystemServices)field.get(controller);
            return services==null?null:services.getThreadSwitchingTarget();
        }catch(ReflectiveOperationException|RuntimeException failure){RearCameraModule.log("parking thread: "+failure);return null;}
    }
}
