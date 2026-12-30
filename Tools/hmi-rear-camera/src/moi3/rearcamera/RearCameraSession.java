package moi3.rearcamera;

/** One parking session as seen by the camera control unit. No supplier classes, no threads, no clocks. */
final class RearCameraSession {
    /** Display requests of the camera control unit, as used by the factory swipe. */
    static final int NONE=-1,CAMERA=2,SPLIT=3;
    private int reported=NONE;
    private boolean requested,pending;

    /**
     * The control unit reported a display content. Returns true when the camera view should be requested now.
     * At most one request is made per session, so a control unit that insists on the split view keeps it.
     */
    synchronized boolean update(boolean enabled,boolean parking,int request,boolean running){
        reported=parking?request:NONE;
        if(!parking||!enabled){requested=false;pending=false;return false;}
        if(request!=SPLIT||requested)return false;
        if(!running){pending=true;return false;}
        requested=true;pending=false;
        return true;
    }
    /** The parking view is on screen. Returns true when a request had to wait for it. */
    synchronized boolean acknowledged(boolean enabled){
        if(!enabled||!pending||requested)return false;
        pending=false;
        if(reported!=SPLIT)return false;
        requested=true;
        return true;
    }
    /** Checked again on the thread that sends the request. */
    synchronized boolean stillNeeded(){return requested&&reported==SPLIT;}

    /** Moving the car graphic makes the factory ask for the split view. While the camera fills the screen that request is dropped. */
    synchronized int popup(boolean enabled,int popup){
        return enabled&&popup==SPLIT&&reported==CAMERA?NONE:popup;
    }
    synchronized int reported(){return reported;}

    /**
     * State of the car graphic window: 0 closed, 1 open. The factory copies leftContent, which closes the window in every
     * full-screen view. Only the contents for which the skin shows the small car graphic are changed.
     */
    static int windowState(boolean enabled,int leftContent,int mainContent){
        if(!enabled||leftContent!=0)return leftContent;
        return mainContent>=6&&mainContent<=9||mainContent>=12&&mainContent<=15||mainContent==17?1:leftContent;
    }
}
