package vn.ghiam.cuocgoi;
import android.content.*;
final class CallNames {
 static String clean(String text){return text==null?"":text.replaceAll("[\\/:*?\"<>|\\p{Cntrl}]"," ").replace((char)92,' ').trim().replaceAll("\\s+"," ");}
 static String title(Context c,String app,String person){String label=clean(app);if(label.isEmpty()||label.equals("Ghi âm cuộc gọi")||label.startsWith("Điện thoại")||label.equals("Cuộc gọi hệ thống")||AppCatalog.validPackage(label))label="Ghi âm cuộc gọi";else if(!label.startsWith("Ghi âm"))label="Ghi âm "+label;String who=clean(person);return label+(!who.isEmpty()&&c.getSharedPreferences("recorder",0).getBoolean("caller_in_filename",true)?" — "+who.substring(0,Math.min(100,who.length())):"");}
 static String filename(String title,String extension){String safe=clean(title);if(safe.isEmpty())safe="Bản ghi";StringBuilder out=new StringBuilder();int bytes=0;for(int at=0;at<safe.length();){int code=safe.codePointAt(at);String piece=new String(Character.toChars(code));int size=piece.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;if(bytes+size>180)break;out.append(piece);bytes+=size;at+=Character.charCount(code);}return out.toString()+"."+extension;}
}
