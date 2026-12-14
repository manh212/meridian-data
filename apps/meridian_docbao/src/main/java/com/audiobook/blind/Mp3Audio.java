package com.audiobook.blind;

import de.sciss.jump3r.mp3.*;
import de.sciss.jump3r.mpg.*;
import java.io.*;

final class Mp3Audio {
    static void encode(File raw,File target,int rate)throws IOException{encode(raw,target,rate,64);}
    static void encode(File raw,File target,int rate,int kbps)throws IOException{
        Lame encoder=new Lame();
        BitStream bits=new BitStream();
        GainAnalysis gain=new GainAnalysis();
        Presets presets=new Presets();
        QuantizePVT quantizePvt=new QuantizePVT();
        Quantize quantize=new Quantize();
        VBRTag tag=new VBRTag();
        Version version=new Version();
        ID3Tag id3=new ID3Tag();
        Reservoir reservoir=new Reservoir();
        Takehiro takehiro=new Takehiro();
        MPGLib mpg=new MPGLib();
        Interface decoder=new Interface();
        Common common=new Common();
        encoder.setModules(gain,bits,presets,quantizePvt,quantize,tag,version,id3,mpg);
        bits.setModules(gain,mpg,version,tag);
        id3.setModules(bits,version);
        presets.setModules(encoder);
        quantize.setModules(bits,reservoir,quantizePvt,takehiro);
        quantizePvt.setModules(takehiro,reservoir,encoder.enc.psy);
        reservoir.setModules(bits);
        takehiro.setModules(quantizePvt);
        tag.setModules(encoder,bits,version);
        mpg.setModules(decoder,common);
        decoder.setModules(tag,common);

        LameGlobalFlags parameters=encoder.lame_init();
        try{
            parameters.in_samplerate=rate;parameters.out_samplerate=rate;parameters.num_channels=1;
            parameters.mode=MPEGMode.MONO;parameters.brate=kbps;parameters.quality=4;
            parameters.bWriteVbrTag=false;parameters.write_id3tag_automatic=false;
            id3.id3tag_init(parameters);
            if(encoder.lame_init_params(parameters)<0)throw new IOException("Không mở được bộ mã hóa MP3.");
            try(RandomAccessFile input=new RandomAccessFile(raw,"r");OutputStream output=new FileOutputStream(target)){
                byte[] pcm=new byte[4096],encoded=new byte[12000];
                int[] samples=new int[pcm.length/2];
                while(input.getFilePointer()<input.length()){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    int size=(int)Math.min(pcm.length,input.length()-input.getFilePointer());
                    input.readFully(pcm,0,size);
                    for(int i=0;i<size/2;i++)samples[i]=(short)((pcm[i*2]&255)|(pcm[i*2+1]<<8))<<16;
                    int result=encoder.lame_encode_buffer_int(parameters,samples,samples,size/2,encoded,0,encoded.length);
                    if(result<0)throw new IOException("Bộ mã hóa MP3 không xử lý được một đoạn.");
                    output.write(encoded,0,result);
                }
                int result=encoder.lame_encode_flush(parameters,encoded,0,encoded.length);
                if(result<0)throw new IOException("Không hoàn tất được tệp MP3.");
                output.write(encoded,0,result);
            }
        }finally{encoder.lame_close(parameters);}
    }
}
