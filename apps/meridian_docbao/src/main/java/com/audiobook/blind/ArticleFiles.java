package com.audiobook.blind;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class ArticleFiles {
    enum Format {
        TXT("txt","text/plain"), DOCX("docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        PDF("pdf","application/pdf"), HTML("html","text/html"),
        WAV("wav","audio/wav"), MP3("mp3","audio/mpeg"), M4A("m4a","audio/mp4");

        final String extension,mime;
        Format(String extension,String mime){this.extension=extension;this.mime=mime;}
        boolean audio(){return this==WAV||this==MP3||this==M4A;}
    }

    final String title,source,url,time;
    final List<String> paragraphs;

    ArticleFiles(String title,String source,String url,String time,List<String> paragraphs){
        this.title=title;this.source=source;this.url=url;this.time=time;
        this.paragraphs=new ArrayList<>(paragraphs);
    }

    private List<String> blocks(){
        List<String> result=new ArrayList<>(paragraphs);
        result.add("Nguồn: "+source+(time.isEmpty()?"":" · "+time));
        result.add(url);
        return result;
    }

    String plain(){return String.join("\n\n",blocks());}

    String name(Format format){
        String base=title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_").trim();
        if(base.length()>80)base=base.substring(0,Character.isHighSurrogate(base.charAt(79))?79:80).trim();
        return (base.isEmpty()?"Bài báo":base)+"."+format.extension;
    }

    void write(Format format,OutputStream output)throws IOException{
        switch(format){
            case TXT: bytes(output,plain());break;
            case HTML:
                StringBuilder html=new StringBuilder("<!doctype html><html lang=\"vi\"><meta charset=\"utf-8\"><title>")
                    .append(escape(title)).append("</title><body><h1>").append(escape(title)).append("</h1>");
                List<String> rows=blocks();
                for(int i=1;i<rows.size();i++)html.append("<p>").append(escape(rows.get(i))).append("</p>");
                bytes(output,html.append("</body></html>").toString());
                break;
            case DOCX: docx(output);break;
            case PDF: pdf(output);break;
            default: throw new IOException("Định dạng văn bản chưa hỗ trợ.");
        }
    }

    private void docx(OutputStream output)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(new java.io.FilterOutputStream(output){
            @Override public void close()throws IOException{flush();}
        })){
            part(zip,"[Content_Types].xml","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>");
            part(zip,"_rels/.rels","<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>");
            StringBuilder doc=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>");
            for(String row:blocks())doc.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(escape(row)).append("</w:t></w:r></w:p>");
            part(zip,"word/document.xml",doc.append("</w:body></w:document>").toString());
            zip.finish();
        }
    }

    private void pdf(OutputStream output)throws IOException{
        PdfDocument pdf=new PdfDocument();
        PdfDocument.Page page=null;
        try{
            int number=1;
            page=pdf.startPage(new PdfDocument.PageInfo.Builder(595,842,number).create());
            int y=42;
            boolean heading=true;
            for(String row:blocks()){
                TextPaint paint=new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                paint.setTypeface(heading?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
                paint.setTextSize(heading?19:12);
                heading=false;
                StaticLayout layout=StaticLayout.Builder.obtain(row,0,row.length(),paint,511)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2,1).setIncludePad(false).build();
                for(int i=0;i<layout.getLineCount();i++){
                    int height=layout.getLineBottom(i)-layout.getLineTop(i);
                    if(y+height>800){
                        pdf.finishPage(page);
                        page=pdf.startPage(new PdfDocument.PageInfo.Builder(595,842,++number).create());
                        y=42;
                    }
                    android.graphics.Canvas canvas=page.getCanvas();
                    canvas.save();
                    canvas.clipRect(42,y,553,y+height);
                    canvas.translate(42,y-layout.getLineTop(i));
                    layout.draw(canvas);
                    canvas.restore();
                    y+=height;
                }
                y+=8;
            }
            pdf.finishPage(page);
            page=null;
            pdf.writeTo(output);
        }finally{
            if(page!=null)pdf.finishPage(page);
            pdf.close();
        }
    }

    private static void part(ZipOutputStream zip,String path,String value)throws IOException{
        zip.putNextEntry(new ZipEntry(path));bytes(zip,value);zip.closeEntry();
    }

    private static void bytes(OutputStream output,String value)throws IOException{output.write(value.getBytes(StandardCharsets.UTF_8));}

    private static String escape(String value){
        return value.replaceAll("[\\p{Cntrl}&&[^\\t\\n\\r]]","").replace("&","&amp;").replace("<","&lt;")
            .replace(">","&gt;").replace("\"","&quot;");
    }

    interface Writer{void write(OutputStream out)throws IOException;}

    static String publish(Context context,String name,Format format,Writer writer)throws IOException{
        checkCancelled();
        if(Build.VERSION.SDK_INT>=29){
            ContentResolver resolver=context.getContentResolver();
            ContentValues values=new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            values.put(MediaStore.MediaColumns.MIME_TYPE,format.mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/");
            values.put(MediaStore.MediaColumns.IS_PENDING,1);
            Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(uri==null)throw new IOException("Không mở được thư mục Download.");
            boolean saved=false;
            try{
                try(OutputStream out=resolver.openOutputStream(uri,"w")){
                    if(out==null)throw new IOException("Không mở được tệp trong Download.");
                    writer.write(out);
                }
                try(android.os.ParcelFileDescriptor check=resolver.openFileDescriptor(uri,"r")){
                    if(check==null||check.getStatSize()<=0)throw new IOException("Tệp tải xuống bị rỗng.");
                }
                checkCancelled();
                values.clear();values.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(resolver.update(uri,values,null,null)!=1)throw new IOException("Không hiện được tệp trong Download.");
                saved=true;
                try(android.database.Cursor row=resolver.query(uri,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
                    return row!=null&&row.moveToFirst()?row.getString(0):name;
                }catch(RuntimeException ignored){return name;}
            }finally{if(!saved)resolver.delete(uri,null,null);}
        }
        File directory=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Không tạo được thư mục Download.");
        File temporary=File.createTempFile(".docbao-",".part",directory);
        try{
            try(OutputStream out=new FileOutputStream(temporary)){writer.write(out);}
            checkCancelled();
            if(temporary.length()<=0)throw new IOException("Tệp tải xuống bị rỗng.");
            File file=new File(directory,name);
            int dot=name.lastIndexOf('.');
            for(int i=2;file.exists();i++)file=new File(directory,name.substring(0,dot)+" ("+i+")"+name.substring(dot));
            if(!temporary.renameTo(file))throw new IOException("Không chuyển được tệp vào Download.");
            MediaScannerConnection.scanFile(context,new String[]{file.getPath()},new String[]{format.mime},null);
            return file.getName();
        }finally{temporary.delete();}
    }

    private static void checkCancelled()throws IOException{
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
    }

    static void copy(File from,OutputStream out)throws IOException{
        try(FileInputStream in=new FileInputStream(from)){
            byte[] buffer=new byte[32768];int count;
            while((count=in.read(buffer))!=-1){
                checkCancelled();
                out.write(buffer,0,count);
            }
        }
    }
}
