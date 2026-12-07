package vn.ghiam.cuocgoi;

import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;

/** Exposes actions to any accessibility service; does not intercept a screen reader's gestures. */
final class AccessibleActions extends View.AccessibilityDelegate {
    private final LinkedHashMap<Integer,String> labels=new LinkedHashMap<>();
    private final Map<Integer,Runnable> tasks=new HashMap<>();
    private boolean omitLongClick;
    AccessibleActions withoutLongClick(){omitLongClick=true;return this;}
    AccessibleActions add(int id,String label,Runnable task){labels.put(id,label);tasks.put(id,task);return this;}
    public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(view,info);if(omitLongClick)info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);for(Map.Entry<Integer,String> entry:labels.entrySet())info.addAction(new AccessibilityNodeInfo.AccessibilityAction(entry.getKey(),entry.getValue()));}
    public boolean performAccessibilityAction(View view,int action,Bundle args){Runnable task=tasks.get(action);if(task!=null){task.run();return true;}return super.performAccessibilityAction(view,action,args);}
}
