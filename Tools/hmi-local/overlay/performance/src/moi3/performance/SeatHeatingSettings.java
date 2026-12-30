package moi3.performance;

/** Rows of the Seat heating page. Values come from snapshots; showing the page only reads the vehicle. */
final class SeatHeatingSettings {
    static final int TAP=620,HOLD=621,HOLD_TIME=622,AUTOMATIC=623,LIMIT=624,LEVEL=625,PASSENGER=626;
    static final int OUTSIDE=627,SEATS=628,LAST_START=629;
    static final int SEAT_OFF=631,WHEEL=632,WHEEL_LEVEL=633,WHEEL_OFF=634,WHEEL_STATE=635;
    private SeatHeatingSettings(){}

    static int[] kinds(){return new int[]{TAP,HOLD,HOLD_TIME,AUTOMATIC,LIMIT,LEVEL,PASSENGER,SEAT_OFF,WHEEL,WHEEL_LEVEL,WHEEL_OFF,OUTSIDE,SEATS,LAST_START,WHEEL_STATE};}
    static boolean owns(int kind){return kind>=TAP&&kind<=LAST_START||kind>=SEAT_OFF&&kind<=WHEEL_STATE;}
    static boolean information(int kind){return kind>=OUTSIDE&&kind<=LAST_START||kind==WHEEL_STATE;}
    static boolean isBoolean(int kind){return kind==TAP||kind==HOLD||kind==AUTOMATIC||kind==WHEEL;}
    static boolean available(){return !SeatHeating.unsupported();}
    /** The steering wheel rows disappear when the vehicle has no steering wheel heating. */
    static boolean visible(int kind){return kind<WHEEL||kind>WHEEL_STATE||!SeatHeating.noWheel();}
    /** Eight choices need the compact dropdown rows. */
    static boolean longChoice(int kind){return kind==LIMIT||kind==SEAT_OFF||kind==WHEEL_OFF;}

    /** Choices that depend on a switched-off feature stay visible but cannot be changed. */
    static boolean enabled(int kind){
        if(!SeatHeating.loaded())return false;
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return now.hold;
        if(kind==WHEEL_LEVEL||kind==WHEEL_OFF)return now.automatic&&now.wheel;
        return kind!=LIMIT&&kind!=LEVEL&&kind!=PASSENGER&&kind!=SEAT_OFF&&kind!=WHEEL||now.automatic;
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
            case SEAT_OFF:return TileText.text("seat.seatOff");
            case WHEEL:return TileText.text("seat.wheel");
            case WHEEL_LEVEL:return TileText.text("seat.wheelLevel");
            case WHEEL_OFF:return TileText.text("seat.wheelOff");
            case WHEEL_STATE:return wheel();
            case OUTSIDE:return TileText.format("seat.outside",outside());
            case SEATS:return seats();
            default:return TileText.format("seat.lastStart",lastStart());
        }
    }
    static boolean checked(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        return kind==TAP?now.tap:kind==HOLD?now.hold:kind==WHEEL?now.wheel:now.automatic;
    }
    static void toggle(int kind){
        if(!enabled(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==TAP?now.withTap(!now.tap):kind==HOLD?now.withHold(!now.hold):kind==WHEEL?now.withWheel(!now.wheel):now.withAutomatic(!now.automatic));
    }
    static int count(int kind){
        return kind==HOLD_TIME?SeatHeatingPreferences.HOLD_MILLIS.length:kind==LIMIT?SeatHeatingPreferences.LIMITS.length:longChoice(kind)?SeatHeatingPreferences.OFF_MINUTES.length:3;
    }
    static int selected(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return SeatHeatingPreferences.index(SeatHeatingPreferences.HOLD_MILLIS,now.holdMillis);
        if(kind==PASSENGER)return now.passenger;
        if(kind==SEAT_OFF||kind==WHEEL_OFF)return SeatHeatingPreferences.index(SeatHeatingPreferences.OFF_MINUTES,kind==SEAT_OFF?now.seatOff:now.wheelOff);
        if(kind==WHEEL_LEVEL)return now.wheelLevel-1;
        return kind==LIMIT?SeatHeatingPreferences.index(SeatHeatingPreferences.LIMITS,now.limit):now.level-1;
    }
    static String option(int kind,int index){
        if(kind==HOLD_TIME)return TileText.format("scope.duration",SeatHeatingPreferences.HOLD_MILLIS[index]/1000.0);
        if(kind==PASSENGER)return TileText.text(PASSENGER_OPTIONS[index]);
        if(kind==SEAT_OFF||kind==WHEEL_OFF)return index==0?TileText.text("seat.passenger.never"):TileText.format("seat.minutes",SeatHeatingPreferences.OFF_MINUTES[index]);
        return kind==LIMIT?TileText.format("seat.degrees",SeatHeatingPreferences.LIMITS[index]):String.valueOf(index+1);
    }
    static void select(int kind,int index){
        if(!enabled(kind)||index<0||index>=count(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==HOLD_TIME?now.withHoldMillis(SeatHeatingPreferences.HOLD_MILLIS[index]):
                kind==LIMIT?now.withLimit(SeatHeatingPreferences.LIMITS[index]):
                kind==PASSENGER?now.withPassenger(index):
                kind==SEAT_OFF?now.withSeatOff(SeatHeatingPreferences.OFF_MINUTES[index]):
                kind==WHEEL_OFF?now.withWheelOff(SeatHeatingPreferences.OFF_MINUTES[index]):
                kind==WHEEL_LEVEL?now.withWheelLevel(index+1):now.withLevel(index+1));
    }

    private static final String[] PASSENGER_OPTIONS={"seat.passenger.never","seat.passenger.always","seat.passenger.belted"};

    private static String outside(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return state==null||Double.isNaN(state.temp)?TileText.text("seat.unknown"):
            TileText.format("seat.degrees",SeatHeatingAutomatic.rounded(state.temp));
    }
    private static String seats(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return TileText.format("seat.seats",level(state==null?null:state.driver),level(state==null?null:state.passenger)+belt(state));
    }
    /** Shown with "when belted", so the page tells whether this vehicle reports the belt at all. */
    private static String belt(SeatHeatingAutomatic state){
        if(state==null||SeatHeating.preferences().passenger!=SeatHeatingPreferences.PASSENGER_BELTED)return "";
        return ", "+TileText.text(state.belt==1?"seat.belted":state.belt==0?"seat.result.notBelted":"seat.result.noBelt");
    }
    private static String level(SeatHeatingService.Seat seat){
        if(seat==null||!seat.known)return TileText.text("seat.unknown");
        if(seat.plain)return TileText.text(seat.on?"common.on":"common.off");
        return seat.on?TileText.format("seat.levelValue",seat.level):TileText.text("common.off");
    }
    private static String wheel(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        SeatHeatingPreferences now=SeatHeating.preferences();
        return TileText.format("seat.wheelState",level(state==null?null:state.wheel),!now.automatic||!now.wheel?TileText.text("common.off"):
            text(state==null?new SeatHeatingAutomatic.Outcome("seat.result.waiting",null):state.wheelResult));
    }
    private static String lastStart(){
        if(!SeatHeating.preferences().automatic)return TileText.text("common.off");
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return text(state==null?new SeatHeatingAutomatic.Outcome("seat.result.waiting",null):state.result);
    }
    private static String text(SeatHeatingAutomatic.Outcome outcome){
        if(outcome.driver!=null&&outcome.passenger!=null)
            return TileText.format("seat.seats",text(outcome.driver),text(outcome.passenger));
        if(outcome.driver!=null)return text(outcome.driver);
        return outcome.value==null?TileText.text(outcome.key):TileText.format(outcome.key,outcome.value);
    }
}
