package com.audiobook.blind;

import org.jsoup.*;
import org.jsoup.nodes.*;
import org.jsoup.parser.Parser;
import java.io.*;
import java.net.*;
import java.util.*;

final class NewsSources {
 public static final String AGENT="Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
 public static class Category{public String name,url;public Category(String n,String u){name=n;url=u;}}
 public static class Story{public String title,url; public final long publishedAt; public Story(String t,String u){this(t,u,0);} public Story(String t,String u,long time){title=t;url=u;publishedAt=time;}}
 static String host(String url){try{String h=URI.create(url).getHost();return h==null?"":h.toLowerCase(Locale.ROOT).replaceFirst("^www\\.","");}catch(Exception e){return "";}}
 static boolean same(String a,String b){return !host(a).isEmpty()&&host(a).equals(host(b));}
 static String cleanUrl(String base,String value){try{URI origin=URI.create(base);String ref=value.trim();URI u=ref.startsWith("?")?URI.create(origin.getScheme()+"://"+origin.getRawAuthority()+origin.getRawPath()+ref):origin.resolve(ref);if(!Arrays.asList("https","http").contains(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null)return "";return u.toASCIIString().split("#",2)[0];}catch(Exception e){return "";}}
 private static Document fetch(String url)throws IOException{return fetch(url,null);}
 private static Document fetch(String url,String referer)throws IOException{
  String clean=cleanUrl(url,url);if(clean.isEmpty())throw new IOException("Địa chỉ nguồn không hợp lệ.");
  PublicNewsHttp.Response response=PublicNewsHttp.fetch(clean,referer);
  String body=response.body;
  if(body.length()<80||body.matches("(?is).*<title>[^<]*(Just a moment|Access denied|Attention Required)[^<]*</title>.*"))throw new IOException("Nguồn chưa trả nội dung công khai.");
  boolean markup=isFeed(body);
  Document doc=Jsoup.parse(body,response.url,markup?Parser.xmlParser():Parser.htmlParser());return doc;
 }
 static boolean isFeed(String body){return body.matches("(?is).*?<(?:(?:[a-z]+:)?rss|feed|rdf:RDF)[\\s>].*")&&!body.matches("(?is).*?<html[\\s>].*");}
 static List<Story> feed(String requested, String publisher) throws IOException {
  Set<String> addresses=new LinkedHashSet<>(Arrays.asList(requested,NewsReferenceCatalog.alternative(requested),NewsReader.fallback(requested)));
  for(NewsCatalog.Source source:NewsCatalog.ALL)if(source.feed.equals(requested))addresses.add(source.url);
  IOException failure=null;
  for(String address:addresses){
   if(address.isEmpty()||Thread.currentThread().isInterrupted())continue;
   try{
    Document document=fetch(address);
    if(!NewsCatalog.publisher(publisher,document.baseUri())&&!NewsCatalog.publisher(address,document.baseUri()))
     throw new IOException("Danh sách chuyển sang nguồn khác.");
    List<Story> rows=NewsReader.listing(document,address);
    if(!rows.isEmpty())return rows;
   }catch(IOException error){if(failure==null)failure=error;}
  }
  if(failure!=null)throw failure;
  return Collections.emptyList();
 }

 static String body(String url)throws IOException{
  Document first;
  try { first=fetch(url,publisherHome(url)); }
  catch(IOException failure){return retryBaoMoi(url,failure);}
  try{return readArticleWithAmp(first,url);}
  catch(NewsReader.Unavailable error){if(!error.mayRetry)throw error;return retryBaoMoi(url,error);}
 }
 static String baoMoiArticleId(String url) {
  if (!host(url).equals("baomoi.com")) return "";
  try {
   java.util.regex.Matcher match=java.util.regex.Pattern.compile("(?:-c|/c/)([0-9]+)\\.epi$").matcher(URI.create(url).getPath());
   return match.find()?match.group(1):"";
  }catch(RuntimeException invalid){return "";}
 }
 private static String retryBaoMoi(String url, IOException failure) throws IOException {
  String id=baoMoiArticleId(url);
  if(id.isEmpty()||URI.create(url).getPath().startsWith("/c/"))throw failure;
  if(failure instanceof PublicNewsHttp.Status){
   int code=((PublicNewsHttp.Status)failure).code;
   if(code!=404 && code!=408 && code!=500 && code!=502 && code!=503 && code!=504)throw failure;
  }
  String alternate="https://baomoi.com/c/"+id+".epi";
  try {
   Document page=fetch(alternate,publisherHome(url));
   if(!id.equals(baoMoiArticleId(page.baseUri())))throw failure;
   Element canonical=page.selectFirst("link[rel=canonical][href]");
   if(canonical!=null&&!id.equals(baoMoiArticleId(cleanUrl(page.baseUri(),canonical.attr("href")))))throw failure;
   return readArticleWithAmp(page,page.baseUri());
  }catch(IOException alternateFailure){
   if(alternateFailure!=failure)failure.addSuppressed(alternateFailure);
   throw failure;
  }
 }
 private static String readArticleWithAmp(Document first,String url)throws IOException {
  try{return readArticlePages(first,url);}catch(NewsReader.Unavailable e){
   Element amp=first.selectFirst("link[rel=amphtml][href]");
   if(amp==null||!e.mayRetry)throw e;
   String alternative=cleanUrl(first.baseUri(),amp.attr("href"));
   if(!alternative.startsWith("https://")||alternative.equals(first.baseUri())||!NewsCatalog.publisher(url,alternative))throw e;
   Document fallback=fetch(alternative,first.baseUri());
   Element canonical=fallback.selectFirst("link[rel=canonical][href]");
   if(canonical==null||!NewsReader.sameCanonical(first.baseUri(),cleanUrl(fallback.baseUri(),canonical.attr("href"))))throw e;
   return readArticlePages(fallback,url);
  }
 }
 private static String publisherHome(String url){try{URI u=URI.create(url);return u.getScheme()+"://"+u.getAuthority()+"/";}catch(Exception e){return "";}}
 static String readArticlePages(Document doc,String url)throws IOException{
  if(!NewsCatalog.publisher(url,doc.baseUri()))throw new IOException("Trang đã chuyển đến nguồn khác.");
  url=doc.baseUri();
  StringBuilder text=new StringBuilder();Set<String> visited=new HashSet<>(),pageBodies=new HashSet<>();String current=url;
  for(int page=0;page<10;page++){if(!visited.add(current))break;String body=NewsReader.body(doc,current);if(!pageBodies.add(body))throw new IOException("Trang sau lặp lại trang trước; chưa lấy đủ toàn bài.");if(page>0){String title=heading(doc);if(!title.isEmpty()&&body.startsWith(title))body=body.substring(title.length()).trim();}text.append(body).append("\n\n");String next=NewsReader.nextPage(doc,current);if(next.isEmpty())return text.toString().trim();if(visited.contains(next))throw new IOException("Phân trang bị lặp; không coi phần đã lấy là toàn bài.");if(page==9)throw new IOException("Bài có hơn 10 trang. Hãy mở trang nguồn để đọc đủ các phần.");String previous=current;current=next;doc=fetch(current,previous);if(!same(current,doc.baseUri()))throw new IOException("Trang tiếp theo chuyển sang nguồn khác.");}
  return text.toString().trim();
 }
 static boolean articleHeading(Element h){
  if(NewsReader.excludedBody(h))return false;
  for(Element p=h.parent();p!=null;p=p.parent())if(p.tagName().equals("header")){
   String role=(p.id()+" "+p.className()+" "+h.className()).toLowerCase(Locale.ROOT);
   if(!role.matches(".*(?:article|post|entry|detail|story).*")&&p.closest("article,main,[role=main]")==null)return false;
  }
  return true;
 }
 static String heading(Document doc){String[] selectors={"h1.title-detail","h1.article-title","h1.singular-title","h1.content-detail-title","h1.detail-title",".chapter-title",".entry-title","h1"};for(String selector:selectors)for(Element h:doc.select(selector))if(articleHeading(h)&&h.text().trim().length()>0)return h.text().trim();return "";}
 static String container(String h){if(h.startsWith("truyenfull."))return "#chapter-c, .chapter-c, #chapter-content, .chapter-content";if(h.equals("vnexpress.net"))return "article.fck_detail, .fck_detail";if(h.equals("dantri.com.vn"))return ".singular-content, .dt-news__content";if(h.equals("tuoitre.vn"))return ".detail-content, .detail-c, [data-role=content]";if(h.equals("thanhnien.vn"))return ".detail__cmain, .detail-cmain, .detail-content, .cms-body";if(h.equals("vietnamnet.vn"))return "#maincontent, .maincontent, .content-detail-body";if(h.equals("vov.vn"))return ".article-content, .text-long";if(h.equals("vtv.vn"))return "#entry-body, .vtv-story-content, .detail-content";if(h.equals("baophapluat.vn"))return ".article__body, .article-body, .cms-body";if(h.equals("baomoi.com"))return ".article__body, .article-content, .body-content";if(h.contains("vnthuquan"))return "#noidung, .noidung, .truyen_text, .chuong, .baiviet";return "article [itemprop=articleBody], [itemprop=articleBody], .entry-content, .chapter-content, .chapter-c, #chapter-c, .article-body, .article-content, .cms-body, .detail-content";}
 static boolean junk(Element element){return junk(element,true);}
 static boolean junk(Element element,boolean navigation){for(Element n=element;n!=null;n=n.parent()){String tag=n.tagName().toLowerCase(Locale.ROOT);if(Arrays.asList("footer","aside","form").contains(tag)||(navigation&&Arrays.asList("nav","header").contains(tag)))return true;String id=(n.id()+" "+n.className()+" "+n.attr("role")).toLowerCase(Locale.ROOT);if(id.matches(".*(?:^|[ _-])(ads?|advert[^ ]*|banner|sponsor[^ ]*|related[^ ]*|relate-news|tin-lien-quan|comment[^ ]*|sidebar|col-truyen-side|list-side|social|share|newsletter|read-more|recommend[^ ]*|pagination)(?:[ _-]|$).*"))return true;}return false;}
}
