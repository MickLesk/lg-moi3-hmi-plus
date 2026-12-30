package moi3.performance;

import java.util.*;

/**
 * Tells a real call from the recording of a voice message. A phone reports such a recording as a call as well: without a name,
 * and either without a number or with a placeholder of a 1 and only zeros. When in doubt it is a real call.
 */
final class ScreenOffCalls {
    static final int NONE=0,VOICE=1,UNSURE=2,REAL=3;
    /** Without a number, a recording has to look like one for this long. After DOUBT it is taken for a real call. */
    static final long SETTLE=1200L,DOUBT=4000L;
    private static final int RINGING=3,ACTIVE=4;

    private final Set<String> real=new HashSet<String>();
    private final Map<String,Long> active=new HashMap<String,Long>(),seen=new HashMap<String,Long>();
    private int result;

    void begin(){result=NONE;}
    int end(){
        if(result==NONE){real.clear();active.clear();seen.clear();}
        return result;
    }
    void add(String id,int state,int type,String number,String name,long now){
        if(live(state))result=Math.max(result,kind(String.valueOf(id),state,type,number,name,now));
    }
    /** Dialling, alerting, ringing, active and on hold. 0 is idle and 5 is hanging up. */
    private static boolean live(int state){return state>=1&&state<=4||state==6;}

    private int kind(String id,int state,int type,String number,String name,long now){
        boolean placeholder=placeholder(number),anonymous=empty(name)||placeholder(name)||name.trim().equals(number==null?"":number.trim());
        // Ringing, or a number at any time, makes it a real call for good.
        if(state==RINGING||!empty(number)&&!placeholder||!anonymous)real.add(id);
        if(real.contains(id))return REAL;
        if(placeholder)return VOICE;
        if(type!=0&&type!=9)return REAL; // Emergency and service calls.
        if(state!=ACTIVE)active.remove(id);
        else if(now-first(active,id,now)>=SETTLE)return VOICE;
        return now-first(seen,id,now)>=DOUBT?REAL:UNSURE;
    }
    private static long first(Map<String,Long> times,String id,long now){
        Long at=times.get(id);
        if(at==null){times.put(id,now);return now;}
        return at;
    }
    private static boolean empty(String text){return text==null||text.trim().isEmpty();}
    /** 10000000 and the like, at least 7 digits. No real number looks like that. */
    static boolean placeholder(String number){return number!=null&&number.trim().matches("\\+?10{6,}");}
}
