package vn.ghiam.cuocgoi;

import java.util.LinkedHashMap;
import java.util.Map;

public final class AppCatalog {
    public static final Map<String,String> APPS = new LinkedHashMap<>();
    static {
        add("TikTok","com.zhiliaoapp.musically"); add("TikTok Đông Nam Á","com.ss.android.ugc.trill"); add("TikTok Lite","com.zhiliaoapp.musically.go");
        add("Hike (biến thể tên gói)","com.hike.chat.stickers");
        add("Facebook","com.facebook.katana");add("Facebook Lite","com.facebook.lite");add("Instagram","com.instagram.android");
        add("Discord","com.discord");add("Microsoft Teams","com.microsoft.teams");add("Google Chat","com.google.android.apps.dynamite");
        add("Snapchat","com.snapchat.android");add("Threema","ch.threema.app");
        add("Zalo","com.zing.zalo"); add("WhatsApp","com.whatsapp"); add("WhatsApp Business","com.whatsapp.w4b");
        add("Messenger","com.facebook.orca"); add("Messenger Lite","com.facebook.mlite"); add("Telegram","org.telegram.messenger");
        add("Plus Messenger","org.telegram.plus"); add("Signal","org.thoughtcrime.securesms"); add("Viber","com.viber.voip");
        add("LINE","jp.naver.line.android"); add("LINE Lite","com.linecorp.linelite"); add("Google Meet","com.google.android.apps.tachyon");
        add("Google Meet Meetings","com.google.android.apps.meetings"); add("Google Hangouts","com.google.android.talk");
        add("Zoom","us.zoom.videomeetings"); add("Skype","com.skype.raider"); add("Skype Lite","com.skype.m2");
        add("Skype for Business","com.microsoft.office.lync15"); add("Slack","com.Slack"); add("WeChat","com.tencent.mm");
        add("KakaoTalk","com.kakao.talk"); add("IMO","com.imo.android.imoim"); add("Botim","im.thebot.messenger");
        add("BiP","com.turkcell.bip"); add("Tango","com.sgiggle.production"); add("TextNow","com.enflick.android.TextNow");
        add("Vonage","com.vonage.TimeToCall"); add("Mail.ru Agent","ru.mail"); add("BBM","com.bbm"); add("Hike","com.bsb.hike");
        add("WhatsApp GB","com.gbwhatsapp"); add("WhatsApp OG","com.ogwhatsapp");
        add("Điện thoại Android","com.android.dialer"); add("Điện thoại Google","com.google.android.dialer");
        add("Điện thoại Samsung","com.samsung.android.dialer"); add("Cuộc gọi hệ thống","com.android.incallui");
    }
    private static void add(String name,String pkg) { APPS.put(pkg,name); }
    public static String label(String pkg) { return APPS.containsKey(pkg) ? APPS.get(pkg) : pkg; }
    public static boolean validPackage(String value) { return value != null && value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"); }
    private AppCatalog() {}
}
