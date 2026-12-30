package moi3.performance;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;

/** Immutable seat heating choices. Everything defaults to the factory behaviour. Files are read and written by the worker only. */
final class SeatHeatingPreferences {
    static final int[] HOLD_MILLIS={400,600,800,1000};
    static final int[] LIMITS={-5,0,3,5,8,10,12,15};
    /** Minutes until the automatic switches off again what it switched on, 0 = never. */
    static final int[] OFF_MINUTES={0,5,10,15,20,30};
    /** Minutes of the gradual reduction at level 3 and at level 2; level 1 takes the rest of seatOff. */
    static final int[] STEP_MINUTES={0,3,5,8,10,15,20,25};
    static final SeatHeatingPreferences DEFAULT=new SeatHeatingPreferences(false,false,600,false,5,2,false);

    /** fade: the seats step down from level 3 to 2 and 1 during seatOff. */
    final boolean tap,hold,automatic,passenger,steering,fade;
    final int holdMillis,limit,level,steeringLevel,seatOff,steeringOff,high,middle;

    SeatHeatingPreferences(boolean tap,boolean hold,int holdMillis,boolean automatic,int limit,int level,boolean passenger){
        this(tap,hold,holdMillis,automatic,limit,level,passenger,false,3,0,0);
    }
    SeatHeatingPreferences(boolean tap,boolean hold,int holdMillis,boolean automatic,int limit,int level,boolean passenger,
            boolean steering,int steeringLevel,int seatOff,int steeringOff){
        this(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,false,10,5);
    }
    SeatHeatingPreferences(boolean tap,boolean hold,int holdMillis,boolean automatic,int limit,int level,boolean passenger,
            boolean steering,int steeringLevel,int seatOff,int steeringOff,boolean fade,int high,int middle){
        this.fade=fade;this.high=nearest(STEP_MINUTES,high);this.middle=nearest(STEP_MINUTES,middle);
        this.tap=tap;this.hold=hold;this.holdMillis=nearest(HOLD_MILLIS,holdMillis);
        this.automatic=automatic;this.limit=nearest(LIMITS,limit);this.level=Math.max(1,Math.min(3,level));this.passenger=passenger;
        this.steering=steering;this.steeringLevel=Math.max(1,Math.min(3,steeringLevel));
        this.seatOff=nearest(OFF_MINUTES,seatOff);this.steeringOff=nearest(OFF_MINUTES,steeringOff);
    }
    SeatHeatingPreferences withTap(boolean value){return new SeatHeatingPreferences(value,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withHold(boolean value){return new SeatHeatingPreferences(tap,value,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withHoldMillis(int value){return new SeatHeatingPreferences(tap,hold,value,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withAutomatic(boolean value){return new SeatHeatingPreferences(tap,hold,holdMillis,value,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withLimit(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,value,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withLevel(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,value,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withPassenger(boolean value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,value,steering,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withSteering(boolean value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,value,steeringLevel,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withSteeringLevel(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,value,seatOff,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withSeatOff(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,value,steeringOff,fade,high,middle);}
    SeatHeatingPreferences withSteeringOff(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,value,fade,high,middle);}

    SeatHeatingPreferences withFade(boolean value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,value,high,middle);}
    SeatHeatingPreferences withHigh(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,value,middle);}
    SeatHeatingPreferences withMiddle(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,passenger,steering,steeringLevel,seatOff,steeringOff,fade,high,value);}
    /** Minutes really spent at this level. The total never changes: too long steps are cut, level 1 gets what is left. */
    int minutesAt(int step){
        int first=Math.min(high,seatOff),second=Math.min(middle,seatOff-first);
        return step==3?first:step==2?second:seatOff-first-second;
    }
    /** Level due after this heating time. */
    int stage(long millis){
        long first=minutesAt(3)*60000L;
        if(millis<first)return 3;
        return millis<first+minutesAt(2)*60000L||minutesAt(1)==0&&minutesAt(2)>0?2:minutesAt(1)==0?3:1;
    }
    /** Without a switch-off time there is nothing to divide, the chosen level is kept. */
    boolean fading(){return fade&&seatOff>0;}

    static int index(int[] values,int value){
        for(int i=0;i<values.length;i++)if(values[i]==value)return i;
        return 0;
    }
    private static int nearest(int[] values,int value){
        int best=values[0];
        for(int candidate:values)if(Math.abs((long)candidate-value)<Math.abs((long)best-value))best=candidate;
        return best;
    }

    static Path file(){
        String explicit=System.getProperty("moi3.seatheating.settings.file","");
        if(!explicit.isEmpty())return Paths.get(explicit);
        return Boolean.getBoolean("moi3.oncar")?Paths.get("/vw/moi3-hmi-trial/seat-heating.properties"):
            Paths.get(System.getProperty("moi3.local.root","")+"/tmp/seat-heating.properties");
    }
    @Override public String toString(){
        return "tap="+tap+"\nhold="+hold+"\nholdMillis="+holdMillis+"\nautomatic="+automatic+"\nlimit="+limit+"\nlevel="+level+"\npassenger="+passenger+
            "\nsteering="+steering+"\nsteeringLevel="+steeringLevel+"\nseatOff="+seatOff+"\nsteeringOff="+steeringOff+"\nfade="+fade+"\nfadeHigh="+high+"\nfadeMiddle="+middle+"\n";
    }
    /** A missing or unreadable file means factory behaviour. */
    static SeatHeatingPreferences load(Path file){
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return DEFAULT;
        try{
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>1024)throw new IOException("Invalid preference file");
            Properties p=new Properties();
            p.load(new StringReader(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII)));
            return new SeatHeatingPreferences(flag(p,"tap"),flag(p,"hold"),number(p,"holdMillis",DEFAULT.holdMillis),
                    flag(p,"automatic"),number(p,"limit",DEFAULT.limit),number(p,"level",DEFAULT.level),flag(p,"passenger"),
                    flag(p,"steering"),number(p,"steeringLevel",DEFAULT.steeringLevel),number(p,"seatOff",DEFAULT.seatOff),number(p,"steeringOff",DEFAULT.steeringOff),flag(p,"fade"),
                    number(p,"fadeHigh",DEFAULT.high),number(p,"fadeMiddle",DEFAULT.middle));
        }catch(IOException|IllegalArgumentException problem){
            System.err.println("[SEAT HEATING] Preferences not loaded, factory behaviour kept: "+problem);
            return DEFAULT;
        }
    }
    private static boolean flag(Properties p,String key){return "true".equals(p.getProperty(key,"").trim());}
    private static int number(Properties p,String key,int fallback){
        String value=p.getProperty(key);
        return value==null?fallback:Integer.parseInt(value.trim());
    }
    void save(Path file){write(file,toString());}

    /** Atomic and durable, so a power cut leaves either the old or the new file. */
    static void write(Path file,String text){
        Path temporary=null;
        try{
            Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);
            if(Files.isSymbolicLink(file))throw new IOException("Symbolic preference file");
            temporary=Files.createTempFile(parent,".seat-heating-",".tmp");
            try(FileOutputStream out=new FileOutputStream(temporary.toFile())){
                out.write(text.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
            }
            Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException problem){System.err.println("[SEAT HEATING] "+file.getFileName()+" not saved: "+problem);}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
    }
}
