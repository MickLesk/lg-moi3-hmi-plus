package moi3.rearcamera;

import de.vw.mib.asl.clientapi.ASLClientAPIRegistry;
import de.vw.mib.asl.clientapi.carparking.installations.CarParkingInstallationsAPI;
import de.vw.mib.asl.clientapi.carparking.installations.Systems;
import de.vw.mib.asl.framework.api.framework.ASLFrameworkFactory;

/** Module entry and the switch used by HMI+ > Vehicle preferences. Off by default. */
public final class RearCameraModule {
    private static final RearCameraPreference preference=new RearCameraPreference(RearCameraPreference.file());
    private static CarParkingInstallationsAPI installations;
    private static long retry;
    private static volatile boolean unsupported;
    private static final CarParkingInstallationsAPI.Listener listener=new CarParkingInstallationsAPI.Listener.Adapter(){
        @Override public void updateInstallation(boolean valid,Systems systems){
            // Hidden only when the vehicle clearly reports that the camera or the parking sensor graphic is missing.
            if(valid&&systems!=null)unsupported=systems.isVpsSet()&&!systems.getVps()||systems.isOpsSet()&&!systems.getOps();
        }
    };
    private RearCameraModule(){}

    public static void tick(){
        if(installations!=null||System.currentTimeMillis()<retry)return;
        retry=System.currentTimeMillis()+5000;
        try{
            ASLClientAPIRegistry registry=ASLFrameworkFactory.getASLFrameworkAPI().getServices().getASLClientAPIRegistry();
            if(registry==null)return;
            CarParkingInstallationsAPI candidate=registry.getAPI(CarParkingInstallationsAPI.class,0);
            if(candidate==null)return;
            candidate.attributes().subscribe(listener,CarParkingInstallationsAPI.Attributes.Installation);
            installations=candidate;
        }catch(RuntimeException notReady){/* parking service not started yet, next try in five seconds */}
    }
    public static boolean available(){return !unsupported;}
    public static boolean enabled(){return preference.enabled();}
    public static void setEnabled(boolean value){preference.set(value);log("full screen "+(value?"on":"off"));}
    static void log(String text){System.err.println("[REAR CAMERA] "+text);}
}
