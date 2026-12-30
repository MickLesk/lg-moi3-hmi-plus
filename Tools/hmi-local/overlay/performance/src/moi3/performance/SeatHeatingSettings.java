package moi3.performance;

/** Rows of the Seat heating page. Values come from snapshots; showing the page only reads the vehicle. */
final class SeatHeatingSettings {
    static final int TAP=620,HOLD=621,HOLD_TIME=622,AUTOMATIC=623,LIMIT=624,LEVEL=625,PASSENGER=626;
    static final int OUTSIDE=627,SEATS=628,LAST_START=629;
    static final int STEERING=630,STEERING_LEVEL=631,SEAT_OFF=632,STEERING_OFF=633;
    private SeatHeatingSettings(){}

    static int[] kinds(){return new int[]{TAP,HOLD,HOLD_TIME,AUTOMATIC,LIMIT,LEVEL,PASSENGER,SEAT_OFF,STEERING,STEERING_LEVEL,STEERING_OFF,OUTSIDE,SEATS,LAST_START};}
    static boolean owns(int kind){return kind>=TAP&&kind<=STEERING_OFF;}
    static boolean information(int kind){return kind>=OUTSIDE&&kind<=LAST_START;}
    static boolean isBoolean(int kind){return kind==TAP||kind==HOLD||kind==AUTOMATIC||kind==PASSENGER||kind==STEERING;}
    static boolean available(){return !SeatHeating.unsupported();}

    /** Choices that depend on a switched-off feature stay visible but cannot be changed. */
    static boolean enabled(int kind){
        if(!SeatHeating.loaded())return false;
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return now.hold;
        if(kind==STEERING)return now.automatic&&!SeatHeating.steeringMissing();
        if(kind==STEERING_LEVEL||kind==STEERING_OFF)return now.automatic&&now.steering&&!SeatHeating.steeringMissing();
        return kind!=LIMIT&&kind!=LEVEL&&kind!=PASSENGER&&kind!=SEAT_OFF||now.automatic;
    }
    static String label(int kind){
        switch(kind){
            case TAP:return TileText.text("seat.tap");
            case HOLD:return TileText.text("seat.hold");
            case HOLD_TIME:return TileText.text("seat.holdTime");
            case AUTOMATIC:return TileText.text("seat.automatic");
            case LIMIT:return TileText.text("seat.limit");
            case LEVEL:return TileText.text("seat.level");
            case PASSENGER:return TileText.text("seat.passenger");
            case STEERING:return TileText.text("seat.steering");
            case STEERING_LEVEL:return TileText.text("seat.steeringLevel");
            case SEAT_OFF:return TileText.text("seat.seatOff");
            case STEERING_OFF:return TileText.text("seat.steeringOff");
            case OUTSIDE:return TileText.format("seat.outside",outside());
            case SEATS:return seats();
            default:return TileText.format("seat.lastStart",lastStart());
        }
    }
    static boolean checked(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        return kind==TAP?now.tap:kind==HOLD?now.hold:kind==AUTOMATIC?now.automatic:kind==STEERING?now.steering:now.passenger;
    }
    static void toggle(int kind){
        if(!enabled(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==TAP?now.withTap(!now.tap):kind==HOLD?now.withHold(!now.hold):
                kind==AUTOMATIC?now.withAutomatic(!now.automatic):kind==STEERING?now.withSteering(!now.steering):now.withPassenger(!now.passenger));
    }
    static int count(int kind){
        if(kind==SEAT_OFF||kind==STEERING_OFF)return SeatHeatingPreferences.OFF_MINUTES.length;
        return kind==HOLD_TIME?SeatHeatingPreferences.HOLD_MILLIS.length:kind==LIMIT?SeatHeatingPreferences.LIMITS.length:3;
    }
    static int selected(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return SeatHeatingPreferences.index(SeatHeatingPreferences.HOLD_MILLIS,now.holdMillis);
        if(kind==SEAT_OFF||kind==STEERING_OFF)return SeatHeatingPreferences.index(SeatHeatingPreferences.OFF_MINUTES,kind==SEAT_OFF?now.seatOff:now.steeringOff);
        if(kind==STEERING_LEVEL)return now.steeringLevel-1;
        return kind==LIMIT?SeatHeatingPreferences.index(SeatHeatingPreferences.LIMITS,now.limit):now.level-1;
    }
    static String option(int kind,int index){
        if(kind==HOLD_TIME)return TileText.format("scope.duration",SeatHeatingPreferences.HOLD_MILLIS[index]/1000.0);
        if(kind==SEAT_OFF||kind==STEERING_OFF)return index==0?TileText.text("seat.never"):TileText.format("seat.minutes",SeatHeatingPreferences.OFF_MINUTES[index]);
        return kind==LIMIT?TileText.format("seat.degrees",SeatHeatingPreferences.LIMITS[index]):String.valueOf(index+1);
    }
    static void select(int kind,int index){
        if(!enabled(kind)||index<0||index>=count(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==HOLD_TIME?now.withHoldMillis(SeatHeatingPreferences.HOLD_MILLIS[index]):
                kind==LIMIT?now.withLimit(SeatHeatingPreferences.LIMITS[index]):
                kind==SEAT_OFF?now.withSeatOff(SeatHeatingPreferences.OFF_MINUTES[index]):
                kind==STEERING_OFF?now.withSteeringOff(SeatHeatingPreferences.OFF_MINUTES[index]):
                kind==STEERING_LEVEL?now.withSteeringLevel(index+1):now.withLevel(index+1));
    }

    private static String outside(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return state==null||Double.isNaN(state.temp)?TileText.text("seat.unknown"):
            TileText.format("seat.degrees",SeatHeatingAutomatic.rounded(state.temp));
    }
    private static String seats(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return TileText.format("seat.seats",level(state==null?null:state.driver),level(state==null?null:state.passenger));
    }
    private static String level(SeatHeatingService.Seat seat){
        if(seat==null||!seat.known)return TileText.text("seat.unknown");
        return seat.on?TileText.format("seat.levelValue",seat.level):TileText.text("common.off");
    }
    private static String lastStart(){
        if(!SeatHeating.preferences().automatic)return TileText.text("common.off");
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return text(state==null?new SeatHeatingAutomatic.Outcome("seat.result.waiting",null):state.result);
    }
    private static String text(SeatHeatingAutomatic.Outcome outcome){
        if(outcome.wheel!=null)return text(new SeatHeatingAutomatic.Outcome(outcome.key,outcome.value,outcome.driver,outcome.passenger,null))+
            " · "+TileText.format("seat.wheel",text(outcome.wheel));
        if(outcome.driver!=null&&outcome.passenger!=null)
            return TileText.format("seat.seats",text(outcome.driver),text(outcome.passenger));
        if(outcome.driver!=null)return text(outcome.driver);
        return outcome.value==null?TileText.text(outcome.key):TileText.format(outcome.key,outcome.value);
    }
}
