package moi3.performance;

import com.lge.mib3oi.dsi.base.ServiceManager;
import de.vw.mib.animation.control.AnimatedPropertiesAccessor;
import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.clientapi.climate2.baseservice.ClimateBarBaseService;
import de.vw.mib.event.HMIEvent;
import de.vw.mib.event.TouchEvent;
import de.vw.mib.event.dispatcher.StatemachineEventDispatcherExt;
import de.vw.mib.viewmanager.internal.ViewHandler;
import de.vw.mib.widgets.AbstractWidget;
import de.vw.mib.widgets.controller.ButtonController;
import de.vw.mib.widgets.event.OutEventAdapter;
import de.vw.mib.widgets.models.*;
import java.util.*;
import org.osgi.framework.ServiceReference;

/**
 * Optional tap and hold on the seat heating button of the factory climate bar.
 *
 * The factory bar has one button for both front seats; it opens the seat window. Two invisible copies of that button cover
 * its left and right half. A tap fires the factory event of that seat in the seat window (Off, 3, 2, 1, Off), a hold fires
 * the bar button itself while the finger is still down. The factory icon stays visible and shows the level as before.
 *
 * Touches go straight to the widgets of a view and never pass its ViewHandler, so the areas have to be widgets. The
 * lifecycle calls do pass the handler; that is where the areas are added and removed. With tap and hold both switched off
 * the view is left untouched.
 */
final class SeatHeatingButtons implements ViewHandler {
    private static final String PACKAGE="generated.de.vw.mib.appui.seatclimatebar.internal.view";
    private static final String BAR="Button_seatheater",AREAS="TouchAreas";
    private static final String WINDOW_LEFT="WindowsWidget_Button_SeatHeater_Left",WINDOW_RIGHT="WindowsWidget_Button_Seatheater_Right";
    /** Seat window variant with the factory's own automatic seat heating: one button of this name per seat. */
    private static final String WINDOW_SEAT="SeatHeaterButton";
    private static final Set<SeatHeatingButtons> ACTIVE=Collections.newSetFromMap(new WeakHashMap<SeatHeatingButtons,Boolean>());
    private static SeatHeatingPreferences applied=SeatHeatingPreferences.DEFAULT;
    private static Timer timer;

    private final ViewHandler delegate;
    private final String name;
    private final List<Area> areas=new ArrayList<Area>();
    private ViewModel installedOn;
    private AbstractButtonModel bar;
    private ContainerModel parent;

    private SeatHeatingButtons(ViewHandler delegate,String name){this.delegate=delegate;this.name=name;}

    /** Hook target: only climate bar views are wrapped. */
    static ViewHandler wrap(ViewHandler handler,String viewPackage,String viewName){
        return handler==null||!PACKAGE.equals(viewPackage)?handler:new SeatHeatingButtons(handler,viewName);
    }
    /** HMI event thread. Applies a changed switch to a bar that is already on screen. */
    static void tick(){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(now==applied)return;
        applied=now;
        for(SeatHeatingButtons handler:new ArrayList<SeatHeatingButtons>(ACTIVE))handler.sync();
    }

    private void sync(){
        try{
            ViewModel view=delegate.getView();
            SeatHeatingPreferences now=SeatHeating.preferences();
            if(!now.tap&&!now.hold||view==null){remove();return;}
            if(view==installedOn){
                // A factory deinit/init of the view drops the listeners of the copies.
                for(Area area:areas)area.listen();
                return;
            }
            remove();
            WidgetModel button=NativeSettingsWidgets.find(view,BAR),container=NativeSettingsWidgets.find(view,AREAS);
            if(!(button instanceof AbstractButtonModel)||!(container instanceof ContainerModel))return; // Variant without seat heating.
            bar=(AbstractButtonModel)button;parent=(ContainerModel)container;
            int half=button.get_width()/2;
            int x=((AbstractWidget)button).getAbsX()-((AbstractWidget)container).getAbsX();
            int y=((AbstractWidget)button).getAbsY()-((AbstractWidget)container).getAbsY();
            Area left=new Area(true,x,y,half),right=new Area(false,x+half,y,button.get_width()-half);
            areas.add(left);areas.add(right);
            WidgetModel[] old=parent.getChildren(),next=Arrays.copyOf(old,old.length+2);
            next[old.length]=left.widget;next[old.length+1]=right.widget;
            parent.setChildren(next);
            for(Area area:areas){
                if(parent.getView()!=null&&area.widget.getView()!=parent.getView())area.widget.init(parent.getView());
                area.listen();
            }
            installedOn=view;
        }catch(RuntimeException|LinkageError failure){
            System.err.println("[SEAT HEATING] "+name+" keeps the factory button: "+failure);
            remove();
        }
    }
    private void remove(){
        if(areas.isEmpty()){installedOn=null;return;}
        List<WidgetModel> children=new ArrayList<WidgetModel>(Arrays.asList(parent.getChildren()));
        for(Area area:areas){area.press++;children.remove(area.widget);}
        try{
            parent.setChildren(children.toArray(new WidgetModel[0]));
            for(Area area:areas){
                area.widget.getController().removeOutEventListener(area);
                if(area.widget.getView()!=null)area.widget.deInit();
            }
        }catch(RuntimeException failure){System.err.println("[SEAT HEATING] "+name+" cleanup: "+failure);}
        areas.clear();installedOn=null;
    }

    private final class Area extends OutEventAdapter {
        final boolean left;
        final AbstractButtonModel widget;
        /** Changes with every press and release; a timer of an older press does nothing. */
        volatile int press;
        private boolean held;

        Area(boolean left,int x,int y,int width){
            this.left=left;
            widget=(AbstractButtonModel)NativeSettingsWidgets.copy(bar,null,Collections.<WidgetModel,WidgetModel>emptyMap(),"HMIPlus_Seat_"+(left?"Left":"Right"));
            if(widget.getController()==null)throw new IllegalStateException("Seat button copy without controller");
            if(widget instanceof ContainerModel)for(WidgetModel child:((ContainerModel)widget).getChildren())child.set_visible(false);
            widget.set_x(x);widget.set_y(y);widget.set_width(width);widget.set_height(bar.get_height());
            widget.set_activated(false);widget.set_visible(true);widget.set_enabled(true);widget.set_interactive(true);
        }
        void listen(){
            widget.getController().removeOutEventListener(this);
            widget.getController().addOutEventListener(this);
        }
        @Override public void outHMIEventFired(String event){
            if("pressed".equals(event)){
                held=false;
                int current=++press;
                SeatHeatingPreferences now=SeatHeating.preferences();
                if(now.hold)schedule(this,current,now.holdMillis);
            }else if("released".equals(event)){
                press++;
                if(!held)tapped();
                held=false;
            }else if("cancelled".equals(event)){press++;held=false;}
        }
        private void tapped(){
            if(!bar.is_enabled())return; // The factory offers no seat heating right now.
            if(!SeatHeating.preferences().tap)openWindow();
            else if(!factoryToggle(left))requestToggle(left);
        }
        void hold(int expected){
            if(expected!=press||!bar.is_enabled())return;
            held=true;openWindow();
        }
    }
    private void openWindow(){
        if(bar.getController() instanceof ButtonController)((ButtonController)bar.getController()).fire_released();
    }
    /** The button of this seat in the factory seat window sends exactly what a tap there sends. */
    private boolean factoryToggle(boolean left){
        ViewModel view=delegate.getView();
        WidgetModel target=NativeSettingsWidgets.find(view,left?WINDOW_LEFT:WINDOW_RIGHT);
        if(target==null)target=seatButton(view,view,left);
        if(target==null||!(target.getController() instanceof ButtonController))return false;
        ((ButtonController)target.getController()).fire_released();
        return true;
    }
    private static WidgetModel seatButton(ViewModel view,WidgetModel root,boolean left){
        if(WINDOW_SEAT.equals(root.get_name())&&(((AbstractWidget)root).getAbsX()+root.get_width()/2<view.get_width()/2)==left)return root;
        if(root instanceof ContainerModel)for(WidgetModel child:((ContainerModel)root).getChildren()){
            WidgetModel found=child==null?null:seatButton(view,child,left);
            if(found!=null)return found;
        }
        return null;
    }
    private static void requestToggle(boolean left){
        ServiceReference reference=ServiceManager.bundleContext==null?null:ServiceManager.bundleContext.getServiceReference(ASLClientAPIRegistry.class.getName());
        if(reference==null)return;
        try{
            ASLClientAPIRegistry registry=(ASLClientAPIRegistry)ServiceManager.bundleContext.getService(reference);
            ClimateBarBaseService service=registry==null?null:registry.getAPI(ClimateBarBaseService.class,0);
            if(service==null)return;
            ClimateBarBaseService.Response response=new ClimateBarBaseService.Response.Adapter();
            if(left)service.requests().toggleSeatHeatingLeft(response);else service.requests().toggleSeatHeatingRight(response);
        }finally{ServiceManager.bundleContext.ungetService(reference);}
    }

    private static synchronized void schedule(final Area area,final int press,int millis){
        if(timer==null)timer=new Timer("HMI+ seat heating hold",true);
        timer.schedule(new TimerTask(){public void run(){
            if(press==area.press)post(new Runnable(){public void run(){
                try{area.hold(press);}
                catch(RuntimeException failure){System.err.println("[SEAT HEATING] hold: "+failure);}
            }});
        }},millis);
    }
    private static void post(Runnable task){
        try{
            ServiceReference reference=ServiceManager.bundleContext==null?null:ServiceManager.bundleContext.getServiceReference(StatemachineEventDispatcherExt.class.getName());
            StatemachineEventDispatcherExt dispatcher=reference==null?null:(StatemachineEventDispatcherExt)ServiceManager.bundleContext.getService(reference);
            if(dispatcher!=null)dispatcher.invoke(task);
        }catch(RuntimeException failure){System.err.println("[SEAT HEATING] hold: "+failure);}
    }

    public void setup(){delegate.setup();sync();}
    public void init(boolean resetView){delegate.init(resetView);sync();}
    public void activate(){delegate.activate();ACTIVE.add(this);sync();}
    public void deactivate(){ACTIVE.remove(this);delegate.deactivate();}
    public void teardown(){remove();delegate.teardown();}
    public String getName(){return delegate.getName();}
    public ViewModel getView(){return delegate.getView();}
    public void create(){delegate.create();}
    public void deinit(){delegate.deinit();}
    public void destroy(){delegate.destroy();}
    public boolean consumeEvent(HMIEvent event){return delegate.consumeEvent(event);}
    public boolean consumeEvent(TouchEvent event){return delegate.consumeEvent(event);}
    public boolean isFastAccessible(){return delegate.isFastAccessible();}
    public AnimatedPropertiesAccessor getAnimatedPropertiesAccessor(){return delegate.getAnimatedPropertiesAccessor();}
}
