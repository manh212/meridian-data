package vn.ghiam.cuocgoi;

/** Meridian Recorder 1.6.1: streaming, channel-independent modulated delays, ring modulation and filters. */
final class FunnyDsp {
    private final FunnySounds.Profile p;
    private final int rate, channels, size;
    private final double wet;
    private final float[][] delay;
    private final double[] low, previous, hp;
    private int offset;
    private long frame;
    FunnyDsp(int sampleRate,int count,EditOptions options) {
        rate=sampleRate;channels=count;p=FunnySounds.profile(options.funnyVoice);wet=options.funnyStrength/100.0;
        size=rate;delay=new float[channels][size];low=new double[channels];previous=new double[channels];hp=new double[channels];
    }
    private double read(int channel,double seconds) {
        double index=offset-seconds*rate;while(index<0)index+=size;
        int first=(int)index%size;double fraction=index-Math.floor(index);
        return delay[channel][first]*(1-fraction)+delay[channel][(first+1)%size]*fraction;
    }
    void process(byte[] bytes,int length) {
        for(int i=0;i+channels*2<=length;i+=channels*2,frame++) {
            double t=frame/(double)rate;
            for(int c=0;c<channels;c++) {
                int at=i+c*2;double x=(short)((bytes[at]&255)|(bytes[at+1]<<8))/32768.0,y=x;
                if(p.ring>0)y*=.25+.75*Math.sin(2*Math.PI*p.ring*t);
                if(p.tremolo>0)y*=1-p.depth*(.5+.5*Math.sin(2*Math.PI*p.tremolo*t));
                if(p.distortion>0)y=Math.tanh(y*(1+p.distortion))/Math.tanh(1+p.distortion);
                if(p.lowpass>0){double a=1-Math.exp(-2*Math.PI*p.lowpass/rate);low[c]+=a*(y-low[c]);y=low[c];}
                if(p.highpass>0){double a=Math.exp(-2*Math.PI*p.highpass/rate);double h=a*(hp[c]+y-previous[c]);previous[c]=y;hp[c]=h;y=h;}
                if(p.chorus>0)y=.7*y+p.chorus*.22*(read(c,.019+.006*Math.sin(t*2*Math.PI*.8))+read(c,.031+.008*Math.sin(t*2*Math.PI*1.1)));
                if(p.flange>0)y=.75*y+p.flange*.45*read(c,.004+.0035*Math.sin(2*Math.PI*.35*t));
                double echo=p.echo>0?read(c,p.echo):0;
                double reverb=p.reverb>0?(read(c,.0297)+read(c,.0371)+read(c,.0411)+read(c,.0537))*.18:0;
                double feedback=echo*p.feedback+reverb*p.reverb*.65;
                delay[c][offset]=(float)Math.max(-2,Math.min(2,y+feedback));
                y+=echo*.4+reverb*p.reverb;
                double out=x*(1-wet)+y*wet;
                int value=(int)Math.round(Math.max(-1,Math.min(32767/32768.0,out))*32768);
                bytes[at]=(byte)value;bytes[at+1]=(byte)(value>>8);
            }
            offset=(offset+1)%size;
        }
    }
}
