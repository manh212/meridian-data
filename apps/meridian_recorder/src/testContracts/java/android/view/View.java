package android.view;

import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

public class View {
    public static class AccessibilityDelegate {
        public void onInitializeAccessibilityNodeInfo(View view,AccessibilityNodeInfo info){}
        public boolean performAccessibilityAction(View view,int action,Bundle args){return false;}
    }
}
