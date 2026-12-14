package vn.ghiam.cuocgoi;

import java.text.Normalizer;
import java.util.Locale;

/** Direction and identity are independent: an unknown caller can have a known direction. */
final class CallDirectionPolicy {
    static final int UNKNOWN=0, INCOMING=1, OUTGOING=2;
    static final String KEY="call_direction_filter";
    static final String[] CHOICES={"Tất cả", "Chỉ cuộc gọi đi", "Chỉ cuộc gọi đến", "Chỉ cuộc gọi chưa rõ chiều"};
    static int safeFilter(int filter){return filter>=0&&filter<CHOICES.length?filter:0;}
    static boolean allows(int filter,int direction){switch(safeFilter(filter)){case 1:return direction==OUTGOING;case 2:return direction==INCOMING;case 3:return direction==UNKNOWN;default:return true;}}
    static String label(int direction){return direction==INCOMING?"Cuộc gọi đến":direction==OUTGOING?"Cuộc gọi đi":"Cuộc gọi chưa được xác định";}
    static String normalize(String text){return Normalizer.normalize(text==null?"":text,Normalizer.Form.NFD).replaceAll("\\p{M}+","").toLowerCase(Locale.ROOT).replace('đ','d').replaceAll("[^a-z0-9 ]"," ").replaceAll("\\s+"," ").trim();}
    private static boolean phrase(String text,String phrase){return (" "+text+" ").contains(" "+phrase+" ");}
    static boolean terminal(String text){String n=normalize(text);for(String p:new String[]{"missed call","cuoc goi nho","call ended","cuoc goi da ket thuc","declined call"})if(phrase(n,p))return true;return false;}
    static int notificationDirection(int callType,String text){
        if(callType==1||callType==3)return INCOMING; // Android CallStyle incoming / screening.
        String normalized=normalize(text);
        // Completed and missed calls must not seed a future call's direction.
        if(terminal(text))return UNKNOWN;
        boolean incoming=false,outgoing=false;
        for(String p:new String[]{"incoming call","incoming video call","incoming voice call","cuoc goi den","cuoc goi video den","cuoc goi thoai den"})incoming|=phrase(normalized,p);
        for(String p:new String[]{"outgoing call","outgoing video call","outgoing voice call","cuoc goi di","dang quay so","dialing","dialling"})outgoing|=phrase(normalized,p);
        // 'Ongoing', 'calling' and lack of an Answer action do not prove outgoing.
        return incoming==outgoing?UNKNOWN:incoming?INCOMING:OUTGOING;
    }
    static final class PhoneState {
        private int previous=-1,direction=UNKNOWN;
        int update(int state){
            if(state==0)direction=UNKNOWN;
            else if(state==1){if(previous==2)direction=UNKNOWN;else direction=INCOMING;}
            else if(state==2){if(previous==0)direction=OUTGOING;else if(previous<0)direction=UNKNOWN;}
            previous=state;return direction;
        }
        int direction(){return previous==0?UNKNOWN:direction;}
        void reset(){previous=-1;direction=UNKNOWN;}
    }
    private CallDirectionPolicy(){}
}
