package com.audiobook.blind;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class VoiceProfile {
    static final String AI="aidancing";
    static final Locale VIETNAMESE=new Locale("vi","VN");

    final String engine, voice;
    final float speed, pitch, volume;
    final List<AiDancingClient.Voice> ai;

    VoiceProfile(String engine,String voice,float speed,float pitch,float volume,List<AiDancingClient.Voice> ai){
        this.engine=engine;this.voice=voice;this.speed=speed;this.pitch=pitch;this.volume=volume;
        this.ai=Collections.unmodifiableList(new ArrayList<>(ai));
    }

    static VoiceProfile read(SharedPreferences settings){
        List<AiDancingClient.Voice> saved=new ArrayList<>();
        try{
            JSONArray rows=new JSONArray(settings.getString("ai_voices","[]"));
            for(int i=0;i<rows.length();i++){
                JSONObject item=rows.getJSONObject(i);
                saved.add(new AiDancingClient.Voice(item.getInt("id"),item.getString("name"),item.optString("preview")));
            }
        }catch(Exception ignored){}
        return new VoiceProfile(settings.getString("voice_engine",""),settings.getString("voice_name",""),
            settings.getFloat("speed",1),settings.getFloat("pitch",1),settings.getFloat("volume",1),saved);
    }

    boolean isAi(){return AI.equals(engine)&&!ai.isEmpty();}

    int aiVoice(int paragraph){return ai.get(paragraph%ai.size()).id;}

    static void saveAi(SharedPreferences settings,List<AiDancingClient.Voice> voices) throws org.json.JSONException{
        JSONArray result=new JSONArray();
        for(AiDancingClient.Voice voice:voices)
            result.put(new JSONObject().put("id",voice.id).put("name",voice.name).put("preview",voice.preview));
        SharedPreferences.Editor edit=settings.edit().putString("ai_voices",result.toString());
        if(!voices.isEmpty())edit.putString("voice_engine",AI);
        else if(AI.equals(settings.getString("voice_engine","")))edit.putString("voice_engine","").putString("voice_name","");
        edit.apply();
    }

    String androidEngine(){return engine.isEmpty()||AI.equals(engine)||Online.AI_VOICE.equals(engine)||Online.ASSISTANT.equals(engine)?null:engine;}

    boolean apply(TextToSpeech tts,Locale articleLanguage){
        Voice wanted=null;
        if(!voice.isEmpty()&&tts.getVoices()!=null&&!AI.equals(engine)){
            for(Voice candidate:tts.getVoices())if(candidate.getName().equals(voice)){wanted=candidate;break;}
        }
        if(wanted!=null){
            if(tts.setVoice(wanted)!=TextToSpeech.SUCCESS)return false;
        }else if(tts.setLanguage(articleLanguage)<TextToSpeech.LANG_AVAILABLE)return false;
        return tts.setSpeechRate(speed)==TextToSpeech.SUCCESS&&tts.setPitch(pitch)==TextToSpeech.SUCCESS;
    }

    Bundle params(){
        Bundle bundle=new Bundle();
        bundle.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,volume);
        return bundle;
    }

    static int chunkEnd(String text,int start,int max){
        int end=Math.min(text.length(),start+max);
        if(end==text.length())return end;
        int space=text.lastIndexOf(' ',end);
        if(space>start)return space+1;
        return Character.isHighSurrogate(text.charAt(end-1))?end-1:end;
    }
}
