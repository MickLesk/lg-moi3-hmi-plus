package moi3.performance;

/** Rows of the Seat heating page. Values come from snapshots; showing the page only reads the vehicle. */
final class SeatHeatingSettings {
    static final int TAP=620,HOLD=621,HOLD_TIME=622,AUTOMATIC=623,LIMIT=624,LEVEL=625,PASSENGER=626;
    static final int OUTSIDE=627,SEATS=628,LAST_START=629;
    static final int STEERING=630,STEERING_LEVEL=631,SEAT_OFF=632,STEERING_OFF=633,FADE=634,FADE_PAGE=635,FADE_HIGH=636,FADE_MIDDLE=637,FADE_PLAN=638;
    private SeatHeatingSettings(){}

    static int[] kinds(){return new int[]{TAP,HOLD,HOLD_TIME,AUTOMATIC,LIMIT,LEVEL,PASSENGER,FADE_PAGE,SEAT_OFF,FADE,FADE_HIGH,FADE_MIDDLE,FADE_PLAN,STEERING,STEERING_LEVEL,STEERING_OFF,OUTSIDE,SEATS,LAST_START};}
    static boolean owns(int kind){return kind>=TAP&&kind<=FADE_PLAN;}
    /** Rows of the submenu for the heating time of the seats. */
    static boolean step(int kind){return kind==SEAT_OFF||kind==FADE||kind>=FADE_HIGH&&kind<=FADE_PLAN;}
    static int page(int kind){return step(kind)?ClusterSettingsNavigation.SEAT_FADE:ClusterSettingsNavigation.SEAT_HEATING;}
    static boolean ownsPage(int page){return page==ClusterSettingsNavigation.SEAT_HEATING||page==ClusterSettingsNavigation.SEAT_FADE;}
    static boolean information(int kind){return kind>=OUTSIDE&&kind<=LAST_START||kind==FADE_PLAN;}
    static boolean isBoolean(int kind){return kind==TAP||kind==HOLD||kind==AUTOMATIC||kind==PASSENGER||kind==STEERING||kind==FADE;}
    static boolean available(){return !SeatHeating.unsupported();}

    /** Choices that depend on a switched-off feature stay visible but cannot be changed. */
    static boolean enabled(int kind){
        if(!SeatHeating.loaded())return false;
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return now.hold;
        if(kind==FADE)return now.automatic&&now.seatOff>0;
        if(kind==FADE_HIGH||kind==FADE_MIDDLE)return now.automatic&&now.fading();
        if(kind==LEVEL)return now.automatic&&!now.fading(); // the reduction sets the levels itself
        if(kind==STEERING)return now.automatic&&!SeatHeating.steeringMissing();
        if(kind==STEERING_LEVEL||kind==STEERING_OFF)return now.automatic&&now.steering&&!SeatHeating.steeringMissing();
        return kind!=LIMIT&&kind!=PASSENGER&&kind!=SEAT_OFF&&kind!=FADE_PAGE||now.automatic;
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
            case FADE:return TileText.text("seat.fade");
            case FADE_PAGE:return TileText.text("seat.fadePage");
            case FADE_HIGH:return TileText.format("seat.fadeTime",3);
            case FADE_MIDDLE:return TileText.format("seat.fadeTime",2);
            case FADE_PLAN:return plan();
            case STEERING_OFF:return TileText.text("seat.steeringOff");
            case OUTSIDE:return TileText.format("seat.outside",outside());
            case SEATS:return seats();
            default:return TileText.format("seat.lastStart",lastStart());
        }
    }
    static boolean checked(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        return kind==TAP?now.tap:kind==HOLD?now.hold:kind==AUTOMATIC?now.automatic:kind==STEERING?now.steering:kind==FADE?now.fade:now.passenger;
    }
    static void toggle(int kind){
        if(!enabled(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==TAP?now.withTap(!now.tap):kind==HOLD?now.withHold(!now.hold):
                kind==AUTOMATIC?now.withAutomatic(!now.automatic):kind==STEERING?now.withSteering(!now.steering):kind==FADE?now.withFade(!now.fade):now.withPassenger(!now.passenger));
    }
    /** What the car will really get, also when the chosen times do not fit into the total. */
    private static String plan(){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(now.seatOff==0)return TileText.text("seat.fadeNeedsTime");
        return now.fade?TileText.format("seat.fadePlan",now.minutesAt(3),now.minutesAt(2),now.minutesAt(1),now.seatOff):
            TileText.format("seat.fixedPlan",now.level,now.seatOff);
    }
    static int count(int kind){
        if(kind==FADE_PAGE)return 1;
        if(kind==FADE_HIGH||kind==FADE_MIDDLE)return SeatHeatingPreferences.STEP_MINUTES.length;
        if(kind==SEAT_OFF||kind==STEERING_OFF)return SeatHeatingPreferences.OFF_MINUTES.length;
        return kind==HOLD_TIME?SeatHeatingPreferences.HOLD_MILLIS.length:kind==LIMIT?SeatHeatingPreferences.LIMITS.length:3;
    }
    static int selected(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return SeatHeatingPreferences.index(SeatHeatingPreferences.HOLD_MILLIS,now.holdMillis);
        if(kind==SEAT_OFF||kind==STEERING_OFF)return SeatHeatingPreferences.index(SeatHeatingPreferences.OFF_MINUTES,kind==SEAT_OFF?now.seatOff:now.steeringOff);
        if(kind==FADE_HIGH||kind==FADE_MIDDLE)return SeatHeatingPreferences.index(SeatHeatingPreferences.STEP_MINUTES,kind==FADE_HIGH?now.high:now.middle);
        if(kind==STEERING_LEVEL)return now.steeringLevel-1;
        return kind==LIMIT?SeatHeatingPreferences.index(SeatHeatingPreferences.LIMITS,now.limit):now.level-1;
    }
    static String option(int kind,int index){
        if(kind==HOLD_TIME)return TileText.format("scope.duration",SeatHeatingPreferences.HOLD_MILLIS[index]/1000.0);
        if(kind==SEAT_OFF||kind==STEERING_OFF)return index==0?TileText.text("seat.never"):TileText.format("seat.minutes",SeatHeatingPreferences.OFF_MINUTES[index]);
        if(kind==FADE_HIGH||kind==FADE_MIDDLE)return TileText.format("seat.minutes",SeatHeatingPreferences.STEP_MINUTES[index]);
        return kind==LIMIT?TileText.format("seat.degrees",SeatHeatingPreferences.LIMITS[index]):String.valueOf(index+1);
    }
    static void select(int kind,int index){
        if(!enabled(kind)||index<0||index>=count(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==HOLD_TIME?now.withHoldMillis(SeatHeatingPreferences.HOLD_MILLIS[index]):
                kind==LIMIT?now.withLimit(SeatHeatingPreferences.LIMITS[index]):
                kind==FADE_HIGH?now.withHigh(SeatHeatingPreferences.STEP_MINUTES[index]):
                kind==FADE_MIDDLE?now.withMiddle(SeatHeatingPreferences.STEP_MINUTES[index]):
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
