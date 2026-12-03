package vn.ghiam.cuocgoi;
import org.junit.Test;import static org.junit.Assert.*;
public class ShakeGateTests {
 @Test public void oneBumpDoesNotStop(){ShakeGate g=new ShakeGate();assertFalse(g.sample(4,0,3));assertFalse(g.sample(1,200,3));assertFalse(g.sample(1,500,3));}
 @Test public void holdingHighAccelerationIsNotShaking(){ShakeGate g=new ShakeGate();for(int t=0;t<2000;t+=150)assertFalse(g.sample(4,t,3));}
 @Test public void twoSeparatedPeaksStopOnce(){ShakeGate g=new ShakeGate();assertFalse(g.sample(3,0,3));assertFalse(g.sample(1,130,3));assertTrue(g.sample(3,250,3));assertFalse(g.sample(1,400,3));assertFalse(g.sample(4,550,3));}
 @Test public void slowBumpsDoNotCombine(){ShakeGate g=new ShakeGate();assertFalse(g.sample(4,0,3));assertFalse(g.sample(1,300,3));assertFalse(g.sample(4,900,3));}
 @Test public void strongerLevelRejectsMildMotion(){ShakeGate g=new ShakeGate();assertFalse(g.sample(2.1f,0,5));assertFalse(g.sample(1,150,5));assertFalse(g.sample(2.1f,300,5));ShakeGate easy=new ShakeGate();assertFalse(easy.sample(2.1f,0,1));easy.sample(1,150,1);assertTrue(easy.sample(2.1f,300,1));}
 @Test public void resetAndCooldownAllowNextIntentionalShake(){ShakeGate g=new ShakeGate();g.sample(4,0,3);g.sample(1,150,3);assertTrue(g.sample(4,300,3));g.sample(1,3000,3);assertFalse(g.sample(4,3100,3));g.sample(1,3250,3);assertTrue(g.sample(4,3400,3));g.reset();assertFalse(g.sample(4,0,3));g.sample(1,150,3);assertTrue(g.sample(4,300,3));}
}
