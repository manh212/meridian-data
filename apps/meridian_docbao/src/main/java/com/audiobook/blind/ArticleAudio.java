package com.audiobook.blind;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

final class ArticleAudio {
    interface Destination { String write(ArticleFiles.Writer writer) throws IOException; }
    private static final int RATE=24000;

    static String export(Context context,ArticleFiles article,ArticleFiles.Format format,VoiceProfile profile,
                         Locale language,Consumer<String> progress)throws Exception{
        return export(context, article, format, profile, language, null, progress,
                writer -> ArticleFiles.publish(context, article.name(format), format, writer));
    }

    static String export(Context context, ArticleFiles article, ArticleFiles.Format format, VoiceProfile profile,
                         Locale language, Prefs.Voice online, Consumer<String> progress, Destination destination)throws Exception {
        if (!ReaderAccess.enabled(context)) throw new java.io.IOException(ReaderAccess.MESSAGE);
        File directory=Files.createTempDirectory(context.getCacheDir().toPath(),"docbao-audio-").toFile();
        TextToSpeech tts=null;
        AiDancingClient ai=null;
        Online.Call call = new Online.Call();
        try{
            Online.init(context);
            boolean assistant = online == null && Online.ASSISTANT.equals(profile.engine);
            boolean aiVoice = online == null && Online.AI_VOICE.equals(profile.engine);
            if (online != null || assistant || aiVoice) call.check();
            else if(profile.isAi())ai=new AiDancingClient(context);
            else{
                CompletableFuture<Integer> ready=new CompletableFuture<>();
                tts=new TextToSpeech(context.getApplicationContext(),ready::complete,profile.androidEngine());
                if(ready.get(20,TimeUnit.SECONDS)!=TextToSpeech.SUCCESS||!profile.apply(tts,language)
                        || (DocumentRequest.custom(article.url) && !DocumentRequest.offline(tts)))
                    throw new IOException("Không mở được giọng đã chọn để xuất.");
            }
            File raw=new File(directory,"speech.pcm"),part=new File(directory,"section.wav");
            try(OutputStream output=new BufferedOutputStream(new FileOutputStream(raw))){
                for(int i=0;i<article.paragraphs.size();i++){
                    String paragraph=article.paragraphs.get(i);
                    progress.accept("Đang tạo âm thanh đoạn "+(i+1)+"/"+article.paragraphs.size());
                    for(int start=0;start<paragraph.length();){
                        call.check();
                        int limit = online != null ? Online.chunk(online.service)
                                : (aiVoice ? Online.chunk(Online.AI_VOICE)
                                : (assistant ? Online.chunk(Online.ASSISTANT) : Math.min(TextToSpeech.getMaxSpeechInputLength(), 1800)));
                        int end=VoiceProfile.chunkEnd(paragraph,start,limit);
                        String text=paragraph.substring(start,end);
                        byte[] wav;
                        if (online != null) wav = DancingSpeechCache.read(Online.speak(context.getCacheDir(), online.service, online.id, text, call));
                        else if (aiVoice) wav = DancingSpeechCache.read(Online.speak(context.getCacheDir(), Online.AI_VOICE,
                                Online.encodeAiVoice(profile.voice, new Prefs(context).aiQuality()), text, call));
                        else if (assistant) wav = DancingSpeechCache.read(Online.speak(context.getCacheDir(), Online.ASSISTANT, "default", text, call));
                        else if(ai!=null)wav=DancingSpeechCache.getOrCreate(context,profile.aiVoice(i),text,ai);
                        else{
                            synthesize(tts,text,part);
                            wav=DancingSpeechCache.read(part);
                            part.delete();
                        }
                        byte[] pcm=WavAudio.normalize(wav);
                        if(profile.volume!=1)gain(pcm,profile.volume);
                        output.write(pcm);
                        start=end;
                    }
                    if(i+1<article.paragraphs.size())output.write(new byte[RATE/5]);
                }
            }
            if(raw.length()==0)throw new IOException("Giọng đọc chưa tạo dữ liệu âm thanh.");
            call.check();
            progress.accept("Đang đóng gói tệp âm thanh…");
            if(format==ArticleFiles.Format.WAV)return destination.write(out->{
                out.write(WavAudio.header(raw.length(),RATE));ArticleFiles.copy(raw,out);
            });
            File encoded=new File(directory,"article."+format.extension);
            if(format==ArticleFiles.Format.M4A)encodeAac(raw,encoded);
            else Mp3Audio.encode(raw,encoded,RATE);
            if(encoded.length()<=0)throw new IOException("Tệp chuyển đổi bị rỗng.");
            call.check();
            return destination.write(out->ArticleFiles.copy(encoded,out));
        }finally{
            if(tts!=null){tts.stop();tts.shutdown();}
            if(ai!=null)ai.cancel();
            call.cancel();
            File[] files=directory.listFiles();
            if(files!=null)for(File file:files)file.delete();
            directory.delete();
        }
    }

    private static void synthesize(TextToSpeech tts,String text,File destination)throws Exception{
        String id=UUID.randomUUID().toString();
        CompletableFuture<Boolean> result=new CompletableFuture<>();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener(){
            @Override public void onStart(String key){}
            @Override public void onDone(String key){if(id.equals(key))result.complete(true);}
            @Override public void onError(String key){if(id.equals(key))result.complete(false);}
        });
        if(tts.synthesizeToFile(text,new Bundle(),destination,id)!=TextToSpeech.SUCCESS||!result.get(90,TimeUnit.SECONDS))
            throw new IOException("Bộ đọc không tạo được tệp âm thanh cho đoạn này.");
    }

    private static void gain(byte[] pcm,float volume){
        for(int i=0;i+1<pcm.length;i+=2){
            int sample=Math.round((short)((pcm[i]&255)|(pcm[i+1]<<8))*volume);
            pcm[i]=(byte)sample;pcm[i+1]=(byte)(sample>>8);
        }
    }

    private static void encodeAac(File raw,File output)throws IOException{
        MediaFormat format=MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,RATE,1);
        format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        format.setInteger(MediaFormat.KEY_BIT_RATE,64000);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,4096);
        MediaCodec codec=MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        MediaMuxer muxer=null;
        boolean muxing=false;
        try(InputStream input=new BufferedInputStream(new FileInputStream(raw))){
            muxer=new MediaMuxer(output.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
            byte[] buffer=new byte[4096];
            boolean sent=false,done=false;
            long frames=0,lastProgress=System.nanoTime();
            int track=-1;
            while(!done){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(System.nanoTime()-lastProgress>TimeUnit.SECONDS.toNanos(15))throw new IOException("Bộ mã hóa M4A không phản hồi.");
                if(!sent){
                    int index=codec.dequeueInputBuffer(5000);
                    if(index>=0){
                        ByteBuffer destination=codec.getInputBuffer(index);
                        if(destination==null)throw new IOException("Không đọc được bộ đệm M4A.");
                        destination.clear();
                        int count=input.read(buffer,0,Math.min(buffer.length,destination.remaining())&~1);
                        long at=frames*1_000_000L/RATE;
                        if(count<0){
                            sent=true;codec.queueInputBuffer(index,0,0,at,MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        }else{
                            if(count==0||(count&1)!=0)throw new IOException("Dữ liệu PCM không đầy đủ.");
                            destination.put(buffer,0,count);frames+=count/2;codec.queueInputBuffer(index,0,count,at,0);
                        }
                        lastProgress=System.nanoTime();
                    }
                }
                int index=codec.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    track=muxer.addTrack(codec.getOutputFormat());muxer.start();muxing=true;
                }else if(index>=0){
                    ByteBuffer data=codec.getOutputBuffer(index);
                    if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        if(!muxing||data==null)throw new IOException("Thiếu dữ liệu M4A.");
                        data.position(info.offset);data.limit(info.offset+info.size);muxer.writeSampleData(track,data,info);
                    }
                    done=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    codec.releaseOutputBuffer(index,false);
                    lastProgress=System.nanoTime();
                }
            }
            if(!muxing)throw new IOException("Không có luồng âm thanh M4A.");
            muxing=false;
            muxer.stop();
        }finally{
            if(muxer!=null){
                if(muxing)try{muxer.stop();}catch(RuntimeException ignored){}
                muxer.release();
            }
            codec.release();
        }
    }
}
