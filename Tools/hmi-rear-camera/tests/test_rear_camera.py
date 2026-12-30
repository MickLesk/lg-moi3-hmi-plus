from pathlib import Path
import shutil,subprocess,tempfile,unittest
SRC=Path(__file__).resolve().parents[1]/'src/moi3/rearcamera'
PROOF=r'''package moi3.rearcamera;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public final class RearCameraProof {
    static int fails,checks;
    static void check(String name,boolean ok){checks++;if(!ok){fails++;System.out.println("FAILED "+name);}}
    static final int NONE=RearCameraSession.NONE,CAMERA=RearCameraSession.CAMERA,SPLIT=RearCameraSession.SPLIT;
    public static void main(String[] a)throws Exception{
        RearCameraSession s=new RearCameraSession();
        check("split asks once",s.update(true,true,SPLIT,true));
        check("still needed",s.stillNeeded());
        check("no second request",!s.update(true,true,SPLIT,true));
        check("split popup passes while split",s.popup(true,SPLIT)==SPLIT);
        check("camera needs no request",!s.update(true,true,CAMERA,true));
        check("queued request is obsolete",!s.stillNeeded());
        check("split popup dropped in camera view",s.popup(true,SPLIT)==NONE);
        check("other popups pass",s.popup(true,CAMERA)==CAMERA&&s.popup(true,12)==12);
        check("popup untouched when off",s.popup(false,SPLIT)==SPLIT);
        check("control unit may return to split",!s.update(true,true,SPLIT,true));
        check("parking closed",!s.update(true,false,SPLIT,true)&&s.reported()==NONE&&!s.stillNeeded());
        check("next session asks again",s.update(true,true,SPLIT,true));

        s=new RearCameraSession();
        check("waits for the parking view",!s.update(true,true,SPLIT,false));
        check("asks after acknowledge",s.acknowledged(true));
        check("acknowledge asks once",!s.acknowledged(true));
        s=new RearCameraSession();
        s.update(true,true,SPLIT,false);s.update(true,true,CAMERA,false);
        check("no request when camera view came first",!s.acknowledged(true));
        s=new RearCameraSession();
        s.update(true,true,SPLIT,false);
        check("update asks when running",s.update(true,true,SPLIT,true)&&!s.acknowledged(true));

        s=new RearCameraSession();
        check("off sends nothing",!s.update(false,true,SPLIT,true)&&!s.update(false,true,SPLIT,false)&&!s.acknowledged(false));
        check("switched on during a session",s.update(true,true,SPLIT,true));
        s.update(true,true,CAMERA,true);
        for(int content=0;content<25;content++){
            boolean car=content>=6&&content<=9||content>=12&&content<=15||content==17;
            check("window "+content,RearCameraSession.windowState(true,0,content)==(car?1:0)
                &&RearCameraSession.windowState(false,0,content)==0&&RearCameraSession.windowState(true,1,content)==1);
        }

        Path file=Paths.get(a[0],"rear-camera.properties");
        check("default off",!new RearCameraPreference(file).enabled());
        RearCameraPreference p=new RearCameraPreference(file);
        for(int i=0;i<20;i++)p.set(i%2==0);
        p.set(true);check("effective at once",p.enabled());p.save();Thread.sleep(300);
        check("stored on",new RearCameraPreference(file).enabled());
        p.set(false);p.save();Thread.sleep(300);
        check("stored off",!new RearCameraPreference(file).enabled());
        try(DirectoryStream<Path> left=Files.newDirectoryStream(file.getParent(),".rear-camera-*")){check("no temporary files",!left.iterator().hasNext());}
        Files.write(file,"nonsense".getBytes(StandardCharsets.US_ASCII));
        check("damaged file means off",!new RearCameraPreference(file).enabled());
        System.out.println((checks-fails)+" of "+checks+" checks passed");
        if(fails>0)System.exit(1);
    }
}
'''
# The module entry needs supplier classes; the proof only needs its log method.
MODULE='package moi3.rearcamera;final class RearCameraModule{static void log(String text){}}'
@unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
class RearCameraTest(unittest.TestCase):
 def test_session_and_preference(self):
  with tempfile.TemporaryDirectory() as t:
   p=Path(t);out=p/'out';data=p/'data';data.mkdir()
   (p/'RearCameraProof.java').write_text(PROOF);(p/'RearCameraModule.java').write_text(MODULE)
   subprocess.run(['javac','--release','8','-nowarn','-encoding','UTF-8','-d',str(out),str(p/'RearCameraProof.java'),str(p/'RearCameraModule.java'),
                   str(SRC/'RearCameraSession.java'),str(SRC/'RearCameraPreference.java')],check=True)
   run=subprocess.run(['java','-cp',str(out),'moi3.rearcamera.RearCameraProof',str(data)],capture_output=True,text=True)
   self.assertEqual(run.returncode,0,run.stdout+run.stderr);print(run.stdout.strip())
if __name__=='__main__':unittest.main()
