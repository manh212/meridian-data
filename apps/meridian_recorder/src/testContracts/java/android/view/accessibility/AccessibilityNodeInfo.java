package android.view.accessibility;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class AccessibilityNodeInfo {
    private final LinkedHashMap<Integer,AccessibilityAction> actions=new LinkedHashMap<>();
    public void addAction(AccessibilityAction action){actions.put(action.getId(),action);}
    public boolean removeAction(AccessibilityAction action){return actions.remove(action.getId())!=null;}
    public List<AccessibilityAction> getActionList(){return new ArrayList<>(actions.values());}

    public static final class AccessibilityAction {
        public static final AccessibilityAction ACTION_LONG_CLICK=new AccessibilityAction(32,"Nhấn giữ");
        private final int id;
        private final CharSequence label;
        public AccessibilityAction(int id,CharSequence label){this.id=id;this.label=label;}
        public int getId(){return id;}
        public CharSequence getLabel(){return label;}
    }
}
