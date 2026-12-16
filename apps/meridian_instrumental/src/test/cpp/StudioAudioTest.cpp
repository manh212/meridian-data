#include "../../main/cpp/meridian_engine_jni.cpp"
#include <set>
#include <cassert>
#define call(x) Java_vn_meridian_instrumental_NativeAudioEngine_native##x
std::vector<jshort> sound(int instrument,int art=0,int vib=0,int trem=0,int index=-1){
    JNIEnv j;
    auto h=call(CreateEngine)(&j,0,44100);
    call(SetMasterFx)(&j,0,h,.8,0,0,.1,0);
    std::vector<jint> fx(10);
    if(index>=0) fx[index]=index<3?10:90;
    Java_vn_meridian_instrumental_NativeAudioEngine_bus(&j,0,h,&fx);
    Java_vn_meridian_instrumental_NativeAudioEngine_expression(&j,0,h,art,vib,trem,6);
    call(ScheduleBuiltInVoice)(&j,0,h,0,44100,60,119,instrument,1,0,0);
    call(PrepareTimeline)(&j,0,h);
    std::vector<jshort> out;
    for(int i=0;i<100;i++){
        std::vector<jshort> v(1024);
        call(RenderChunk)(&j,0,h,i*512,512,&v);
        out.insert(out.end(),v.begin(),v.end());
    }
    call(DestroyEngine)(&j,0,h);
    assert(*max_element(out.begin(),out.end())>100);
    return out;
}
int main(){
    std::set<std::vector<jshort>> waves;
    for(int i=0;i<26;i++)assert(waves.insert(sound(i)).second);
    printf("%zu distinct instruments\n",waves.size());
    auto plain=sound(0);
    assert(sound(0,1)!=plain);
    assert(sound(0,0,45)!=plain);
    assert(sound(0,0,0,80)!=plain);
    for(int i=0;i<10;i++)assert(sound(0,0,0,0,i)!=plain);
    puts("DSP complete");
}
