package vn.ghiam.cuocgoi;
/** Streaming PCM16 speech processing. Independent histories per channel; never changes timing. */
final class SpeechDsp {
 static final class Config {int highpass,notch,noise;boolean autoGain,limiter=true;double gainDb,bassDb,midDb,trebleDb;}
 private final Config c;private final int channels,rate;private final double hp,aLow,aHigh,ncos,r=.995,norm;private final double[][] state;
 SpeechDsp(int sampleRate,int count,Config config){rate=sampleRate;channels=count;c=config;hp=Math.exp(-2*Math.PI*c.highpass/rate);aLow=1-Math.exp(-2*Math.PI*250/rate);aHigh=1-Math.exp(-2*Math.PI*3500/rate);ncos=2*Math.cos(2*Math.PI*c.notch/rate);norm=c.notch>0?(1+r*ncos+r*r)/(2+ncos):1;state=new double[channels][10];for(double[] s:state){s[7]=1;s[9]=1;}}
 void process(byte[] data,int bytes){for(int i=0;i+1<bytes;i+=2){int ch=(i/2)%channels;double[] s=state[ch];double x=(short)((data[i]&255)|(data[i+1]<<8))/32768.0;
  if(c.highpass>0){double y=hp*(s[1]+x-s[0]);s[0]=x;s[1]=y;x=y;}
  if(c.notch>0&&c.notch<rate*.45){double y=norm*(x-ncos*s[2]+s[3])+r*ncos*s[4]-r*r*s[5];s[3]=s[2];s[2]=x;s[5]=s[4];s[4]=y;x=y;}
  double sq=x*x;s[6]+=(sq>s[6]?.005:.0002)*(sq-s[6]);double rms=Math.sqrt(s[6]);
  if(c.noise>0){double floor=c.noise==1?.35:c.noise==2?.16:.06;double threshold=c.noise==1?.002:c.noise==2?.004:.008;double ratio=Math.min(1,rms/threshold),target=floor+(1-floor)*ratio*ratio;s[7]+=(target>s[7]?.02:.0003)*(target-s[7]);x*=s[7];}
  if(c.autoGain){double target=rms>.004?Math.min(4,Math.max(.25,.13/rms)):1;s[9]+=(target<s[9]?.001:.00005)*(target-s[9]);x*=s[9];}
  // Three broad voice tone bands. Additional state kept separately to avoid sharing filter histories.
  double[] eq=tones[ch];eq[0]+=aLow*(x-eq[0]);eq[1]+=aHigh*(x-eq[1]);x=(eq[0]*Math.pow(10,c.bassDb/20)+(eq[1]-eq[0])*Math.pow(10,c.midDb/20)+(x-eq[1])*Math.pow(10,c.trebleDb/20))*Math.pow(10,c.gainDb/20);
  if(c.limiter&&Math.abs(x)>.9){double excess=Math.abs(x)-.9;x=Math.copySign(.9+excess/(1+excess/.1),x);}int value=(int)Math.round(Math.max(-1,Math.min(32767/32768.0,x))*32768);data[i]=(byte)value;data[i+1]=(byte)(value>>8);
 }}
 private final double[][] tones=new double[8][2];
 static Config call(android.content.Context context){android.content.SharedPreferences p=context.getSharedPreferences("recorder",0);Config c=new Config();c.gainDb=p.getInt("call_gain",0);c.highpass=p.getInt("call_highpass",0);c.notch=p.getInt("call_notch",0);c.noise=p.getInt("call_noise",0);c.autoGain=p.getBoolean("call_agc",false);c.limiter=p.getBoolean("call_limiter",true);return c;}
}
