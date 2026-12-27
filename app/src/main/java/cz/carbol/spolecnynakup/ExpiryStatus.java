package cz.carbol.spolecnynakup;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

final class ExpiryStatus {
    static final int DEFAULT_DAYS=7;
    static long days(String expiry,LocalDate today){
        if(expiry==null||expiry.isEmpty())return Long.MAX_VALUE;
        try{return ChronoUnit.DAYS.between(today,LocalDate.parse(expiry));}
        catch(Exception e){return Long.MAX_VALUE;}
    }
    static int threshold(int value){return value==3||value==7||value==14||value==30?value:DEFAULT_DAYS;}
    static boolean approaching(long days,int threshold){return days>=0&&days<=threshold(threshold);}
    static int severity(long days){return days<0?-1:days<=3?3:days<=7?2:days<=30?1:0;}
    static String label(long days){
        if(days==Long.MAX_VALUE)return "Bez data";
        if(days<0)return "Prošlé";
        if(days==0)return "Dnes";
        if(days==1)return "1 den";
        if(days<=4)return days+" dny";
        return days+" dní";
    }
}
