package vn.meridian.instrumental;

import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;

class Actions extends View.AccessibilityDelegate {
    private final int base;
    private final ArrayList<String> names=new ArrayList<>();
    private final ArrayList<Runnable> tasks=new ArrayList<>();

    private MainActivity owner;
    private Runnable forward,backward;
    Actions steps(String next,Runnable f,String prev,Runnable b){
        forward=f;backward=b;
        return add(next,f).add(prev,b);
    }
    Actions(View view,int group,MainActivity owner){this(view,group);this.owner=owner;}
    @Override public void sendAccessibilityEvent(View v,int type){
        if(owner!=null){
            if(type==32768)owner.focused(v.getTag());
            if(type==65536)owner.focused(null);
        }
        super.sendAccessibilityEvent(v,type);
    }
    Actions(View view,int group){
        base=0x7f0b5000+group*128;
        view.setAccessibilityDelegate(this);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    Actions add(String name,Runnable task){
        names.add(name);
        tasks.add(task);
        return this;
    }
    @Override public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo node){
        super.onInitializeAccessibilityNodeInfo(view,node);
        if(forward!=null){
            node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }
        for(int i=0;i<names.size();i++)node.addAction(new AccessibilityNodeInfo.AccessibilityAction(base+i,names.get(i)));
    }
    @Override public boolean performAccessibilityAction(View view,int id,Bundle data){
        if(!view.isShown()||!view.isEnabled())return false;
        if(id==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD && forward!=null){forward.run();return true;}
        if(id==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD && backward!=null){backward.run();return true;}
        int k=id-base;
        if(k<0||k>=tasks.size())return super.performAccessibilityAction(view,id,data);
        tasks.get(k).run();
        return true;
    }
}
