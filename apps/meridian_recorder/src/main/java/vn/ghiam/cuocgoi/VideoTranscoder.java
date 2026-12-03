package vn.ghiam.cuocgoi;

import android.graphics.SurfaceTexture;
import android.media.*;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.io.*;
import java.nio.*;

/** Decoder -> external texture -> GLES color/crop/mirror -> H.264 surface encoder. Audio is muxed by MediaEditor. */
final class VideoTranscoder {
 static void render(File input,File output,long start,EditOptions options)throws Exception {
  MediaExtractor extractor=new MediaExtractor();MediaCodec decoder=null,encoder=null;MediaMuxer muxer=null;Surface sink=null;GlFrames gl=null;
  try {
   extractor.setDataSource(input.getAbsolutePath());int track=-1;MediaFormat source=null;
   for(int n=0;n<extractor.getTrackCount();n++){MediaFormat f=extractor.getTrackFormat(n);if(f.getString(MediaFormat.KEY_MIME).startsWith("video/")){source=f;track=n;break;}}
   if(track<0)throw new IOException("Tệp không có hình ảnh");
   MediaMetadataRetriever reader=new MediaMetadataRetriever();int rotation=0;
   try{reader.setDataSource(input.getAbsolutePath());String angle=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);rotation=((angle==null?0:Integer.parseInt(angle))+options.rotation)%360;}finally{reader.release();}
   int w=source.getInteger(MediaFormat.KEY_WIDTH),h=source.getInteger(MediaFormat.KEY_HEIGHT);if(rotation==90||rotation==270){int swap=w;w=h;h=swap;}
   double scale=options.videoHeight>0?Math.min(1,options.videoHeight/(double)h):1;w=Math.max(2,(int)(w*scale)/2*2);h=Math.max(2,(int)(h*scale)/2*2);
   encoder=MediaCodec.createEncoderByType("video/avc");MediaCodecInfo.VideoCapabilities caps=encoder.getCodecInfo().getCapabilitiesForType("video/avc").getVideoCapabilities();w=Math.max(caps.getWidthAlignment(),w/caps.getWidthAlignment()*caps.getWidthAlignment());h=Math.max(caps.getHeightAlignment(),h/caps.getHeightAlignment()*caps.getHeightAlignment());if(!caps.isSizeSupported(w,h))throw new IOException("Bộ mã hóa không hỗ trợ kích thước đã chọn. Hãy chọn 480p hoặc 720p.");
   MediaFormat target=MediaFormat.createVideoFormat("video/avc",w,h);target.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);target.setInteger(MediaFormat.KEY_FRAME_RATE,options.videoFps);target.setInteger(MediaFormat.KEY_BIT_RATE,options.videoMbps*1000000);target.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);if(Build.VERSION.SDK_INT>=29)target.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
   encoder.configure(target,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);sink=encoder.createInputSurface();encoder.start();
   gl=new GlFrames(sink,w,h,rotation,options);
   // Apply rotation in our shader, not inside the decoder's output surface.
   source.setInteger("rotation-degrees",0);decoder=MediaCodec.createDecoderByType(source.getString(MediaFormat.KEY_MIME));decoder.configure(source,gl.surface,null,0);decoder.start();
   muxer=new MediaMuxer(output.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);extractor.selectTrack(track);extractor.seekTo(start*1000,MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
   boolean inputEnd=false,decoderEnd=false,encoderEnd=false,signalled=false,muxStarted=false;int outputTrack=-1;long previous=-1,progress=SystemClock.elapsedRealtime();long frameInterval=1000000/options.videoFps;
   MediaCodec.BufferInfo decoded=new MediaCodec.BufferInfo(),encoded=new MediaCodec.BufferInfo();
   while(!encoderEnd){
    if(Thread.currentThread().isInterrupted())throw new IOException("Đã hủy hiệu chỉnh video");if(output.getParentFile().getUsableSpace()<20*1024*1024)throw new IOException("Không đủ dung lượng để hiệu chỉnh video");
    // Drain before submitting another rendered frame to avoid a full encoder queue.
    int out;while((out=encoder.dequeueOutputBuffer(encoded,0))>=0){ByteBuffer bytes=encoder.getOutputBuffer(out);if(encoded.size>0&&(encoded.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!muxStarted)throw new IOException("Thiếu định dạng video đầu ra");bytes.position(encoded.offset);bytes.limit(encoded.offset+encoded.size);muxer.writeSampleData(outputTrack,bytes,encoded);}encoderEnd=(encoded.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;encoder.releaseOutputBuffer(out,false);progress=SystemClock.elapsedRealtime();if(encoderEnd)break;}
    if(out==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){if(muxStarted)throw new IOException("Định dạng video thay đổi giữa phiên");outputTrack=muxer.addTrack(encoder.getOutputFormat());muxer.start();muxStarted=true;progress=SystemClock.elapsedRealtime();}
    if(!inputEnd){int index=decoder.dequeueInputBuffer(10000);if(index>=0){ByteBuffer data=decoder.getInputBuffer(index);data.clear();long time=extractor.getSampleTime();int n=time<0||time>=options.endMs*1000?-1:extractor.readSampleData(data,0);if(n<0){decoder.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}else{decoder.queueInputBuffer(index,0,n,time,0);extractor.advance();}progress=SystemClock.elapsedRealtime();}}
    if(!decoderEnd){int index=decoder.dequeueOutputBuffer(decoded,10000);if(index>=0){long time=(long)((decoded.presentationTimeUs-start*1000)/options.speed);boolean draw=decoded.size>0&&decoded.presentationTimeUs>=start*1000&&decoded.presentationTimeUs<options.endMs*1000&&(previous<0||time-previous>=frameInterval);decoder.releaseOutputBuffer(index,draw);if(draw){gl.draw(Math.max(0,time)*1000);previous=time;}decoderEnd=(decoded.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;progress=SystemClock.elapsedRealtime();}}
    if(decoderEnd&&!signalled){encoder.signalEndOfInputStream();signalled=true;}
    if(SystemClock.elapsedRealtime()-progress>30000)throw new IOException("Bộ mã hóa video không phản hồi");
   }
   if(!muxStarted||previous<0)throw new IOException("Không có khung hình trong khoảng đã chọn");muxer.stop();
  } finally {
   if(decoder!=null){try{decoder.stop();}catch(Exception ignored){}decoder.release();}
   if(gl!=null){gl.surface.release();gl.close();}if(encoder!=null){try{encoder.stop();}catch(Exception ignored){}encoder.release();}if(sink!=null)sink.release();if(muxer!=null)try{muxer.release();}catch(Exception ignored){}extractor.release();
  }
 }
 private static final class GlFrames {
  private EGLDisplay display=EGL14.EGL_NO_DISPLAY;private EGLContext context=EGL14.EGL_NO_CONTEXT;private EGLSurface window=EGL14.EGL_NO_SURFACE;
  private SurfaceTexture texture;final Surface surface;private int program,textureId;private final FloatBuffer vertices;private final float[] matrix=new float[16];private final int width,height,angle;private final EditOptions options;private final Object lock=new Object();private boolean frame;private final HandlerThread callbacks;
  GlFrames(Surface encoder,int w,int h,int rotation,EditOptions o)throws Exception {
   width=w;height=h;angle=rotation;options=o;callbacks=new HandlerThread("VideoEdit-Frames");callbacks.start();Surface prepared=null;
   try {
    display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] versions=new int[2];if(display==EGL14.EGL_NO_DISPLAY||!EGL14.eglInitialize(display,versions,0,versions,1))throw new IOException("Không khởi tạo được OpenGL");
    int[] config={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,0x3142,1,EGL14.EGL_NONE};EGLConfig[] configs=new EGLConfig[1];int[] count=new int[1];if(!EGL14.eglChooseConfig(display,config,0,configs,0,1,count,0)||count[0]<1)throw new IOException("Không có cấu hình OpenGL để ghi video");context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);window=EGL14.eglCreateWindowSurface(display,configs[0],encoder,new int[]{EGL14.EGL_NONE},0);if(!EGL14.eglMakeCurrent(display,window,window,context))throw new IOException("Không mở được bề mặt video");
    String vertex="attribute vec4 position;attribute vec2 texcoord;varying vec2 uv;void main(){gl_Position=position;uv=texcoord;}";
    String fragment="#extension GL_OES_EGL_image_external : require\nprecision mediump float;uniform samplerExternalOES image;uniform mat4 transform;uniform float zoom;uniform float mirror;uniform float angle;uniform float brightness;uniform float contrast;uniform float gray;varying vec2 uv;void main(){vec2 p=(uv-0.5)*zoom;p.x*=mirror;float cs=cos(angle),sn=sin(angle);p=mat2(cs,-sn,sn,cs)*p;vec2 q=(transform*vec4(p+0.5,0.0,1.0)).xy;vec4 c=texture2D(image,q);vec3 rgb=clamp((c.rgb-0.5)*contrast+0.5+brightness,0.0,1.0);float y=dot(rgb,vec3(0.299,0.587,0.114));gl_FragColor=vec4(mix(rgb,vec3(y),gray),1.0);}";
    int vs=shader(GLES20.GL_VERTEX_SHADER,vertex),fs=shader(GLES20.GL_FRAGMENT_SHADER,fragment);program=GLES20.glCreateProgram();GLES20.glAttachShader(program,vs);GLES20.glAttachShader(program,fs);GLES20.glLinkProgram(program);GLES20.glDeleteShader(vs);GLES20.glDeleteShader(fs);int[] success=new int[1];GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,success,0);if(success[0]==0)throw new IOException("Không liên kết được bộ lọc video");
    int[] textures=new int[1];GLES20.glGenTextures(1,textures,0);textureId=textures[0];GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,textureId);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
    texture=new SurfaceTexture(textureId);texture.setOnFrameAvailableListener(t->{synchronized(lock){frame=true;lock.notifyAll();}},new Handler(callbacks.getLooper()));prepared=new Surface(texture);
   }catch(Exception e){if(prepared!=null)prepared.release();close();throw e;}
   surface=prepared;vertices=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer();vertices.put(new float[]{-1,-1,0,0,1,-1,1,0,-1,1,0,1,1,1,1,1}).position(0);
  }
  private int shader(int kind,String source)throws IOException{int s=GLES20.glCreateShader(kind);GLES20.glShaderSource(s,source);GLES20.glCompileShader(s);int[] result=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,result,0);if(result[0]==0){GLES20.glDeleteShader(s);throw new IOException("Thiết bị không hỗ trợ bộ lọc OpenGL");}return s;}
  void draw(long timestamp)throws Exception {
   synchronized(lock){long until=SystemClock.elapsedRealtime()+10000;while(!frame){long left=until-SystemClock.elapsedRealtime();if(left<=0)throw new IOException("Không nhận được khung hình giải mã");lock.wait(left);}frame=false;}texture.updateTexImage();texture.getTransformMatrix(matrix);
   GLES20.glViewport(0,0,width,height);GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,textureId);GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"image"),0);GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"transform"),1,false,matrix,0);uniform("zoom",options.crop/100f);uniform("mirror",options.mirror?-1:1);uniform("angle",(float)Math.toRadians(angle));uniform("brightness",(float)options.brightness);uniform("contrast",(float)options.contrast);uniform("gray",options.gray?1:0);
   int position=GLES20.glGetAttribLocation(program,"position"),coord=GLES20.glGetAttribLocation(program,"texcoord");vertices.position(0);GLES20.glVertexAttribPointer(position,2,GLES20.GL_FLOAT,false,16,vertices);GLES20.glEnableVertexAttribArray(position);vertices.position(2);GLES20.glVertexAttribPointer(coord,2,GLES20.GL_FLOAT,false,16,vertices);GLES20.glEnableVertexAttribArray(coord);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);if(GLES20.glGetError()!=GLES20.GL_NO_ERROR)throw new IOException("Không áp dụng được bộ lọc video");EGLExt.eglPresentationTimeANDROID(display,window,timestamp);if(!EGL14.eglSwapBuffers(display,window))throw new IOException("Không chuyển được hình tới bộ mã hóa");
  }
  private void uniform(String key,float value){GLES20.glUniform1f(GLES20.glGetUniformLocation(program,key),value);}
  void close(){if(texture!=null)texture.release();if(program!=0&&display!=EGL14.EGL_NO_DISPLAY)GLES20.glDeleteProgram(program);if(display!=EGL14.EGL_NO_DISPLAY){EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);if(window!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,window);if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);EGL14.eglReleaseThread();EGL14.eglTerminate(display);}callbacks.quitSafely();}
 }
}
