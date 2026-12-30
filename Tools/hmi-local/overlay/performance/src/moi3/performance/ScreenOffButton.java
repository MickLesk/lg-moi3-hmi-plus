package moi3.performance;

import de.vw.mib.event.HMIEvent;
import de.vw.mib.event.TouchEvent;
import de.vw.mib.event.dispatcher.StatemachineEventDispatcherExt;
import de.vw.mib.graphics.Graphics3D;
import de.vw.mib.graphics.Rectangle;
import de.vw.mib.graphics.drawable.DrawableException;
import de.vw.mib.graphics.drawable.image.ImageDrawable;
import de.vw.mib.graphics.image.BufferImage;
import de.vw.mib.graphics.image.ImageFormat;
import de.vw.mib.viewmanager.DesktopDiag;
import de.vw.mib.widgets.Container;
import de.vw.mib.widgets.View;
import de.vw.mib.widgets.controller.AbstractWidgetController;
import de.vw.mib.widgets.models.*;
import de.vw.mib.widgets.params.ContainerParams;
import de.vw.mib.widgets.ui.ContainerUI;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Screen-off button in the notification center, right of the factory brightness slider. It is the last child of the factory
 * container that slides down, so it moves with the page. Nothing of the factory is changed. HMI event thread only.
 */
final class ScreenOffButton extends Container {
    private static final String VIEW="SYSTEM_CONTROLCENTER_MAIN",SLIDER="SliderContainer";
    /** The slider container is 100 high, its track ends at x=1381 and its knob at 1431. */
    private static final int X=1444,SIZE=100,ICON=60,ICON_Y=30;
    /** A finger slips up to 32 pixels during a quick tap in the car. A swipe that closes the page is far longer. */
    private static final int MOVE=48;
    /** The page's own gestures may swallow the release. A press that stays in place counts after this time. */
    private static final long PRESS=350L;
    private static ScreenOffButton button;
    private static Timer timer;
    private static BufferImage idle,pressed;

    private boolean down;
    private int press,downX,downY;

    /** About once per second. */
    static void tick(boolean enabled){
        if(!enabled){show(false);return;}
        DesktopDiag desktop=ScreenOff.service(DesktopDiag.class);
        if(desktop!=null)update(desktop.getCurrentViews());
    }
    static void update(View[] views){
        WidgetModel slider=null;
        if(views!=null)for(View view:views)
            if(slider==null&&view!=null&&view.is_activated()&&VIEW.equals(view.get_name()))slider=NativeSettingsWidgets.find(view,SLIDER);
        if(slider==null||!(slider.getParent() instanceof Container))return;
        Container page=(Container)slider.getParent();
        if(button==null||button.getParent()!=page){
            detach();
            button=new ScreenOffButton(slider.get_y());
            attach(page);
        }
        if(button.get_y()!=slider.get_y())button.set_y(slider.get_y());
        show(slider.is_visible());
    }
    private static void show(boolean visible){if(button!=null&&button.is_visible()!=visible)button.set_visible(visible);}

    /** The last child is drawn on top and gets a touch first. */
    private static void attach(Container page){
        WidgetModel[] old=page.getChildren(),next=Arrays.copyOf(old,old.length+1);
        next[old.length]=button;
        page.setChildren(next);
        ViewModel view=page.getView();
        if(view!=null&&button.getView()!=view)button.init(view);
        if(view!=null&&view.is_activated())button.activate();
    }
    private static void detach(){
        if(button==null||!(button.getParent() instanceof Container))return;
        Container page=(Container)button.getParent();
        List<WidgetModel> children=new ArrayList<WidgetModel>(Arrays.asList(page.getChildren()));
        if(children.remove(button))page.setChildren(children.toArray(new WidgetModel[0]));
    }
    static void repaintLater(){
        post(new Runnable(){public void run(){if(button!=null)button.repaint();}});
    }
    private static void post(Runnable task){
        try{
            StatemachineEventDispatcherExt dispatcher=ScreenOff.service(StatemachineEventDispatcherExt.class);
            if(dispatcher!=null)dispatcher.invoke(task);
        }catch(RuntimeException failure){ScreenOff.log("button: "+failure);}
    }

    private ScreenOffButton(int y){
        ContainerParams params=new ContainerParams();
        params.x=X;params.y=y;params.width=SIZE;params.height=SIZE;params.layoutable=false;
        init(params,"HMIPlus_ScreenOff",0);
        setUI(new Icon());
        Touch touch=new Touch();
        touch.setWidget(this);
        setController(touch);
    }
    private void fire(){
        if(!down)return;
        release();
        ScreenOff.request();
    }
    private void release(){down=false;press++;repaint();}

    private final class Touch extends AbstractWidgetController {
        public boolean consumeHMIEvent(HMIEvent event,String name){return false;}
        public boolean consumeTouchEvent(TouchEvent event){
            int type=event.getType();
            if(type==TouchEvent.PRESS){
                down=true;downX=event.getX();downY=event.getY();
                playFeedbackToneTap();
                repaint();
                schedule(ScreenOffButton.this,++press);
                return true;
            }
            if(!down)return false;
            if(type==TouchEvent.CANCEL){release();return true;}
            // Only these carry a position. The factory sends HOLD at 0,0 right behind every PRESS.
            if(type!=TouchEvent.DRAG&&type!=TouchEvent.FLICK&&type!=TouchEvent.RELEASE&&type!=TouchEvent.CLICK)return true;
            if(Math.abs(event.getX()-downX)>MOVE||Math.abs(event.getY()-downY)>MOVE){release();return false;} // A swipe closes the page.
            if(type==TouchEvent.RELEASE||type==TouchEvent.CLICK)fire();
            return true;
        }
    }
    private static synchronized void schedule(final ScreenOffButton target,final int press){
        if(timer==null)timer=new Timer("HMI+ screen off button",true);
        timer.schedule(new TimerTask(){public void run(){
            post(new Runnable(){public void run(){if(target.press==press)target.fire();}});
        }},PRESS);
    }

    private static final class Icon extends ContainerUI {
        private ImageDrawable drawable;
        @Override public void deInit(){
            if(drawable!=null)drawable.dispose();
            drawable=null;
            super.deInit();
        }
        @Override public void paint(Graphics3D graphics,ViewModel view,WidgetModel model,Rectangle clip,Rectangle bounds,boolean box,float alpha,int effect){
            try{
                if(idle==null){idle=draw(0xF0F0F2);pressed=draw(0xF56028);}
                if(drawable==null)drawable=graphics.getDrawableManager().createImageDrawable();
                BufferImage image=((ScreenOffButton)model).down||ScreenOffMode.pending()?pressed:idle;
                if(drawable.getImage()!=image)drawable.setImage(image);
                drawable.setSourceX(0);drawable.setSourceY(0);drawable.setSourceWidth(PIXELS);drawable.setSourceHeight(PIXELS);
                drawable.setDestinationX((SIZE-ICON)/2);drawable.setDestinationY(ICON_Y);
                drawable.setDestinationWidth(ICON);drawable.setDestinationHeight(ICON);
                drawable.setAlpha(alpha);
                drawable.draw();
            }catch(DrawableException failure){logDrawableError(failure);}
            super.paint(graphics,view,model,clip,bounds,box,alpha,effect);
        }
    }

    // The icon: an outlined display with a stand and a slash, drawn thin like the factory brightness icon beside it.
    private static final int PIXELS=96;
    private static final double[][] LINES={{36,80,60,80},{20,84,76,12}};
    /** Image ids of the skin are small numbers. */
    private static long nextImage=0x484D492B53430000L;

    private static BufferImage draw(int colour){
        ByteBuffer pixels=ByteBuffer.allocateDirect(PIXELS*PIXELS*4);
        for(int y=0;y<PIXELS;y++)for(int x=0;x<PIXELS;x++)
            pixels.put((byte)(colour>>16)).put((byte)(colour>>8)).put((byte)colour).put((byte)Math.round(255*coverage(x+.5,y+.5)));
        pixels.rewind();
        return new BufferImage(nextImage++,pixels,ImageFormat.COLOR_RGBA8,PIXELS,PIXELS,false);
    }
    /** 0 to 1 with a soft edge of one pixel. */
    static double coverage(double x,double y){
        double half=2.25,best=Math.abs(frame(x,y)+half);
        for(double[] line:LINES)best=Math.min(best,distance(x,y,line));
        return Math.max(0,Math.min(1,half-best+.5));
    }
    /** Distance to the display outline at 12,22 with 72x48 pixels and round corners; negative inside. */
    private static double frame(double x,double y){
        double radius=7,dx=Math.abs(x-48)-(36-radius),dy=Math.abs(y-46)-(24-radius);
        return Math.hypot(Math.max(dx,0),Math.max(dy,0))+Math.min(Math.max(dx,dy),0)-radius;
    }
    private static double distance(double x,double y,double[] line){
        double dx=line[2]-line[0],dy=line[3]-line[1];
        double at=Math.max(0,Math.min(1,((x-line[0])*dx+(y-line[1])*dy)/(dx*dx+dy*dy)));
        return Math.hypot(x-line[0]-at*dx,y-line[1]-at*dy);
    }
}
