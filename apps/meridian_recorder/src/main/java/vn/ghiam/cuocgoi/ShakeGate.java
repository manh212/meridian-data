package vn.ghiam.cuocgoi;
/** Two separated acceleration peaks, a return below 1.2g and a cooldown reject isolated bumps. */
final class ShakeGate {
 static final float[] THRESHOLDS={1.6f,2f,2.5f,3f,3.8f};
 private long first=-1,last=-10000;private boolean above;
 boolean sample(float g,long now,int level){if(g<1.2f)above=false;float threshold=THRESHOLDS[Math.max(0,Math.min(4,level-1))];if(g<threshold||above||now-last<2500)return false;above=true;if(first>=0&&now-first>=120&&now-first<=700){first=-1;last=now;return true;}if(first<0||now-first>700)first=now;return false;}
 void reset(){first=-1;above=false;last=-10000;}
}
