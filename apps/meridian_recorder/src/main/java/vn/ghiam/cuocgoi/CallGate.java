package vn.ghiam.cuocgoi;

/** Debounce call state; never infer a completed call from a brief window switch. */
public final class CallGate {
    private long candidateAt = -1, endedAt = -1;
    private String candidate = "";
    public String step(boolean armed, boolean recording, boolean selected, String pkg, int mode, long now) {
        return step(armed,recording,selected,pkg,mode,now,1500);
    }
    public String step(boolean armed,boolean recording,boolean selected,String pkg,int mode,long now,long delay){
        delay=Math.max(0,Math.min(5000,delay));
        if (!armed) { reset(); return ""; }
        boolean call = mode == 2 || mode == 3;
        if (recording) {
            candidateAt = -1;
            if (call) endedAt = -1;
            else if (endedAt < 0) endedAt = now;
            else if (now - endedAt >= 3000) { reset(); return "STOP"; }
        } else if (call && selected && pkg != null && !pkg.isEmpty()) {
            if (!pkg.equals(candidate) || candidateAt < 0) { candidate = pkg; candidateAt = now; }
            if (now - candidateAt >= delay) { candidateAt = -1; return "START:" + pkg; }
        } else { candidateAt = -1; candidate = ""; }
        return "";
    }
    public void reset() { candidateAt = endedAt = -1; candidate = ""; }
}
