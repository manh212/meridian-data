package com.audiobook.blind;

import java.util.*;
import java.text.Normalizer;

final class ArticleBodyPolicy {
 static String key(String s){
  return Normalizer.normalize(s,Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
    .replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
 }
 static boolean hasBody(String raw,String title,List<String> summaries){
  String body=key(raw),heading=key(title);
  if(!heading.isEmpty()&&(body.equals(heading)||body.startsWith(heading+" ")))body=body.substring(heading.length()).trim();
  LinkedHashSet<String> leads=new LinkedHashSet<>();
  for(String summary:summaries){String lead=key(summary);if(lead.length()>=18)leads.add(lead);}
  boolean consumed;
  do{
   consumed=false;
   for(String lead:leads){
    if(body.equals(lead)||lead.startsWith(body+" "))return false;
    if(body.startsWith(lead+" ")){body=body.substring(lead.length()).trim();consumed=true;break;}
   }
  }while(consumed);
  return body.length()>=24&&body.split(" ").length>=5;
 }
}
