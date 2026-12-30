package moi3.rearcamera;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** The single switch, stored as one line. A missing or unreadable file means factory view. */
final class RearCameraPreference {
    private final Path file;
    private volatile boolean enabled;
    RearCameraPreference(Path file){this.file=file;enabled=load();}

    static Path file(){
        String explicit=System.getProperty("moi3.rearcamera.settings.file","");
        if(!explicit.isEmpty())return Paths.get(explicit);
        return Boolean.getBoolean("moi3.oncar")?Paths.get("/vw/moi3-hmi-trial/rear-camera.properties"):
            Paths.get(System.getProperty("moi3.local.root","")+"/tmp/rear-camera.properties");
    }
    boolean enabled(){return enabled;}
    /** Takes effect at once. The file is written by a short-lived thread, never on the HMI event thread. */
    void set(boolean value){
        enabled=value;
        Thread writer=new Thread(new Runnable(){public void run(){save();}},"hmiplus-rear-camera");
        writer.setDaemon(true);writer.setPriority(Thread.MIN_PRIORITY);writer.start();
    }
    private boolean load(){
        try{
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>256)return false;
            return "fullscreen=true".equals(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII).trim());
        }catch(IOException|RuntimeException problem){RearCameraModule.log("preference not loaded: "+problem);return false;}
    }
    /** Atomic and durable. Always writes the newest choice, so quick repeated taps cannot store an old one. */
    synchronized void save(){
        Path temporary=null;
        try{
            Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);
            if(Files.isSymbolicLink(file))throw new IOException("Symbolic preference file");
            temporary=Files.createTempFile(parent,".rear-camera-",".tmp");
            try(FileOutputStream out=new FileOutputStream(temporary.toFile())){
                out.write(("fullscreen="+enabled+"\n").getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
            }
            Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException|RuntimeException problem){RearCameraModule.log("preference not saved: "+problem);}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
    }
}
