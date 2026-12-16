#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <memory>
#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <unordered_map>
#include <vector>

namespace {

constexpr double kTwoPi = 6.283185307179586476925286766559;
constexpr double kHalfPi = 1.5707963267948966192313216916398;

inline void computePanGains(float pan, float gain, float& outL, float& outR) {
    float p = std::max(-1.0f, std::min(1.0f, pan));
    double angle = (static_cast<double>(p) + 1.0) * 0.5 * kHalfPi;
    outL = gain * static_cast<float>(std::cos(angle));
    outR = gain * static_cast<float>(std::sin(angle));
}

inline double midiToHz(double midi) {
    return 440.0 * std::pow(2.0, (midi - 69.0) / 12.0);
}

inline float hashNoise(uint32_t seed) {
    seed ^= seed << 13;
    seed ^= seed >> 17;
    seed ^= seed << 5;
    return static_cast<float>(static_cast<int32_t>(seed)) / 2147483648.0f;
}

struct SampleData {
    std::vector<int16_t> pcm;
    int sampleRate = 44100;
};

struct Expression {
    int art=0, bus=-1, bendShape=0;
    double depth=0, amp=0, rate=6, slideSemis=0.0;
    double position(double t,double hold,double bend) const {
        double safeHold=std::max(1e-4,hold);
        double u=std::min(t,safeHold);
        double k=bend*0.05776226504666;
        double pos=t;
        if(std::abs(k)>=1e-6){
            if(bendShape==1){
                double t0=0.45*safeHold, db=std::max(1e-4,safeHold-t0);
                if(t<=t0) pos=t;
                else{
                    double t1=std::min(t,safeHold)-t0;
                    pos=t0+db*std::expm1(k*t1/db)/k+std::max(0.0,t-safeHold)*std::exp(k);
                }
            }else if(bendShape==2){
                double db=std::max(1e-4,0.35*safeHold), u2=std::min(t,db);
                pos=db*std::exp(k)*std::expm1(-k*u2/db)/(-k)+std::max(0.0,t-db);
            }else if(bendShape==3){
                double h2=std::max(1e-4,0.5*safeHold);
                double ta=std::min(t,h2);
                pos=h2*std::expm1(k*ta/h2)/k;
                if(t>h2){
                    double tb=std::min(t,safeHold)-h2;
                    pos+=h2*std::exp(k)*std::expm1(-k*tb/h2)/(-k);
                }
                if(t>safeHold) pos+=t-safeHold;
            }else{
                pos=safeHold*std::expm1(k*u/safeHold)/k+(t-u)*std::exp(k);
            }
        }
        if(std::abs(slideSemis)>0.001){
            double ds=std::min(0.18,0.5*safeHold);
            if(ds>1e-5){
                double ks=slideSemis*0.05776226504666;
                double us=std::min(t,ds);
                double glidePos=std::abs(ks)<1e-6?us:ds*std::exp(ks)*std::expm1(-ks*us/ds)/(-ks);
                pos+=(glidePos-us);
            }
        }
        double w=kTwoPi*rate;
        if(depth>0)pos+=depth*0.05776*(1-std::cos(w*t))/w;
        if(art==8||art==9){
            double d=std::min(.16,safeHold),x=std::min(t,d);
            pos+=(art==8?-.12:.12)*x*(1-x/(2*d));
        }
        if(art==11)pos+=.059463*(std::floor(t*rate)*.5/rate+std::max(0.,std::fmod(t,1./rate)-.5/rate));
        if(art==15){
            double dg=std::min(0.045,0.25*safeHold);
            pos+=(0.890898718-1.0)*std::min(t,dg);
        }
        return pos;
    }
    float level(double t) const {
        double v=1.0-amp*.5*(1-std::cos(kTwoPi*rate*t));
        if(art==1)v*=std::exp(-14*t);
        if(art==4)v*=std::min(1.0,t/0.045);
        if(art==10)v*=.2+.8*std::exp(-4*std::fmod(t*rate,1.0));
        if(art==13)v*=std::exp(-6.5*t);
        if(art==14)v*=(0.65+0.35*std::cos(kTwoPi*22.0*t));
        if(art==17&&t>0.08)v*=std::exp(-28.0*(t-0.08));
        return float(v);
    }
};
struct ClipData {
    void* data=MAP_FAILED;
    size_t bytes=0;
    ~ClipData(){if(data!=MAP_FAILED)munmap(data,bytes);}
};
struct ScheduledVoice {
    std::shared_ptr<ClipData> clip;
    double skip=0;
    Expression expr;
    int64_t startFrame = 0;
    int64_t endFrame = 0;
    int64_t releaseEndFrame = 0;
    int midi = 60;
    int velocity = 100;
    int builtInInstrument = 0;
    int sampleId = -1;
    double pitchRatio = 1.0;
    double bendSemitones = 0.0; // smooth pitch bend across note duration (for guitar/flute/sax)
    int loopMode = 0;
    int loopStart = 0;
    int loopEnd = 0;
    float attackSec = 0.005f;
    float decaySec = 0.1f;
    float sustainLevel = 0.8f;
    float releaseSec = 0.12f;
    float gainL = 0.7f;
    float gainR = 0.7f;
};

struct CombFilter {
    std::vector<float> buf;
    size_t idx = 0;
    float filterStore = 0.0f;
    float feedback = 0.80f;
    float damp1 = 0.25f;
    float damp2 = 0.75f;

    void init(size_t size) {
        buf.assign(std::max<size_t>(1, size), 0.0f);
        idx = 0;
        filterStore = 0.0f;
    }

    void clear() {
        std::fill(buf.begin(), buf.end(), 0.0f);
        idx = 0;
        filterStore = 0.0f;
    }

    inline float process(float input) {
        float output = buf[idx];
        filterStore = output * damp2 + filterStore * damp1;
        buf[idx] = input + filterStore * feedback;
        if (++idx >= buf.size()) idx = 0;
        return output;
    }
};

struct AllpassFilter {
    std::vector<float> buf;
    size_t idx = 0;

    void init(size_t size) {
        buf.assign(std::max<size_t>(1, size), 0.0f);
        idx = 0;
    }

    void clear() {
        std::fill(buf.begin(), buf.end(), 0.0f);
        idx = 0;
    }

    inline float process(float input) {
        float bufout = buf[idx];
        float output = -input + bufout;
        buf[idx] = input + bufout * 0.5f;
        if (++idx >= buf.size()) idx = 0;
        return output;
    }
};

struct StereoReverb {
    CombFilter combL[4];
    CombFilter combR[4];
    AllpassFilter apL[2];
    AllpassFilter apR[2];
    float wet = 0.0f;

    void init(int sampleRate) {
        double scale = static_cast<double>(sampleRate) / 44100.0;
        static constexpr int kCombL[4] = {1116, 1188, 1277, 1356};
        static constexpr int kCombR[4] = {1139, 1211, 1300, 1379};
        static constexpr int kApL[2] = {556, 441};
        static constexpr int kApR[2] = {579, 464};
        for (int i = 0; i < 4; ++i) {
            combL[i].init(static_cast<size_t>(std::max(16, static_cast<int>(kCombL[i] * scale))));
            combR[i].init(static_cast<size_t>(std::max(16, static_cast<int>(kCombR[i] * scale))));
        }
        for (int i = 0; i < 2; ++i) {
            apL[i].init(static_cast<size_t>(std::max(16, static_cast<int>(kApL[i] * scale))));
            apR[i].init(static_cast<size_t>(std::max(16, static_cast<int>(kApR[i] * scale))));
        }
    }

    void clear() {
        for (int i = 0; i < 4; ++i) { combL[i].clear(); combR[i].clear(); }
        for (int i = 0; i < 2; ++i) { apL[i].clear(); apR[i].clear(); }
    }

    inline void processStereo(float& l, float& r) {
        if (wet <= 0.001f) return;
        float monoIn = (l + r) * 0.15f;
        float outL = 0.0f, outR = 0.0f;
        for (int i = 0; i < 4; ++i) {
            outL += combL[i].process(monoIn);
            outR += combR[i].process(monoIn);
        }
        for (int i = 0; i < 2; ++i) {
            outL = apL[i].process(outL);
            outR = apR[i].process(outR);
        }
        float dry = 1.0f - wet * 0.35f;
        l = l * dry + outL * wet;
        r = r * dry + outR * wet;
    }
};

struct StereoDelay {
    std::vector<float> bufL;
    std::vector<float> bufR;
    size_t writeIdx = 0;
    size_t delaySamples = 11025;
    float feedback = 0.30f;
    float wet = 0.0f;

    void init(int sampleRate) {
        size_t maxLen = static_cast<size_t>(std::max(1, sampleRate)) * 2u;
        bufL.assign(maxLen, 0.0f);
        bufR.assign(maxLen, 0.0f);
        writeIdx = 0;
        delaySamples = std::min(maxLen - 1, static_cast<size_t>(sampleRate / 4));
    }

    void setParams(int sampleRate, float timeSec, float fb, float w) {
        float clampedT = std::max(0.05f, std::min(1.5f, timeSec));
        delaySamples = std::min(bufL.size() - 1, static_cast<size_t>(clampedT * sampleRate));
        feedback = std::max(0.0f, std::min(0.85f, fb));
        wet = std::max(0.0f, std::min(1.0f, w));
    }

    void clear() {
        std::fill(bufL.begin(), bufL.end(), 0.0f);
        std::fill(bufR.begin(), bufR.end(), 0.0f);
        writeIdx = 0;
    }

    inline void processStereo(float& l, float& r) {
        if (wet <= 0.001f || bufL.empty()) return;
        size_t n = bufL.size();
        size_t readIdx = (writeIdx + n - delaySamples) % n;
        float dL = bufL[readIdx];
        float dR = bufR[readIdx];
        bufL[writeIdx] = l + dR * feedback;
        bufR[writeIdx] = r + dL * feedback;
        if (++writeIdx >= n) writeIdx = 0;
        l += dL * wet;
        r += dR * wet;
    }
};

struct Bus {
    float f[11]={},low[2]={},mid[2]={},prev[2]={},phase[2]={};
    float bass=1,body=1,high=1,alpha=0,beta=0;
    bool isDrum=false;
    std::vector<float> mix,history;
    size_t cursor=0;
    double lfo=0;
    void init(const jint* params,int count,int sr){
        int n=std::min(11,std::max(0,count));
        for(int i=0;i<11;i++)f[i]=(i<n)?params[i]*.01f:0.f;
        bass=std::pow(10.f,f[0]*100.f/20.f);body=std::pow(10.f,f[1]*100.f/20.f);high=std::pow(10.f,f[2]*100.f/20.f);
        alpha=1-std::exp(-kTwoPi*220/sr);beta=1-std::exp(-kTwoPi*3500/sr);
        if(f[4]+f[5]+f[8]+f[9]>0)history.assign(sr,0);
    }
    void process(int sr,int frames,float* out,const float* drumEnv){
        for(int i=0;i<frames;i++){
            float mod=.5+.5*std::sin(lfo);
            lfo+=kTwoPi*.42/sr;
            if(lfo>=kTwoPi)lfo-=kTwoPi;
            float duck=1.f;
            if(f[10]>0.001f&&drumEnv!=nullptr&&!isDrum){
                duck=1.f-std::min(0.85f,f[10]*0.85f*drumEnv[i]);
            }
            for(int c=0;c<2;c++){
                float x=mix[i*2+c]*duck;
                low[c]+=alpha*(x-low[c]);mid[c]+=beta*(x-mid[c]);
                x=low[c]*bass+(mid[c]-low[c])*body+(x-mid[c])*high;
                if(f[3]>0)x/=1+f[3]*3*std::max(0.f,std::abs(x)-.18f);
                if(f[6]>0){
                    float a=.15f+.7f*mod,y=prev[c]+a*(phase[c]-x);
                    prev[c]=x;phase[c]=y;x+=f[6]*.7f*y;
                }
                if(f[7]>0)x=x*(1-f[7])+f[7]*std::tanh(x*(1+9*f[7]));
                if(!history.empty()){
                    size_t len=history.size()/2;
                    auto tap=[&](double sec){double d=sec*sr;size_t n=size_t(d);double r=d-n;
                        return float(history[2*((cursor+len-n)%len)+c]*(1-r)+history[2*((cursor+len-n-1)%len)+c]*r);};
                    float echo=f[9]*tap(.32)+f[8]*(tap(.047+c*.006)+tap(.073)+tap(.113))*.27f;
                    history[2*cursor+c]=x+.37f*echo;
                    x+=echo*.62f+.5f*f[4]*tap(.017+.006*(c?mod:1-mod))+.55f*f[5]*tap(.001+.004*mod);
                }
                out[i*2+c]+=x;
            }
            if(!history.empty())cursor=(cursor+1)%(history.size()/2);
        }
    }
};
struct EngineInstance {
    Expression expr;
    std::vector<Bus> buses;
    size_t firstVoice=0;
    size_t sampleBytes=0;
    int sampleRate = 44100;
    float masterGain = 0.88f;
    std::unordered_map<int, SampleData> sampleCache;
    std::vector<ScheduledVoice> voices;
    float sidechainEnv = 0.0f;
    float limiterEnv = 0.0f;
    std::vector<float> chunkMix;
    std::vector<float> drumEnvBuf;
    StereoReverb reverb;
    StereoDelay delay;

    explicit EngineInstance(int sr) : sampleRate(std::max(8000, sr)) {
        reverb.init(sampleRate);
        delay.init(sampleRate);
    }

    void renderBuiltInVoiceChunk(const ScheduledVoice& v, int64_t chunkStart, int numFrames) {
        int64_t overlapStart = std::max(chunkStart, v.startFrame);
        int64_t overlapEnd = std::min(chunkStart + numFrames, v.releaseEndFrame);
        if (overlapStart >= overlapEnd) return;

        double sr = static_cast<double>(sampleRate);
        int64_t holdFrames = std::max<int64_t>(1, v.endFrame - v.startFrame);
        int64_t releaseFrames = std::max<int64_t>(1, v.releaseEndFrame - v.endFrame);
        int inst = v.builtInInstrument;
        bool isDrumKit = (inst == 5 || inst == 17 || inst == 18 || inst == 19 || inst == 23);
        bool hasBend = (std::abs(v.bendSemitones) > 0.001) && !isDrumKit;

        float lpState = 0.0f;
        for (int64_t f = overlapStart; f < overlapEnd; ++f) {
            int64_t i = f - v.startFrame;
            double t = static_cast<double>(i) / sr;
            float sample = 0.0f;

            if (inst == 5) {
                uint32_t seed = static_cast<uint32_t>(v.midi * 7919 + i * 2654435761u + 17u);
                if (v.midi == 35 || v.midi == 36) {
                    double kFreq = 48.0 + 115.0 * std::exp(-t * 36.0);
                    double envAmp = std::exp(-t * 9.5);
                    double click = std::exp(-t * 180.0) * 0.35;
                    sample = static_cast<float>((std::sin(kTwoPi * kFreq * t) + click) * envAmp * 0.95);
                } else if (v.midi == 38 || v.midi == 40 || v.midi == 39) {
                    double body = std::sin(kTwoPi * 190.0 * t) * std::exp(-t * 22.0) * 0.45;
                    double nEnv = std::exp(-t * (v.midi == 39 ? 14.0 : 18.0));
                    sample = static_cast<float>(body + hashNoise(seed) * nEnv * 0.65);
                } else if (v.midi == 42 || v.midi == 44) {
                    sample = static_cast<float>(hashNoise(seed) * std::exp(-t * 52.0) * 0.42);
                } else if (v.midi == 46 || v.midi == 49 || v.midi == 51) {
                    double decay = (v.midi == 49) ? 3.2 : 8.5;
                    double metal = std::sin(kTwoPi * 3100.0 * t) * 0.15 + std::sin(kTwoPi * 4750.0 * t) * 0.12;
                    sample = static_cast<float>((hashNoise(seed) * 0.7 + metal) * std::exp(-t * decay) * 0.45);
                } else {
                    double baseF = 85.0 + static_cast<double>(std::max(0, v.midi - 40)) * 12.0;
                    double tFreq = baseF + baseF * 0.7 * std::exp(-t * 24.0);
                    sample = static_cast<float>(std::sin(kTwoPi * tFreq * t) * std::exp(-t * 10.0) * 0.75);
                }
            } else if (inst == 17) {
                // TR-808 Analog Electronic Drum Kit
                uint32_t seed = static_cast<uint32_t>(v.midi * 7919 + i * 2654435761u + 808u);
                if (v.midi == 35 || v.midi == 36) {
                    double kFreq = 42.0 + 110.0 * std::exp(-t * 28.0);
                    sample = static_cast<float>(std::tanh(1.35 * std::sin(kTwoPi * kFreq * t)) * std::exp(-t * 3.8) * 0.96);
                } else if (v.midi == 38 || v.midi == 40) {
                    double tone = (0.55 * std::sin(kTwoPi * 185.0 * t) + 0.35 * std::sin(kTwoPi * 330.0 * t)) * std::exp(-t * 20.0);
                    sample = static_cast<float>(tone + hashNoise(seed) * std::exp(-t * 14.0) * 0.60);
                } else if (v.midi == 39) {
                    double burst = (t < 0.032) ? std::pow(std::max(0.0, std::cos(kTwoPi * 95.0 * t)), 2.0) : 0.0;
                    double tail = std::exp(-t * 13.0);
                    sample = static_cast<float>(hashNoise(seed) * (burst * 0.6 + tail * 0.55));
                } else if (v.midi == 42 || v.midi == 44 || v.midi == 46) {
                    double metal = std::sin(kTwoPi*300*t)*std::sin(kTwoPi*415*t) + std::sin(kTwoPi*540*t)*std::sin(kTwoPi*800*t);
                    double dec = (v.midi == 46) ? 6.5 : 58.0;
                    sample = static_cast<float>((0.45 * metal + 0.55 * hashNoise(seed)) * std::exp(-t * dec) * 0.44);
                } else if (v.midi == 56) {
                    double cb = (std::sin(kTwoPi * 540.0 * t) > 0 ? 0.5 : -0.5) + (std::sin(kTwoPi * 800.0 * t) > 0 ? 0.5 : -0.5);
                    sample = static_cast<float>(cb * std::exp(-t * 12.0) * 0.45);
                } else if (v.midi == 49 || v.midi == 51) {
                    double metal = std::sin(kTwoPi*3420*t)*0.22 + std::sin(kTwoPi*5180*t)*0.18;
                    sample = static_cast<float>((hashNoise(seed) * 0.65 + metal) * std::exp(-t * 2.8) * 0.46);
                } else {
                    double baseF = 72.0 + static_cast<double>(std::max(0, v.midi - 40)) * 14.0;
                    double tFreq = baseF + baseF * 0.45 * std::exp(-t * 18.0);
                    sample = static_cast<float>(std::sin(kTwoPi * tFreq * t) * std::exp(-t * 7.5) * 0.78);
                }
            } else if (inst == 18) {
                // TR-909 House / Techno Drum Kit
                uint32_t seed = static_cast<uint32_t>(v.midi * 7919 + i * 2654435761u + 909u);
                if (v.midi == 35 || v.midi == 36) {
                    double kFreq = 52.0 + 140.0 * std::exp(-t * 42.0);
                    double click = std::exp(-t * 220.0) * 0.45;
                    sample = static_cast<float>(std::tanh(1.5 * (std::sin(kTwoPi * kFreq * t) + click)) * std::exp(-t * 7.5) * 0.96);
                } else if (v.midi == 38 || v.midi == 40) {
                    double body = std::sin(kTwoPi * 200.0 * t) * std::exp(-t * 24.0) * 0.52;
                    sample = static_cast<float>(std::tanh(1.4 * (body + hashNoise(seed) * std::exp(-t * 13.0) * 0.68)));
                } else if (v.midi == 39) {
                    double burst = (t < 0.024) ? 0.9 : 0.45;
                    sample = static_cast<float>(hashNoise(seed) * burst * std::exp(-t * 16.0) * 0.72);
                } else if (v.midi == 42 || v.midi == 44 || v.midi == 46) {
                    double dec = (v.midi == 46) ? 5.0 : 54.0;
                    double crisp = std::sin(kTwoPi * 6200.0 * t) * 0.16 + std::sin(kTwoPi * 8900.0 * t) * 0.14;
                    sample = static_cast<float>((hashNoise(seed) * 0.78 + crisp) * std::exp(-t * dec) * 0.48);
                } else if (v.midi == 49 || v.midi == 51) {
                    double metal = std::sin(kTwoPi*4100*t)*0.2 + std::sin(kTwoPi*6900*t)*0.18;
                    sample = static_cast<float>((hashNoise(seed) * 0.72 + metal) * std::exp(-t * 2.4) * 0.48);
                } else {
                    double baseF = 95.0 + static_cast<double>(std::max(0, v.midi - 40)) * 15.0;
                    double tFreq = baseF + baseF * 0.8 * std::exp(-t * 26.0);
                    sample = static_cast<float>(std::tanh(1.25 * std::sin(kTwoPi * tFreq * t)) * std::exp(-t * 9.0) * 0.76);
                }
            } else if (inst == 19) {
                // Lo-Fi / Boom-Bap Dusty Kit
                uint32_t seed = static_cast<uint32_t>(v.midi * 7919 + i * 2654435761u + 777u);
                if (v.midi == 35 || v.midi == 36) {
                    double kFreq = 46.0 + 68.0 * std::exp(-t * 26.0);
                    sample = static_cast<float>(std::tanh(1.6 * std::sin(kTwoPi * kFreq * t)) * std::exp(-t * 8.0) * 0.90);
                } else if (v.midi == 38 || v.midi == 40 || v.midi == 39) {
                    double wood = std::sin(kTwoPi * 165.0 * t) * std::exp(-t * 25.0) * 0.48;
                    sample = static_cast<float>(std::tanh(1.2 * (wood + hashNoise(seed) * std::exp(-t * 16.0) * 0.50)));
                } else if (v.midi == 42 || v.midi == 44 || v.midi == 46) {
                    double dec = (v.midi == 46) ? 7.0 : 40.0;
                    sample = static_cast<float>(hashNoise(seed) * std::exp(-t * dec) * 0.32);
                } else {
                    double baseF = 80.0 + static_cast<double>(std::max(0, v.midi - 40)) * 10.0;
                    sample = static_cast<float>(std::tanh(1.2 * std::sin(kTwoPi * baseF * t)) * std::exp(-t * 11.0) * 0.72);
                }
            } else if (inst == 23) {
                // Modern Trap / Rap / Phonk Drum Kit
                uint32_t seed = static_cast<uint32_t>(v.midi * 7919 + i * 2654435761u + 2026u);
                if (v.midi == 35 || v.midi == 36) {
                    double kFreq = 45.0 + 135.0 * std::exp(-t * 48.0);
                    double punch = std::exp(-t * 240.0) * 0.55;
                    sample = static_cast<float>(std::tanh(2.1 * (std::sin(kTwoPi * kFreq * t) + punch)) * std::exp(-t * 9.0) * 0.96);
                } else if (v.midi == 38 || v.midi == 40) {
                    double snap = std::sin(kTwoPi * 220.0 * t) * std::exp(-t * 30.0) * 0.55;
                    sample = static_cast<float>(std::tanh(1.5 * (snap + hashNoise(seed) * std::exp(-t * 18.0) * 0.72)));
                } else if (v.midi == 39) {
                    sample = static_cast<float>(hashNoise(seed) * std::exp(-t * 15.0) * 0.78);
                } else if (v.midi == 42 || v.midi == 44 || v.midi == 46) {
                    double dec = (v.midi == 46) ? 5.5 : 70.0;
                    double tick = std::sin(kTwoPi * 7500.0 * t) * 0.22;
                    sample = static_cast<float>((hashNoise(seed) * 0.78 + tick) * std::exp(-t * dec) * 0.46);
                } else if (v.midi == 56) {
                    double cb = std::tanh(2.4 * ((std::sin(kTwoPi * 540.0 * t) > 0 ? 0.5 : -0.5) + (std::sin(kTwoPi * 800.0 * t) > 0 ? 0.5 : -0.5)));
                    sample = static_cast<float>(cb * std::exp(-t * 10.5) * 0.52);
                } else {
                    double baseF = 90.0 + static_cast<double>(std::max(0, v.midi - 40)) * 14.0;
                    sample = static_cast<float>(std::tanh(1.4 * std::sin(kTwoPi * baseF * t)) * std::exp(-t * 8.5) * 0.76);
                }
            } else {
                double attack = (inst == 3 || inst == 20) ? 0.14 : 0.004;
                double env = (t < attack) ? (t / attack) : 1.0;
                if (i >= holdFrames) {
                    double relPos = static_cast<double>(i - holdFrames) / static_cast<double>(releaseFrames);
                    env *= std::max(0.0, 1.0 - relPos);
                }
                double freq=midiToHz(v.midi);
                double w=kTwoPi*freq*v.expr.position(t,holdFrames/sr,hasBend?v.bendSemitones:0.);
                if(v.expr.art==1){sample=float((.66*std::sin(w)+.3*std::sin(w*2.005)+.16*std::sin(4*w))*env);}
                else if(v.expr.art==12){sample=float((0.22*std::sin(w)+0.65*std::sin(2.0*w)*std::exp(-1.5*t)+0.13*std::sin(4.0*w)*std::exp(-4.0*t))*env*0.76);}
                else if(inst>=6){
                    double air=hashNoise(uint32_t(i)*2654435761u+91);
                    double vib=w+.22*std::sin(33*t);
                    double a=std::sin(vib),b=std::sin(2*vib),c=std::sin(3*vib);
                    double tone=0;
                    switch(inst){
                    case 6:tone=(.76*a+.13*b+.07*c+.055*air)*(1-std::exp(-30*t));break;
                    case 7:tone=(.91*std::sin(w+.42*std::sin(31*t))+.08*b)*std::exp(-.72*t);break;
                    case 8:tone=(.6*a+.24*b+.18*std::sin(3.008*w)+.19*std::sin(5.02*w)*std::exp(-8*t))*std::exp(-2.5*t);break;
                    case 9:tone=(.48*a+.23*b+.22*c+.14*std::sin(4*vib)+.08*air)*(1-std::exp(-18*t));break;
                    case 10:tone=(.4*a+.4*b+.25*std::sin(4.006*w)+air*.2*std::exp(-110*t))*std::exp(-3.8*t);break;
                    case 11:tone=(.55*std::sin(vib+.6*std::sin(26*t))+.3*b+.1*c)*std::exp(-1.8*t);break;
                    case 12:tone=v.midi<45?std::sin(w+9*(1-std::exp(-30*t)))*std::exp(-10*t):(.4*air+.6*std::sin(4*w))*std::exp(-55*t);break;
                    case 13:tone=std::tanh(1.8*std::sin(w+6*(1-std::exp(-45*t))))*std::exp(-1.3*t);break;
                    case 14:tone=.6*std::tanh(3*a)+.23*std::sin(1.006*w);break;
                    case 15:tone=air*.45*std::min(1.,i/double(holdFrames));break;
                    case 16:tone=air*(.08+.24*std::pow(std::max(0.,std::sin(75*t)*std::sin(97*t)),6));break;
                    case 20:tone=.42*std::sin(w)+.28*std::sin(1.004*w+.5)+.28*std::sin(.996*w+1.1)+.14*std::sin(2*w);break;
                    case 21:{double saw=.4*std::sin(w)+.28*std::sin(1.007*w)+.28*std::sin(.993*w)+.22*std::sin(2*w)*std::exp(-5*t)+.14*std::sin(3*w)*std::exp(-9*t);tone=std::tanh(1.4*saw)*std::exp(-2.8*t);break;}
                    case 22:tone=std::sin(w+2.2*std::exp(-5.0*t)*std::sin(3.5*w))*std::exp(-1.9*t);break;
                    case 24:tone=std::tanh(1.8*(.55*std::sin(.5*w)+.38*std::sin(w)+.35*std::sin(1.008*w)+.16*std::sin(2.0*w)));break;
                    case 25:tone=std::tanh(1.6*(.52*a+.32*b+.20*c+.12*std::sin(4*vib)))*(1-std::exp(-40*t))*std::exp(-1.2*t);break;
                    }
                    sample=float(tone*env*.69);
                }else if (inst == 0) {
                    sample = static_cast<float>((
                            0.55 * std::sin(w) * std::exp(-t * 1.4) +
                            0.26 * std::sin(2.0 * w) * std::exp(-t * 2.8) +
                            0.12 * std::sin(3.0 * w) * std::exp(-t * 5.0) +
                            0.06 * std::sin(4.0 * w) * std::exp(-t * 8.5)) * env * 0.72);
                } else if (inst == 1) {
                    double tine = std::sin(kTwoPi * freq * 7.0 * t) * std::exp(-t * 16.0) * 0.16;
                    double body = (0.68 * std::sin(w) + 0.22 * std::sin(2.0 * w) * std::exp(-t * 3.0)) * std::exp(-t * 1.1);
                    sample = static_cast<float>((body + tine) * env * 0.70);
                } else if (inst == 2) {
                    double dec = std::exp(-t * 2.3);
                    double bright = std::exp(-t * 7.5);
                    sample = static_cast<float>((
                            0.52 * std::sin(w) * dec +
                            0.28 * std::sin(2.0 * w) * dec +
                            0.15 * std::sin(3.0 * w) * bright +
                            0.09 * std::sin(4.0 * w) * bright) * env * 0.70);
                } else if (inst == 3) {
                    double s1 = std::sin(w) + 0.35 * std::sin(2.0 * w) + 0.15 * std::sin(3.0 * w);
                    double s2 = std::sin(w * 1.003 + 0.4) + 0.30 * std::sin(2.0 * w * 0.997);
                    sample = static_cast<float>((s1 * 0.55 + s2 * 0.45) * env * 0.42);
                } else {
                    sample = static_cast<float>((
                            0.72 * std::sin(w) +
                            0.22 * std::sin(2.0 * w) * std::exp(-t * 4.0) +
                            0.06 * std::sin(3.0 * w) * std::exp(-t * 8.0)) * std::exp(-t * 1.8) * env * 0.80);
                }
            }

            if(v.expr.art==14 && !isDrumKit){
                double air=hashNoise(uint32_t(i)*2654435761u+91);
                double w2=kTwoPi*midiToHz(v.midi)*v.expr.position(t,holdFrames/sr,hasBend?v.bendSemitones:0.);
                sample=sample*0.78f+float((0.28*std::sin(2.0*w2)+0.12*air)*0.55);
            }
            if(v.expr.art==13){
                lpState+=0.18f*(sample-lpState);
                sample=lpState;
            }
            auto& output=v.expr.bus<0?chunkMix:buses[v.expr.bus].mix;
            size_t outIdx = static_cast<size_t>(f - chunkStart) * 2u;
            sample*=v.expr.level(t);
            output[outIdx]     += sample * v.gainL;
            output[outIdx + 1] += sample * v.gainR;
        }
    }

    void renderSampleVoiceChunk(const ScheduledVoice& v, int64_t chunkStart, int numFrames) {
        auto it = sampleCache.find(v.sampleId);
        if (it == sampleCache.end()) return;
        const std::vector<int16_t>& pcm = it->second.pcm;
        int sampleLen = static_cast<int>(pcm.size());
        if (sampleLen <= 1) return;

        int64_t overlapStart = std::max(chunkStart, v.startFrame);
        int64_t overlapEnd = std::min(chunkStart + numFrames, v.releaseEndFrame);
        if (overlapStart >= overlapEnd) return;

        double sr = static_cast<double>(sampleRate);
        int64_t holdFrames = std::max<int64_t>(1, v.endFrame - v.startFrame);
        int64_t releaseFrames = std::max<int64_t>(1, v.releaseEndFrame - v.endFrame);
        int64_t atkFrames = std::max<int64_t>(1, static_cast<int64_t>(v.attackSec * sr));
        int64_t decFrames = std::max<int64_t>(1, static_cast<int64_t>(v.decaySec * sr));

        bool hasLoop = (v.loopMode == 1 || v.loopMode == 3)
                && v.loopEnd > v.loopStart + 1 && v.loopEnd <= sampleLen;
        double loopLen = hasLoop ? static_cast<double>(v.loopEnd - v.loopStart) : 0.0;
        bool hasBend = std::abs(v.bendSemitones) > 0.001;

        auto evalHoldEnv = [&](int64_t step) -> float {
            if (step < atkFrames) return static_cast<float>(step) / static_cast<float>(atkFrames);
            if (step < atkFrames + decFrames) {
                float d = static_cast<float>(step - atkFrames) / static_cast<float>(decFrames);
                return 1.0f - (1.0f - v.sustainLevel) * d;
            }
            return v.sustainLevel;
        };
        float releaseStartEnv = evalHoldEnv(holdFrames);

        float lpState = 0.0f;
        double harmMul = (v.expr.art == 12) ? 2.0 : 1.0;
        for (int64_t f = overlapStart; f < overlapEnd; ++f) {
            int64_t i = f - v.startFrame;
            double pos=v.pitchRatio*harmMul*sr*v.expr.position(i/sr,holdFrames/sr,hasBend?v.bendSemitones:0.);
            if(hasLoop && pos>=v.loopEnd){
                if(v.loopMode==1||i<holdFrames)pos=v.loopStart+std::fmod(pos-v.loopStart,loopLen);
                else{
                    double atRelease=v.pitchRatio*sr*v.expr.position(holdFrames/sr,holdFrames/sr,v.bendSemitones);
                    if(atRelease>=v.loopEnd)pos-=std::floor((atRelease-v.loopStart)/loopLen)*loopLen;
                }
            }
            if (pos >= static_cast<double>(sampleLen - 1)) break;
            int idx = static_cast<int>(pos);
            if (idx < 0 || idx >= sampleLen - 1) break;
            float frac = static_cast<float>(pos - static_cast<double>(idx));
            float raw = static_cast<float>(pcm[idx]) + (static_cast<float>(pcm[idx + 1]) - static_cast<float>(pcm[idx])) * frac;

            float envVal = (i < holdFrames)
                    ? evalHoldEnv(i)
                    : releaseStartEnv * std::max(0.0f, 1.0f - static_cast<float>(i - holdFrames) / static_cast<float>(releaseFrames));

            float val = raw * envVal*v.expr.level(i/sr);
            if(v.expr.art==13){
                lpState+=0.18f*(val-lpState);
                val=lpState;
            }
            auto& output=v.expr.bus<0?chunkMix:buses[v.expr.bus].mix;
            size_t outIdx = static_cast<size_t>(f - chunkStart) * 2u;
            output[outIdx]     += val * v.gainL;
            output[outIdx + 1] += val * v.gainR;
        }
    }

    void renderChunkFloat(int64_t chunkStart, int numFrames) {
        size_t need = static_cast<size_t>(numFrames) * 2u;
        if (chunkMix.size() < need) chunkMix.resize(need);
        std::memset(chunkMix.data(), 0, need * sizeof(float));

        int64_t chunkEnd = chunkStart + numFrames;
        for(auto& b:buses)b.mix.assign(need,0);
        if(chunkStart==0)firstVoice=0;
        while(firstVoice<voices.size() && voices[firstVoice].releaseEndFrame<=chunkStart)firstVoice++;
        for (size_t idx=firstVoice;idx<voices.size();idx++) {
            const auto& v=voices[idx];
            if (v.startFrame >= chunkEnd) break;
            if (v.releaseEndFrame <= chunkStart) continue;
            if(v.clip){
                auto& out=v.expr.bus<0?chunkMix:buses[v.expr.bus].mix;
                int* meta=static_cast<int*>(v.clip->data);
                const int16_t* samples=reinterpret_cast<const int16_t*>(meta+2);
                int ch=meta[1];
                size_t frames=(v.clip->bytes-8)/(2*ch);
                for(int64_t f=std::max(chunkStart,v.startFrame);f<std::min(v.endFrame,chunkEnd);++f){
                    double x=(v.skip+double(f-v.startFrame)/sampleRate)*meta[0];
                    if(x<0||x>=frames-1)break;
                    size_t offset=size_t(x)*ch;
                    float r=x-size_t(x);
                    float fade=std::min(1.f,std::min(f-v.startFrame,v.endFrame-f)/128.f);
                    for(int c=0;c<2;c++){
                        size_t j=offset+c*(ch-1);
                        out[(f-chunkStart)*2+c]+=fade*(c?v.gainR:v.gainL)*(samples[j]*(1-r)+samples[j+ch]*r);
                    }
                }
            }else if (v.sampleId < 0) {
                renderBuiltInVoiceChunk(v, chunkStart, numFrames);
            } else {
                renderSampleVoiceChunk(v, chunkStart, numFrames);
            }
        }

        if (drumEnvBuf.size() < static_cast<size_t>(numFrames)) {
            drumEnvBuf.resize(static_cast<size_t>(numFrames));
        }
        std::fill_n(drumEnvBuf.data(), static_cast<size_t>(numFrames), 0.0f);
        for (const auto& b : buses) {
            if (!b.isDrum) continue;
            for (int i = 0; i < numFrames; ++i) {
                float dl = std::abs(b.mix[static_cast<size_t>(i) * 2u]);
                float dr = std::abs(b.mix[static_cast<size_t>(i) * 2u + 1u]);
                drumEnvBuf[static_cast<size_t>(i)] += std::max(dl, dr);
            }
        }
        const float scAtk = 1.0f - std::exp(-1.0f / (0.002f * sampleRate));
        const float scRel = 1.0f - std::exp(-1.0f / (0.180f * sampleRate));
        for (int i = 0; i < numFrames; ++i) {
            float target = std::min(1.0f, drumEnvBuf[static_cast<size_t>(i)] * 1.6f);
            float coeff = (target > sidechainEnv) ? scAtk : scRel;
            sidechainEnv += coeff * (target - sidechainEnv);
            drumEnvBuf[static_cast<size_t>(i)] = sidechainEnv;
        }
        for(auto& b:buses)b.process(sampleRate,numFrames,chunkMix.data(),drumEnvBuf.data());
        const float limAtk = 1.0f - std::exp(-1.0f / (0.001f * sampleRate));
        const float limRel = 1.0f - std::exp(-1.0f / (0.080f * sampleRate));
        const float limThresh = 0.891f;
        for (int i = 0; i < numFrames; ++i) {
            float l = chunkMix[static_cast<size_t>(i) * 2u];
            float r = chunkMix[static_cast<size_t>(i) * 2u + 1u];
            delay.processStereo(l, r);
            reverb.processStereo(l, r);
            l *= masterGain;
            r *= masterGain;
            float peak = std::max(std::abs(l), std::abs(r));
            float lc = (peak > limiterEnv) ? limAtk : limRel;
            limiterEnv += lc * (peak - limiterEnv);
            float limGain = (limiterEnv > limThresh) ? (limThresh / limiterEnv) : 1.0f;
            l *= limGain;
            r *= limGain;
            chunkMix[static_cast<size_t>(i) * 2u] = std::max(-0.985f, std::min(0.985f, l));
            chunkMix[static_cast<size_t>(i) * 2u + 1u] = std::max(-0.985f, std::min(0.985f, r));
        }
    }

    void renderChunkPcm16(int64_t chunkStart, int numFrames, int16_t* outPcm16) {
        renderChunkFloat(chunkStart, numFrames);
        size_t total = static_cast<size_t>(numFrames) * 2u;
        for (size_t i = 0; i < total; ++i) {
            int iv = std::max(-32768, std::min(32767, static_cast<int>(std::lrintf(chunkMix[i] * 32767.0f))));
            outPcm16[i] = static_cast<int16_t>(iv);
        }
    }

    void renderChunkPcm24(int64_t chunkStart, int numFrames, int32_t* outPcm24) {
        renderChunkFloat(chunkStart, numFrames);
        size_t total = static_cast<size_t>(numFrames) * 2u;
        for (size_t i = 0; i < total; ++i) {
            int32_t iv = std::max(-8388608, std::min(8388607, static_cast<int32_t>(std::llrint(chunkMix[i] * 8388607.0))));
            outPcm24[i] = iv;
        }
    }
};

struct WavWriterHandle {
    FILE* fp = nullptr;
    uint32_t sampleRate = 44100;
    uint16_t bitsPerSample = 16;
    uint32_t totalDataBytes = 0;
};

// ---- Native C++17 Standard FLAC Encoder (16-bit & 24-bit Stereo, Verbatim/Constant frames + CRC-8 + CRC-16) ----

uint8_t flacCrc8(const uint8_t* data, size_t len) {
    uint8_t crc = 0;
    for (size_t i = 0; i < len; ++i) {
        crc ^= data[i];
        for (int b = 0; b < 8; ++b) {
            crc = (crc & 0x80) ? static_cast<uint8_t>((crc << 1) ^ 0x07) : static_cast<uint8_t>(crc << 1);
        }
    }
    return crc;
}

uint16_t flacCrc16(const uint8_t* data, size_t len) {
    uint16_t crc = 0;
    for (size_t i = 0; i < len; ++i) {
        crc ^= static_cast<uint16_t>(data[i]) << 8;
        for (int b = 0; b < 8; ++b) {
            crc = (crc & 0x8000) ? static_cast<uint16_t>((crc << 1) ^ 0x8005) : static_cast<uint16_t>(crc << 1);
        }
    }
    return crc;
}

void writeUtf8Uint64(std::vector<uint8_t>& out, uint64_t val) {
    if (val < 0x80) {
        out.push_back(static_cast<uint8_t>(val));
    } else if (val < 0x800) {
        out.push_back(static_cast<uint8_t>(0xC0 | (val >> 6)));
        out.push_back(static_cast<uint8_t>(0x80 | (val & 0x3F)));
    } else if (val < 0x10000) {
        out.push_back(static_cast<uint8_t>(0xE0 | (val >> 12)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 6) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | (val & 0x3F)));
    } else if (val < 0x200000) {
        out.push_back(static_cast<uint8_t>(0xF0 | (val >> 18)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 12) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 6) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | (val & 0x3F)));
    } else {
        out.push_back(static_cast<uint8_t>(0xF8 | (val >> 24)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 18) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 12) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | ((val >> 6) & 0x3F)));
        out.push_back(static_cast<uint8_t>(0x80 | (val & 0x3F)));
    }
}

struct FlacWriterHandle {
    FILE* fp = nullptr;
    uint32_t sampleRate = 44100;
    uint16_t bitsPerSample = 16;
    uint64_t totalFrames = 0;
    uint64_t frameIndex = 0;
};

} // namespace

extern "C" {
JNIEXPORT jboolean JNICALL Java_vn_meridian_instrumental_AudioClips_insert(JNIEnv* env,jclass,jlong h,jstring path,jlong start,jlong duration,jint sr,jfloat gain,jfloat pan,jdouble skip){
    auto* e=reinterpret_cast<EngineInstance*>(h);
    const char* name=env->GetStringUTFChars(path,nullptr);
    if(!name)return JNI_FALSE;
    int fd=open(name,O_RDONLY);
    env->ReleaseStringUTFChars(path,name);
    if(fd<0)return JNI_FALSE;
    struct stat st{};
    if(fstat(fd,&st)||st.st_size<16||st.st_size>1073741824){close(fd);return JNI_FALSE;}
    auto clip=std::make_shared<ClipData>();clip->bytes=st.st_size;
    clip->data=mmap(nullptr,clip->bytes,PROT_READ,MAP_PRIVATE,fd,0);close(fd);
    if(clip->data==MAP_FAILED)return JNI_FALSE;
    auto* p=static_cast<int*>(clip->data);
    if((p[1]!=1&&p[1]!=2)||p[0]<8000||p[0]>384000||!std::isfinite(skip))return JNI_FALSE;
    ScheduledVoice v;v.clip=clip;v.expr=e->expr;v.skip=skip;v.startFrame=start;v.endFrame=v.releaseEndFrame=start+duration;
    computePanGains(pan,gain*(p[1]==2?1.41421356f:1.f)/32768.f,v.gainL,v.gainR);
    e->voices.push_back(v);return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_vn_meridian_instrumental_NativeAudioEngine_expression(
    JNIEnv*,jclass,jlong h,jint art,jint vib,jint trem,jint rate){
    auto* e=reinterpret_cast<EngineInstance*>(h);
    e->expr.art=art;e->expr.depth=vib*.01;e->expr.amp=trem*.01;e->expr.rate=rate;
    e->expr.bendShape=0;e->expr.slideSemis=0.0;
}
JNIEXPORT void JNICALL Java_vn_meridian_instrumental_NativeAudioEngine_expressionEx(
    JNIEnv*,jclass,jlong h,jint bendShape,jdouble slideSemis){
    auto* e=reinterpret_cast<EngineInstance*>(h);
    e->expr.bendShape=bendShape;e->expr.slideSemis=slideSemis;
}
JNIEXPORT void JNICALL Java_vn_meridian_instrumental_NativeAudioEngine_bus(
    JNIEnv* env,jclass,jlong h,jintArray arr){
    auto* e=reinterpret_cast<EngineInstance*>(h);
    e->expr.bus=-1;
    if(!arr)return;
    jsize len=env->GetArrayLength(arr);
    if(len<10)return;
    jint* p=env->GetIntArrayElements(arr,nullptr);
    if(!p)return;
    int count=std::min(11,static_cast<int>(len));
    if(std::any_of(p,p+count,[](int a){return a!=0;})){
        e->expr.bus=static_cast<int>(e->buses.size());
        e->buses.emplace_back();e->buses.back().init(p,count,e->sampleRate);
    }
    env->ReleaseIntArrayElements(arr,p,JNI_ABORT);
}
JNIEXPORT void JNICALL Java_vn_meridian_instrumental_NativeAudioEngine_markBusDrum(
    JNIEnv*,jclass,jlong h){
    auto* e=reinterpret_cast<EngineInstance*>(h);
    if(e&&!e->buses.empty())e->buses.back().isDrum=true;
}


JNIEXPORT jlong JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeCreateEngine(
        JNIEnv* /*env*/, jclass /*clazz*/, jint sampleRate) {
    return reinterpret_cast<jlong>(new EngineInstance(sampleRate));
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeDestroyEngine(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    delete reinterpret_cast<EngineInstance*>(handle);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeClearVoices(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng) return;
    eng->voices.clear();eng->buses.clear();eng->expr=Expression();eng->firstVoice=0;eng->sidechainEnv=0.f;eng->limiterEnv=0.f;
    eng->reverb.clear();
    eng->delay.clear();
    eng->sidechainEnv = 0.0f;
    eng->limiterEnv = 0.0f;
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeClearSampleCache(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if(eng){eng->sampleCache.clear();eng->sampleBytes=0;}
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeHasSample(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle, jint sampleId) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng) return JNI_FALSE;
    return eng->sampleCache.find(sampleId) != eng->sampleCache.end() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeUploadSample(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jint sampleId,
        jshortArray pcmArr, jint sampleRate) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng || !pcmArr) return;
    jsize len = env->GetArrayLength(pcmArr);
    if (len <= 0) return;
    if(eng->sampleBytes+size_t(len)*2>128u*1024*1024)return;
    eng->sampleBytes+=size_t(len)*2;
    SampleData sd;
    sd.sampleRate = sampleRate;
    sd.pcm.resize(static_cast<size_t>(len));
    env->GetShortArrayRegion(pcmArr, 0, len, sd.pcm.data());
    eng->sampleCache[sampleId] = std::move(sd);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeScheduleBuiltInVoice(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle,
        jlong startFrame, jlong numFrames, jint midiNote, jint velocity,
        jint instrumentType, jfloat gain, jfloat pan, jdouble bendSemitones) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng || numFrames <= 0) return;

    ScheduledVoice v; v.expr=eng->expr;
    int64_t flamShift = (v.expr.art == 16) ? static_cast<int64_t>(0.025 * eng->sampleRate) : 0;
    v.startFrame = std::max<int64_t>(0, startFrame) + flamShift;
    v.endFrame = v.startFrame + numFrames;
    double relSec = (v.expr.art == 17) ? 0.015 : ((instrumentType == 3) ? 0.25 : (instrumentType == 5 ? 0.04 : 0.08));
    v.releaseEndFrame = v.endFrame + std::max<int64_t>(1, static_cast<int64_t>(relSec * eng->sampleRate));
    v.midi = midiNote;
    v.velocity = velocity;
    v.builtInInstrument = instrumentType;
    v.sampleId = -1;
    v.bendSemitones = bendSemitones;
    float velScale = std::max(0.05f, std::min(1.0f, static_cast<float>(velocity) / 127.0f));
    computePanGains(pan, gain * velScale, v.gainL, v.gainR);
    if (v.expr.art == 16) {
        ScheduledVoice grace = v;
        grace.expr.art = 0;
        grace.startFrame = std::max<int64_t>(0, startFrame);
        grace.endFrame = grace.startFrame + std::min<int64_t>(numFrames, static_cast<int64_t>(0.05 * eng->sampleRate));
        grace.releaseEndFrame = grace.endFrame + static_cast<int64_t>(0.02 * eng->sampleRate);
        grace.gainL *= 0.55f;
        grace.gainR *= 0.55f;
        eng->voices.push_back(grace);
    }
    eng->voices.push_back(v);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeScheduleSampleVoice(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle,
        jint sampleId, jlong startFrame, jlong numFrames,
        jdouble pitchRatio, jint loopMode, jint loopStart, jint loopEnd,
        jfloat attackSec, jfloat decaySec, jfloat sustainLevel, jfloat releaseSec,
        jfloat gain, jfloat pan, jdouble bendSemitones) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng || numFrames <= 0) return;

    ScheduledVoice v; v.expr=eng->expr;
    int64_t flamShift = (v.expr.art == 16) ? static_cast<int64_t>(0.025 * eng->sampleRate) : 0;
    v.sampleId = sampleId;
    v.startFrame = std::max<int64_t>(0, startFrame) + flamShift;
    v.endFrame = v.startFrame + numFrames;
    float clampedRel = (v.expr.art == 17) ? 0.015f : std::max(0.01f, std::min(1.5f, releaseSec));
    v.releaseEndFrame = v.endFrame + std::max<int64_t>(1, static_cast<int64_t>(clampedRel * eng->sampleRate));
    v.pitchRatio = pitchRatio;
    v.bendSemitones = bendSemitones;
    v.loopMode = loopMode;
    v.loopStart = loopStart;
    v.loopEnd = loopEnd;
    if(v.expr.art==1)attackSec=.001f;
    if(v.expr.art==4)attackSec=std::max(attackSec,0.045f);
    v.attackSec = std::max(0.001f, attackSec);
    v.decaySec = std::max(0.001f, decaySec);
    v.sustainLevel = std::max(0.0f, std::min(1.0f, sustainLevel));
    v.releaseSec = clampedRel;
    computePanGains(pan, gain / 32768.0f, v.gainL, v.gainR);
    if (v.expr.art == 16) {
        ScheduledVoice grace = v;
        grace.expr.art = 0;
        grace.startFrame = std::max<int64_t>(0, startFrame);
        grace.endFrame = grace.startFrame + std::min<int64_t>(numFrames, static_cast<int64_t>(0.05 * eng->sampleRate));
        grace.releaseEndFrame = grace.endFrame + static_cast<int64_t>(0.02 * eng->sampleRate);
        grace.gainL *= 0.55f;
        grace.gainR *= 0.55f;
        eng->voices.push_back(grace);
    }
    eng->voices.push_back(v);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativePrepareTimeline(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng) return;
    std::sort(eng->voices.begin(), eng->voices.end(),
              [](const ScheduledVoice& a, const ScheduledVoice& b) {
                  return a.startFrame < b.startFrame;
              });
    eng->reverb.clear();
    eng->delay.clear();
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeSetMasterFx(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle,
        jfloat masterGain, jfloat reverbWet,
        jfloat delayWet, jfloat delayTimeSec, jfloat delayFeedback) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng) return;
    eng->masterGain = std::max(0.05f, std::min(2.0f, masterGain));
    eng->reverb.wet = std::max(0.0f, std::min(1.0f, reverbWet));
    eng->delay.setParams(eng->sampleRate, delayTimeSec, delayFeedback, delayWet);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeRenderChunk(
        JNIEnv* env, jclass /*clazz*/, jlong handle,
        jlong startFrame, jint numFrames, jshortArray outPcm16Arr) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng || !outPcm16Arr || numFrames <= 0) return;
    int frames = std::min(numFrames, static_cast<int>(env->GetArrayLength(outPcm16Arr) / 2));
    if (frames <= 0) return;
    jshort* out = env->GetShortArrayElements(outPcm16Arr, nullptr);
    if (!out) return;
    eng->renderChunkPcm16(startFrame, frames, out);
    env->ReleaseShortArrayElements(outPcm16Arr, out, 0);
}

JNIEXPORT void JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeRenderChunk24(
        JNIEnv* env, jclass /*clazz*/, jlong handle,
        jlong startFrame, jint numFrames, jintArray outPcm24Arr) {
    auto* eng = reinterpret_cast<EngineInstance*>(handle);
    if (!eng || !outPcm24Arr || numFrames <= 0) return;
    int frames = std::min(numFrames, static_cast<int>(env->GetArrayLength(outPcm24Arr) / 2));
    if (frames <= 0) return;
    jint* out = env->GetIntArrayElements(outPcm24Arr, nullptr);
    if (!out) return;
    eng->renderChunkPcm24(startFrame, frames, out);
    env->ReleaseIntArrayElements(outPcm24Arr, out, 0);
}

// ---- Streaming WAV Writer (16-bit & 24-bit) ----

JNIEXPORT jlong JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeOpenWavWriter(
        JNIEnv* env, jclass /*clazz*/, jstring pathStr, jint sampleRate, jint bitsPerSample) {
    if (!pathStr || sampleRate <= 0) return 0;
    const char* path = env->GetStringUTFChars(pathStr, nullptr);
    if (!path) return 0;
    FILE* fp = std::fopen(path, "wb");
    env->ReleaseStringUTFChars(pathStr, path);
    if (!fp) return 0;
    uint8_t header[44] = {0};
    std::fwrite(header, 1, 44, fp);
    auto* w = new WavWriterHandle();
    w->fp = fp;
    w->sampleRate = static_cast<uint32_t>(sampleRate);
    w->bitsPerSample = (bitsPerSample == 24) ? 24 : 16;
    w->totalDataBytes = 0;
    return reinterpret_cast<jlong>(w);
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeWriteWavChunk(
        JNIEnv* env, jclass /*clazz*/, jlong wavHandle, jshortArray pcmArr, jint numShorts) {
    auto* w = reinterpret_cast<WavWriterHandle*>(wavHandle);
    if (!w || !w->fp || !pcmArr || numShorts <= 0) return JNI_FALSE;
    jsize len = std::min<jsize>(numShorts, env->GetArrayLength(pcmArr));
    jshort* pcm = env->GetShortArrayElements(pcmArr, nullptr);
    if (!pcm) return JNI_FALSE;
    size_t written = std::fwrite(pcm, sizeof(int16_t), static_cast<size_t>(len), w->fp);
    env->ReleaseShortArrayElements(pcmArr, pcm, JNI_ABORT);
    w->totalDataBytes += static_cast<uint32_t>(written * sizeof(int16_t));
    return (written == static_cast<size_t>(len)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeWriteWav24Chunk(
        JNIEnv* env, jclass /*clazz*/, jlong wavHandle, jintArray pcm24Arr, jint numInts) {
    auto* w = reinterpret_cast<WavWriterHandle*>(wavHandle);
    if (!w || !w->fp || !pcm24Arr || numInts <= 0) return JNI_FALSE;
    jsize len = std::min<jsize>(numInts, env->GetArrayLength(pcm24Arr));
    jint* pcm = env->GetIntArrayElements(pcm24Arr, nullptr);
    if (!pcm) return JNI_FALSE;
    std::vector<uint8_t> packed(static_cast<size_t>(len) * 3u);
    for (jsize i = 0; i < len; ++i) {
        int32_t v = pcm[i];
        packed[static_cast<size_t>(i) * 3u]     = static_cast<uint8_t>(v & 0xFF);
        packed[static_cast<size_t>(i) * 3u + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
        packed[static_cast<size_t>(i) * 3u + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
    }
    env->ReleaseIntArrayElements(pcm24Arr, pcm, JNI_ABORT);
    size_t written = std::fwrite(packed.data(), 1, packed.size(), w->fp);
    w->totalDataBytes += static_cast<uint32_t>(written);
    return (written == packed.size()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeCloseWavWriter(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong wavHandle) {
    auto* w = reinterpret_cast<WavWriterHandle*>(wavHandle);
    if (!w) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    if (w->fp) {
        std::fseek(w->fp, 0, SEEK_SET);
        uint32_t dataBytes = w->totalDataBytes;
        uint32_t riffSize = 36u + dataBytes;
        uint16_t audioFmt = 1;
        uint16_t channels = 2;
        uint32_t sr = w->sampleRate;
        uint16_t bps = w->bitsPerSample;
        uint16_t blockAlign = channels * (bps / 8u);
        uint32_t byteRate = sr * blockAlign;
        uint32_t fmtSize = 16;

        std::fwrite("RIFF", 1, 4, w->fp);
        std::fwrite(&riffSize, 4, 1, w->fp);
        std::fwrite("WAVE", 1, 4, w->fp);
        std::fwrite("fmt ", 1, 4, w->fp);
        std::fwrite(&fmtSize, 4, 1, w->fp);
        std::fwrite(&audioFmt, 2, 1, w->fp);
        std::fwrite(&channels, 2, 1, w->fp);
        std::fwrite(&sr, 4, 1, w->fp);
        std::fwrite(&byteRate, 4, 1, w->fp);
        std::fwrite(&blockAlign, 2, 1, w->fp);
        std::fwrite(&bps, 2, 1, w->fp);
        std::fwrite("data", 1, 4, w->fp);
        std::fwrite(&dataBytes, 4, 1, w->fp);
        std::fclose(w->fp);
        w->fp = nullptr;
        ok = JNI_TRUE;
    }
    delete w;
    return ok;
}

// ---- Native Streaming FLAC Writer (16-bit Stereo, valid RFC 9639 STREAMINFO + frames) ----

JNIEXPORT jlong JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeOpenFlacWriter(
        JNIEnv* env, jclass /*clazz*/, jstring pathStr, jint sampleRate, jint bitsPerSample) {
    if (!pathStr || sampleRate <= 0) return 0;
    const char* path = env->GetStringUTFChars(pathStr, nullptr);
    if (!path) return 0;
    FILE* fp = std::fopen(path, "wb");
    env->ReleaseStringUTFChars(pathStr, path);
    if (!fp) return 0;

    // 4-byte "fLaC" + 4-byte STREAMINFO header (isLast=1, type=0, len=34) + 34-byte STREAMINFO
    uint8_t hdr[42] = {0};
    hdr[0] = 'f'; hdr[1] = 'L'; hdr[2] = 'a'; hdr[3] = 'C';
    hdr[4] = 0x80; hdr[5] = 0x00; hdr[6] = 0x00; hdr[7] = 0x22;
    std::fwrite(hdr, 1, 42, fp);

    auto* fw = new FlacWriterHandle();
    fw->fp = fp;
    fw->sampleRate = static_cast<uint32_t>(sampleRate);
    fw->bitsPerSample = (bitsPerSample == 24) ? 24 : 16;
    return reinterpret_cast<jlong>(fw);
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeWriteFlacChunk16(
        JNIEnv* env, jclass /*clazz*/, jlong flacHandle, jshortArray pcm16Arr, jint numFrames) {
    auto* fw = reinterpret_cast<FlacWriterHandle*>(flacHandle);
    if (!fw || !fw->fp || !pcm16Arr || numFrames <= 0 || numFrames > 65535) return JNI_FALSE;
    jsize len = env->GetArrayLength(pcm16Arr);
    if (len < numFrames * 2) return JNI_FALSE;
    jshort* pcm = env->GetShortArrayElements(pcm16Arr, nullptr);
    if (!pcm) return JNI_FALSE;

    std::vector<uint8_t> frame;
    frame.reserve(static_cast<size_t>(numFrames) * 4u + 24u);

    // Sync code + fixed block size strategy (0xFFF8), block size code 7 (16-bit explicit), sample rate code 0 (from STREAMINFO)
    uint8_t b0 = 0xFF;
    uint8_t b1 = 0xF8;
    uint8_t b2 = 0x70; // block size in 16-bit footer (code 7), sample rate in 16-bit footer or STREAMINFO (0 -> use 16-bit? Use code 0 = get from STREAMINFO)
    // Channel assignment = 1 (left/right stereo), sample size = 4 (16-bit), reserved = 0 -> (1 << 4) | (4 << 1) = 0x18
    uint8_t b3 = 0x18;
    frame.push_back(b0);
    frame.push_back(b1);
    frame.push_back(b2);
    frame.push_back(b3);
    writeUtf8Uint64(frame, fw->frameIndex);
    // Explicit 16-bit blocksize - 1
    uint16_t bsMinus1 = static_cast<uint16_t>(numFrames - 1);
    frame.push_back(static_cast<uint8_t>((bsMinus1 >> 8) & 0xFF));
    frame.push_back(static_cast<uint8_t>(bsMinus1 & 0xFF));
    uint8_t crc8 = flacCrc8(frame.data(), frame.size());
    frame.push_back(crc8);

    // Subframe 0 (Left) & Subframe 1 (Right):
    // Check if all samples in channel are identical -> CONSTANT (0x00), else VERBATIM (0x02)
    for (int ch = 0; ch < 2; ++ch) {
        int16_t first = pcm[ch];
        bool isConst = true;
        for (int i = 1; i < numFrames; ++i) {
            if (pcm[i * 2 + ch] != first) { isConst = false; break; }
        }
        if (isConst) {
            frame.push_back(0x00); // SUBFRAME_CONSTANT
            frame.push_back(static_cast<uint8_t>((first >> 8) & 0xFF));
            frame.push_back(static_cast<uint8_t>(first & 0xFF));
        } else {
            frame.push_back(0x02); // SUBFRAME_VERBATIM
            for (int i = 0; i < numFrames; ++i) {
                int16_t s = pcm[i * 2 + ch];
                frame.push_back(static_cast<uint8_t>((s >> 8) & 0xFF));
                frame.push_back(static_cast<uint8_t>(s & 0xFF));
            }
        }
    }

    uint16_t crc16 = flacCrc16(frame.data(), frame.size());
    frame.push_back(static_cast<uint8_t>((crc16 >> 8) & 0xFF));
    frame.push_back(static_cast<uint8_t>(crc16 & 0xFF));

    env->ReleaseShortArrayElements(pcm16Arr, pcm, JNI_ABORT);
    size_t written = std::fwrite(frame.data(), 1, frame.size(), fw->fp);
    fw->totalFrames += static_cast<uint64_t>(numFrames);
    fw->frameIndex += 1u;
    return (written == frame.size()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_vn_meridian_instrumental_NativeAudioEngine_nativeCloseFlacWriter(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong flacHandle) {
    auto* fw = reinterpret_cast<FlacWriterHandle*>(flacHandle);
    if (!fw) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    if (fw->fp) {
        std::fseek(fw->fp, 8, SEEK_SET);
        uint8_t si[34] = {0};
        // min/max blocksize = 4096 (or 16..65535)
        si[0] = 0x00; si[1] = 0x10; // min blocksize 16
        si[2] = 0x10; si[3] = 0x00; // max blocksize 4096
        // min/max framesize = 0 (unknown)
        // 20-bit sampleRate | 3-bit (channels-1=1) | 5-bit (bps-1=15) | 36-bit totalSamples
        uint32_t sr = fw->sampleRate;
        uint32_t chMinus1 = 1u;
        uint32_t bpsMinus1 = static_cast<uint32_t>(fw->bitsPerSample - 1u);
        uint64_t tot = fw->totalFrames;

        si[10] = static_cast<uint8_t>((sr >> 12) & 0xFF);
        si[11] = static_cast<uint8_t>((sr >> 4) & 0xFF);
        si[12] = static_cast<uint8_t>(((sr & 0x0F) << 4) | ((chMinus1 & 0x07) << 1) | ((bpsMinus1 >> 4) & 0x01));
        si[13] = static_cast<uint8_t>(((bpsMinus1 & 0x0F) << 4) | ((tot >> 32) & 0x0F));
        si[14] = static_cast<uint8_t>((tot >> 24) & 0xFF);
        si[15] = static_cast<uint8_t>((tot >> 16) & 0xFF);
        si[16] = static_cast<uint8_t>((tot >> 8) & 0xFF);
        si[17] = static_cast<uint8_t>(tot & 0xFF);

        std::fwrite(si, 1, 34, fw->fp);
        std::fclose(fw->fp);
        fw->fp = nullptr;
        ok = JNI_TRUE;
    }
    delete fw;
    return ok;
}

} // extern "C"

#ifdef __ANDROID__
#include <atomic>
#include <dlfcn.h>
#include <aaudio/AAudio.h>
namespace {
struct LiveSample {
    int sampleRate = 44100;
    std::vector<float> pcm;
};
struct LiveNoteConfig {
    int low=0,high=127;
    int slot = -1;
    double step = 1.0;
    int loopMode = 0;
    int loopStart = 0;
    int loopEnd = 0;
    float gain = 1.0f;
    float attackCoeff = 0.016f;
    float releaseCoeff = 0.002f;
};
struct LiveStream {
    static constexpr int MAX_LIVE_SAMPLES = 512;
    AAudioStream* stream=nullptr;
    void* library=nullptr;
    decltype(&AAudioStream_close) closeStream=nullptr;
    std::atomic<int> values[128]{};
    double phases[128]={},steps[128]={};
    float gains[128]={};
    static constexpr int MAX_ZONES = 32;
    double samplePos[128][MAX_ZONES]={};
    float envelopes[128][MAX_ZONES]={};
    int strike[128]={};
    size_t framesLoaded=0;
    int prevTarget[128]={};
    std::unique_ptr<LiveSample> samples[MAX_LIVE_SAMPLES];
    std::atomic<int> sampleCount{0};
    LiveNoteConfig noteCfg[128][MAX_ZONES];
    std::atomic<int> zoneCount[128]{};
    int streamSampleRate=44100;
    int instrument=0;
    ~LiveStream(){
        if(stream&&closeStream)closeStream(stream);
        if(library)dlclose(library);
    }
    static aaudio_data_callback_result_t render(AAudioStream*,void* data,void* buffer,int32_t frames){
        auto& synth=*static_cast<LiveStream*>(data);
        auto* out=static_cast<float*>(buffer);
        std::fill_n(out,frames,0.f);
        for(int m=0;m<128;m++){
            int v=synth.values[m].load(std::memory_order_relaxed);
            float target=v/127.f;
            float& gain=synth.gains[m];
            if(v>0&&synth.prevTarget[m]==0){
                synth.strike[m]=v;
                std::fill_n(synth.samplePos[m],MAX_ZONES,0.);
                std::fill_n(synth.envelopes[m],MAX_ZONES,0.f);
                synth.phases[m]=0.0;
            }
            synth.prevTarget[m]=v;
            // Single writer publishes completed entries. The audio callback never waits or allocates.
            const int count=synth.zoneCount[m].load(std::memory_order_acquire);
            if(count>0){
                const int velocity=synth.strike[m];
                if(!velocity)continue;
                int layers=0;
                for(int z=0;z<count;z++){
                    const auto& cfg=synth.noteCfg[m][z];
                    if(velocity>=cfg.low && velocity<=cfg.high)layers++;
                }
                const float mix=layers>1?0.45f/std::sqrt(float(layers)):0.45f;
                bool sounding=false;
                for(int z=0;z<count;z++){
                    const auto& cfg=synth.noteCfg[m][z];
                    if(velocity<cfg.low || velocity>cfg.high)continue;
                    const auto& pcm=synth.samples[cfg.slot]->pcm;
                    double& pos=synth.samplePos[m][z];
                    float& envelope=synth.envelopes[m][z];
                    bool loop=(cfg.loopMode==1||(cfg.loopMode==3&&v>0))
                            && cfg.loopEnd>cfg.loopStart && cfg.loopEnd<int(pcm.size());
                    for(int i=0;i<frames;i++){
                        envelope+=(target-envelope)*(target>envelope?cfg.attackCoeff:cfg.releaseCoeff);
                        if((!v&&envelope<.0001f) || pos>=double(pcm.size()-1))break;
                        size_t idx=static_cast<size_t>(pos);
                        float sample=pcm[idx]+float(pos-idx)*(pcm[idx+1]-pcm[idx]);
                        out[i]+=sample*envelope*cfg.gain*mix;
                        pos+=cfg.step;
                        if(loop&&pos>=cfg.loopEnd)
                            pos=cfg.loopStart+std::fmod(pos-cfg.loopStart,double(cfg.loopEnd-cfg.loopStart));
                        sounding=true;
                    }
                }
                if(!sounding&&!v)synth.strike[m]=0;
                continue;
            }
            if(target==0&&gain<.0001f)continue;

            double& phase=synth.phases[m];
            for(int i=0;i<frames;i++){
                gain+=(target-gain)*(target>gain?.016f:.002f);
                phase+=synth.steps[m];
                if(phase>=kTwoPi)phase-=kTwoPi;
                double raw=std::sin(phase)+.25*std::sin(phase*(synth.instrument==3?3:2));
                if(synth.instrument==2)raw+=.14*std::sin(phase*4);
                if(synth.instrument==5)raw=hashNoise(uint32_t(phase*1000000));
                out[i]+=float(raw)*gain*.15f;
            }
        }
        for(int i=0;i<frames;i++)out[i]=std::tanh(out[i]);
        return AAUDIO_CALLBACK_RESULT_CONTINUE;
    }
    bool start(){
        library=dlopen("libaaudio.so",RTLD_NOW|RTLD_LOCAL);
        if(!library)return false;
#define AUDIO_FN(f) auto fn##f=reinterpret_cast<decltype(&f)>(dlsym(library,#f));if(!fn##f)return false
        AUDIO_FN(AAudio_createStreamBuilder);
        AUDIO_FN(AAudioStreamBuilder_setFormat);
        AUDIO_FN(AAudioStreamBuilder_setChannelCount);
        AUDIO_FN(AAudioStreamBuilder_setPerformanceMode);
        AUDIO_FN(AAudioStreamBuilder_setDataCallback);
        AUDIO_FN(AAudioStreamBuilder_openStream);
        AUDIO_FN(AAudioStreamBuilder_delete);
        AUDIO_FN(AAudioStream_getSampleRate);
        AUDIO_FN(AAudioStream_requestStart);
        AUDIO_FN(AAudioStream_close);
#undef AUDIO_FN
        closeStream=fnAAudioStream_close;
        AAudioStreamBuilder* builder=nullptr;
        if(fnAAudio_createStreamBuilder(&builder)!=AAUDIO_OK)return false;
        fnAAudioStreamBuilder_setFormat(builder,AAUDIO_FORMAT_PCM_FLOAT);
        fnAAudioStreamBuilder_setChannelCount(builder,1);
        fnAAudioStreamBuilder_setPerformanceMode(builder,AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
        fnAAudioStreamBuilder_setDataCallback(builder,render,this);
        auto status=fnAAudioStreamBuilder_openStream(builder,&stream);
        fnAAudioStreamBuilder_delete(builder);
        if(status!=AAUDIO_OK)return false;
        auto sr=fnAAudioStream_getSampleRate(stream);
        if(sr<8000)return false;
        streamSampleRate=sr;
        for(int m=0;m<128;m++){zoneCount[m].store(0);values[m].store(0);steps[m]=kTwoPi*midiToHz(m)/sr;}
        return fnAAudioStream_requestStart(stream)==AAUDIO_OK;
    }
};
}
extern "C" JNIEXPORT jlong JNICALL Java_vn_meridian_instrumental_LiveKeys_openSynth(JNIEnv*,jclass,jint inst){
    std::unique_ptr<LiveStream> s(new LiveStream());
    s->instrument=inst;
    if(!s->start())return 0;
    return reinterpret_cast<jlong>(s.release());
}
extern "C" JNIEXPORT jint JNICALL Java_vn_meridian_instrumental_LiveKeys_getSampleRate(JNIEnv*,jclass,jlong h){
    return h?reinterpret_cast<LiveStream*>(h)->streamSampleRate:44100;
}
extern "C" JNIEXPORT jint JNICALL Java_vn_meridian_instrumental_LiveKeys_uploadSample(
        JNIEnv* env,jclass,jlong h,jshortArray pcmArr,jint sampleRate){
    if(!h||!pcmArr)return -1;
    auto* s=reinterpret_cast<LiveStream*>(h);
    int idx=s->sampleCount.load(std::memory_order_relaxed);
    if(idx>=LiveStream::MAX_LIVE_SAMPLES)return -1;
    jsize n=env->GetArrayLength(pcmArr);
    if(n<=1 || s->framesLoaded+size_t(n)>32u*1024u*1024u)return -1;
    std::unique_ptr<LiveSample> smp(new LiveSample());
    smp->sampleRate=std::max(8000,sampleRate);
    smp->pcm.resize(static_cast<size_t>(n));
    jshort* p=env->GetShortArrayElements(pcmArr,nullptr);
    if(!p)return -1;
    s->framesLoaded+=size_t(n);
    for(jsize i=0;i<n;i++)smp->pcm[static_cast<size_t>(i)]=p[i]/32768.0f;
    env->ReleaseShortArrayElements(pcmArr,p,JNI_ABORT);
    s->samples[idx]=std::move(smp);
    s->sampleCount.store(idx+1,std::memory_order_release);
    return idx;
}
extern "C" JNIEXPORT void JNICALL Java_vn_meridian_instrumental_LiveKeys_bindNote(
        JNIEnv*,jclass,jlong h,jint m,jint low,jint high,jint slot,jdouble step,jint loopMode,jint loopStart,jint loopEnd,
        jfloat gain,jfloat attackSec,jfloat releaseSec){
    if(!h||m<0||m>127||slot<0||slot>=LiveStream::MAX_LIVE_SAMPLES)return;
    auto* s=reinterpret_cast<LiveStream*>(h);
    int z=s->zoneCount[m].load(std::memory_order_relaxed);
    if(z>=LiveStream::MAX_ZONES || slot>=s->sampleCount.load(std::memory_order_acquire))return;
    LiveNoteConfig cfg;
    cfg.low=low;cfg.high=high;
    cfg.slot=slot;
    cfg.step=std::max(0.01,std::min(64.0,step));
    cfg.loopMode=loopMode;
    cfg.loopStart=std::max(0,loopStart);
    cfg.loopEnd=std::max(0,loopEnd);
    cfg.gain=std::max(0.05f,std::min(2.0f,gain));
    float sr=static_cast<float>(std::max(8000,s->streamSampleRate));
    cfg.attackCoeff=1.0f-std::exp(-1.0f/(std::max(0.001f,attackSec)*sr));
    cfg.releaseCoeff=1.0f-std::exp(-1.0f/(std::max(0.005f,releaseSec)*sr));
    s->noteCfg[m][z]=cfg;
    s->zoneCount[m].store(z+1,std::memory_order_release);
}
extern "C" JNIEXPORT void JNICALL Java_vn_meridian_instrumental_LiveKeys_key(JNIEnv*,jclass,jlong h,jint m,jint velocity){
    if(h&&m>=0&&m<=127)reinterpret_cast<LiveStream*>(h)->values[m].store(velocity);
}
extern "C" JNIEXPORT void JNICALL Java_vn_meridian_instrumental_LiveKeys_shutdown(JNIEnv*,jclass,jlong h){
    delete reinterpret_cast<LiveStream*>(h);
}
#endif
