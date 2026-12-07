package vn.ghiam.cuocgoi;

import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RecorderFileActionsTest {
    public static void main(String[] args){
        for(boolean favorite:new boolean[]{false,true})for(boolean protectedFile:new boolean[]{false,true}){
            List<RecorderFileActions.Action> commands=RecorderFileActions.forFile(favorite,protectedFile);
            EnumSet<RecorderFileActions.Command> found=EnumSet.noneOf(RecorderFileActions.Command.class);
            Set<String> labels=new HashSet<>();
            for(RecorderFileActions.Action action:commands){
                require(found.add(action.command),"Duplicate command");
                require(labels.add(action.label),"Duplicate spoken label");
                require(!action.label.contains("Tùy chọn"),"Hidden submenu in action cycle");
            }
            require(found.equals(EnumSet.allOf(RecorderFileActions.Command.class)),"Missing file command");
            require(label(commands,RecorderFileActions.Command.FAVORITE).equals(favorite?"Bỏ yêu thích":"Đánh dấu yêu thích"),"Stale favorite label");
            require(label(commands,RecorderFileActions.Command.PIN).equals(protectedFile?"Đổi hoặc gỡ PIN tệp":"Đặt PIN tệp"),"Stale protection label");
        }
        List<String> calls=new ArrayList<>();
        AccessibleActions first=bind("first",calls),second=bind("second",calls);
        AccessibilityNodeInfo node=new AccessibilityNodeInfo();
        node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
        first.onInitializeAccessibilityNodeInfo(new View(),node);
        require(node.getActionList().size()==RecorderFileActions.Command.values().length,"Extra accessibility stop or missing action");
        for(AccessibilityNodeInfo.AccessibilityAction action:node.getActionList()){
            require(action.getId()!=32,"Options remains in the swipe cycle");
            require(first.performAccessibilityAction(new View(),action.getId(),null),"First file action not handled");
            require(second.performAccessibilityAction(new View(),action.getId(),null),"Second file action not handled");
        }
        for(int n=0;n<calls.size();n+=2){
            require(calls.get(n).startsWith("first:"),"Action targeted the wrong recording");
            require(calls.get(n+1).startsWith("second:"),"Action targeted the wrong recording");
            require(calls.get(n).substring(6).equals(calls.get(n+1).substring(7)),"Inconsistent action dispatch");
        }
        require(!first.performAccessibilityAction(new View(),-999,null),"Unknown action was consumed");
        AccessibleActions ordinary=new AccessibleActions().add(100,"Action",()->{});
        AccessibilityNodeInfo original=new AccessibilityNodeInfo();original.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
        ordinary.onInitializeAccessibilityNodeInfo(new View(),original);
        require(original.getActionList().size()==2,"Unrelated player/camera long-click behavior changed");
        System.out.println("Recorder file actions: state labels, complete command exposure, file targeting and long-click isolation passed");
    }

    private static AccessibleActions bind(String file,List<String> calls){
        AccessibleActions delegate=new AccessibleActions().withoutLongClick();
        for(RecorderFileActions.Action action:RecorderFileActions.forFile(false,false))delegate.add(1000+action.command.ordinal(),action.label,()->calls.add(file+":"+action.command));
        return delegate;
    }

    private static String label(List<RecorderFileActions.Action> actions,RecorderFileActions.Command command){
        for(RecorderFileActions.Action action:actions)if(action.command==command)return action.label;
        throw new AssertionError("Missing command: "+command);
    }

    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
