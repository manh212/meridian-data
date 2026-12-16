package vn.meridian.instrumental;

import android.content.Context;
import com.google.android.accessibility.talkback.appstore.PluginCommandHost;
import java.lang.ref.WeakReference;

public final class Commands {
    private static volatile WeakReference<MainActivity> target=new WeakReference<>(null);
    static void bind(MainActivity a){target=new WeakReference<>(a);}
    static void unbind(MainActivity a){if(target.get()==a)target.clear();}
    public abstract static class Run implements PluginCommandHost {
        abstract int id();
        @Override public String execute(Context c,String focus,String clipboard){
            MainActivity a=target.get();
            if(a==null)return "Mở Meridian Studio";
            a.hostActivity().runOnUiThread(()->a.command(id()));
            return null;
        }
    }
    public static final class Play extends Run {int id(){return 0;}}
    public static final class Bar extends Run {int id(){return 1;}}
    public static final class Prev extends Run {int id(){return 2;}}
    public static final class Next extends Run {int id(){return 3;}}
    public static final class PrevLayer extends Run {int id(){return 4;}}
    public static final class NextLayer extends Run {int id(){return 5;}}
    public static final class Keys extends Run {int id(){return 6;}}
    public static final class Undo extends Run {int id(){return 7;}}
    public static final class Redo extends Run {int id(){return 8;}}
    public static final class MarkA extends Run {int id(){return 9;}}
    public static final class MarkB extends Run {int id(){return 10;}}
    public static final class Metro extends Run {int id(){return 11;}}
    public static final class Solo extends Run {int id(){return 12;}}
    public static final class Save extends Run {int id(){return 13;}}
    public static final class Erase extends Run {int id(){return 14;}}
}
