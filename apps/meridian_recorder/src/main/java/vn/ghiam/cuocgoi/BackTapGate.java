package vn.ghiam.cuocgoi;
/** Two short Z-axis acceleration impulses with a quiet gap; a sensor heuristic, not a hardware back-tap API. */
final class BackTapGate {
 private float gravity=9.81f;private long first,lastImpulse;private boolean high,initialized;
 boolean sample(float z,long now,int level){if(!initialized){gravity=z;initialized=true;return false;}gravity+=.08f*(z-gravity);float impulse=Math.abs(z-gravity),threshold=new float[]{1.2f,1.8f,2.5f,3.3f,4.4f}[Math.max(0,Math.min(4,level-1))];boolean peak=impulse>threshold;if(!peak){high=false;return false;}if(high)return false;high=true;if(now-lastImpulse<75)return false;lastImpulse=now;if(first>0&&now-first>=120&&now-first<=480){first=0;return true;}first=now;return false;}
 void reset(){first=lastImpulse=0;high=false;initialized=false;gravity=9.81f;}
}
