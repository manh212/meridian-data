package com.audiobook.blind;

import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.select.Elements;
import org.json.*;
import java.io.IOException;
import java.net.URI;
import java.util.*;

/** Public feed/listing/article rules ported from Radio Khiem Thi 5.25. */
final class NewsReader {
 private static final Set<String> FEED_ARTICLES=Collections.synchronizedSet(new LinkedHashSet<String>());
 static void rememberArticle(String url){synchronized(FEED_ARTICLES){if(FEED_ARTICLES.size()>5000)FEED_ARTICLES.clear();FEED_ARTICLES.add(url);}}
 static boolean knownFeedArticle(String url){return FEED_ARTICLES.contains(url);}
 static boolean article(String url) {
  String h=NewsSources.host(url); String p;
  try {URI u=URI.create(url);p=u.getPath().toLowerCase(Locale.ROOT);if(u.getUserInfo()!=null||!Arrays.asList("http","https").contains(u.getScheme()))return false;} catch(Exception e){return false;}
  if(p.matches("/(?:tag|tags|topic|topics|chu-de|author|authors)/.*"))return false;
  if(h.endsWith(".espn.com"))h="espn.com";
  switch(h){
   case "vnanet.vn":return p.matches(".*\\.(html|vna)")||vnaTracking(url);
   case "baomoi.com":return p.matches(".*-c\\d+\\.epi");
   case "apnews.com":return p.startsWith("/article/");
   case "reutersbest.com":return p.matches("/[^/]+-[^/]+/?");
   case "bbc.com":case "bbc.co.uk":return p.contains("/articles/")||p.matches("/(?:news|sport)/.+[a-z0-9-]{6,}");
   case "theguardian.com":return p.matches("/[^/]+/\\d{4}/[^/]+/\\d{1,2}/.+");
   case "npr.org":return p.matches("/(?:sections/[^/]+/)?\\d{4}/\\d{2}/\\d{2}/.+");
   case "nytimes.com":case "japantimes.co.jp":return p.matches("/\\d{4}/\\d{2}/\\d{2}/.+");
   case "euronews.com":return !p.startsWith("/video/")&&p.matches("/(?:[a-z-]+/)*\\d{4}/\\d{2}/\\d{2}/.+");
   case "abc.net.au":return p.matches("/news/\\d{4}-\\d{2}-\\d{2}/[^/]+/\\d+/?");
   case "dw.com":return p.matches(".+/a-\\d+");
   case "aljazeera.com":return p.matches("/(?:news|features|opinions|sports)/\\d{4}/\\d{1,2}/\\d{1,2}/.+");
   case "france24.com":return p.matches("/en/[^/]+/\\d{8}-.+");
   case "thehindu.com":return p.matches(".+/article\\d+\\.ece");
   case "scmp.com":return p.contains("/article/");
   case "espn.com":return p.contains("/story/");
   case "skysports.com":return p.contains("/news/")&&p.matches(".*\\d{5,}.*");
   case "foxsports.com":return p.startsWith("/stories/");
   case "sportingnews.com":return p.contains("/news/");
   case "bangkokpost.com":return p.matches("/[^/]+/\\d+/.+");
   case "tienphong.vn":return p.matches(".*-post\\d+\\.tpo");
   case "vietnamnet.vn":return p.endsWith(".html")&&!p.contains("/video/")&&!p.contains("/tag/");
   case "znews.vn":case "zingnews.vn":return p.matches(".*-post\\d+\\.html");
   case "nld.com.vn":return p.matches(".*-\\d{5,}\\.htm");
   case "tuoitre.vn":return p.matches(".*-\\d{6,}\\.htm")||(p.startsWith("/phunuonline/")&&p.matches(".*-a?\\d{4,}\\.html?"));
   case "phunuonline.com.vn":return p.matches(".*-a?\\d{4,}\\.html?")&&!p.contains("/video/");
   case "vietnamlawmagazine.vn":return p.matches("/[^/]+-\\d{4,}\\.html");
   case "blogradio.vn":return p.matches(".*-nw\\d+\\.html");
   case "tanvanhay.vn":case "vanvn.vn":case "vanhocsaigon.com":case "reuters.com":
    return p.matches("/[^/]+-[^/]+/?")&&!Arrays.asList("dat-hoa-tam-hon","trong-mat-toi","thuong-nho-ngay-xua","khi-con-tim-ly-su","gioi-thieu","lien-he","loi-ngo","tac-gia","chinh-sach-bao-mat").contains(p.replaceAll("^/|/$",""));
   case "voz.vn":return p.matches("/t/[^/]+\\.\\d+/?");
   case "vietcetera.com":return p.matches("/vn/[^/]+-[^/]+/?");
   case "nasa.gov":return p.startsWith("/news-release/")||p.matches("/[^/]+/[^/]+-[^/]+/?");
   case "news.un.org":return p.contains("/story/");
   case "irishtimes.com":return p.matches("/(?:[^/]+/)+[0-9]{4}/[0-9]{2}/[0-9]{2}/[^/]+/?");
   case "english.kyodonews.net":return p.matches("/articles/-/[0-9]+/?");
   case "sp.m.jiji.com":return p.matches("/english/show/[0-9]+/?");
   case "ansa.it":return p.matches("/english/news/(?:[^/]+/)*[0-9]{4}/[0-9]{2}/[0-9]{2}/[^/]+\\.html");
   case "tass.com":return p.matches("/[a-z-]+/[0-9]+/?");
   case "english.news.cn":return p.matches("/[0-9]{8}/[a-f0-9]{24,}/c\\.html");
   case "en.antaranews.com":return p.matches("/news/[0-9]+/[^/]+/?");
   case "aa.com.tr":return p.matches("/en/[^/]+/[^/]+/[0-9]+/?");
   case "channelnewsasia.com":return p.matches("/(?:[^/]+/)+[^/]+-[0-9]{5,}/?");
   case "world.kbs.co.kr":return p.equals("/service/news_view.htm")&&url.matches("(?i).*[?&]seq_code=[0-9]+(?:&.*)?");
   case "en.yna.co.kr":return p.matches("/view/aen[0-9]+/?");
   case "baokhanhhoa.vn":return p.matches("/(?:[^/]+/)+[0-9]{6}/[^/]+-[0-9a-f]{6,}/?");
   default:return p.matches(".*\\.(?:html|htm|tpo|vov|ldo|vna)");
  }
 }
 static boolean vnaTracking(String url){
  try{URI u=URI.create(url);return NewsSources.host(url).equals("vnanet.vn")
   &&u.getPath().equalsIgnoreCase("/Frontend/TrackingView.aspx")
   &&String.valueOf(u.getQuery()).matches("(?i)IID=\\d+");}
  catch(Exception e){return false;}
 }
 static boolean feedLink(String base,String url){try{return NewsCatalog.publisher(base,url)&&!URI.create(url).getPath().replace("/","").isEmpty()&&!NewsSources.cleanUrl(url,url).isEmpty();}catch(Exception e){return false;}}
 static ArrayList<NewsSources.Story> listing(Document doc,String base){
  LinkedHashMap<String,NewsSources.Story> out=new LinkedHashMap<>();
  Elements items=doc.select("item,entry");
  if(!items.isEmpty()){
   for(Element item:items){Element t=item.selectFirst("title");String url="";for(Element a:item.select("link")){if(a.hasAttr("href")&&!Arrays.asList("","alternate").contains(a.attr("rel")))continue;url=NewsSources.cleanUrl(base,a.hasAttr("href")?a.attr("href"):a.text());if(!url.isEmpty())break;}
    if(url.isEmpty()){Element id=item.selectFirst("guid,id");if(id!=null)url=NewsSources.cleanUrl(base,id.text());}
    if (RadioNewsCatalog.canonicalHost(base).equals("viendongonline.com")
            && NewsSources.host(url).equals("viendongdaily.com") && url.startsWith("http://"))
        url="https://"+url.substring(7);
    String title=t==null?"":Jsoup.parse(t.text()).text().trim();
    if(title.length()>=7&&title.length()<=350&&feedLink(base,url)){out.putIfAbsent(url,new NewsSources.Story(title,url,published(item)));synchronized(FEED_ARTICLES){if(FEED_ARTICLES.size()>5000)FEED_ARTICLES.clear();FEED_ARTICLES.add(url);}}
   }
  }else{
   Document copy=doc.clone();for(Element form:copy.select("form"))form.unwrap();
   copy.select("script,style,nav,footer,aside,input,button,select,textarea,.related-posts,.related-news,.widget,.post-sidebar").remove();
   for(Element a:copy.select("a[href]")){if(!NewsSources.host(base).equals("tanvanhay.vn")&&NewsSources.junk(a,false))continue;String url=NewsSources.cleanUrl(doc.baseUri(),a.attr("href"));if(!NewsCatalog.publisher(base,url)||!article(url)||!FootballNewsCatalog.article(url))continue;
    Element heading=a.selectFirst("h1,h2,h3,h4,h5,.post-title");String title=heading==null?a.text():heading.text();if(title.trim().isEmpty())title=a.attr("title");title=title.replaceAll("\\s+"," ").trim();
    if(title.length()<(NewsSources.host(base).equals("tanvanhay.vn")?2:10)||title.length()>300||title.matches("(?iu)^(xem thêm|đọc tiếp|read more|quảng cáo)$"))continue;
    out.putIfAbsent(url,new NewsSources.Story(title,url,cardTime(a)));if(out.size()>=500)break;
   }
  }
  return new ArrayList<>(out.values());
 }
 static long published(Element item) {
  for(Element child:item.children()) {
   String name=child.tagName().toLowerCase(Locale.ROOT);
   if(!Arrays.asList("pubdate","published","updated","date","dc:date").contains(name))continue;
   long time=publicationTime(child.text());
   if(time>0)return time;
  }
  return 0;
 }
 private static long cardTime(Element link){
  for(Element card=link;card!=null&&card!=link.ownerDocument().body();card=card.parent()){
   if(!card.is("a,article,li,.story,.story-item,.news-item,.item-news,.box-category-item,.box-news-item,[itemtype*=NewsArticle]"))continue;
   Element time=card.selectFirst("time[datetime],[itemprop=datePublished],[data-published]");
   if(time==null)continue;
   for(String attribute:Arrays.asList("datetime","content","data-published")){
    long value=publicationTime(time.attr(attribute));if(value>0)return value;
   }
   long value=publicationTime(time.text());if(value>0)return value;
  }
  return 0;
 }
 static long publicationTime(String raw){
  String value=raw.trim();
  if(value.isEmpty())return 0;
  try{return java.time.Instant.parse(value).toEpochMilli();}catch(java.time.DateTimeException ignored){}
  try{return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();}catch(java.time.DateTimeException ignored){}
  try{return java.time.ZonedDateTime.parse(value,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();}catch(java.time.DateTimeException ignored){}
  for(String pattern:Arrays.asList("EEE, dd MMM yyyy HH:mm:ss Z","EEE, d MMM yyyy HH:mm:ss z","dd MMM yyyy HH:mm:ss Z")){
   java.text.SimpleDateFormat parser=new java.text.SimpleDateFormat(pattern,Locale.ENGLISH);parser.setLenient(false);
   java.text.ParsePosition position=new java.text.ParsePosition(0);
   Date date=parser.parse(value,position);
   if(date!=null&&position.getIndex()==value.length())return date.getTime();
  }
  if(value.matches("[0-9]{10}|[0-9]{13}"))return Long.parseLong(value)*(value.length()==10?1000:1);
  return 0;
 }
 static String fallback(String url){String u=url.split("\\?",2)[0];if(u.equals("https://vnexpress.net/rss/tin-moi-nhat.rss"))return "https://vnexpress.net/tin-tuc-24h";if(u.equals("https://nld.com.vn/rss/phap-luat.rss"))return "https://nld.com.vn/phap-luat.htm";if(u.matches("https://vtv.vn/rss/(the-thao|xa-hoi|the-gioi|truyen-hinh)\\.rss"))return u.replace("/rss/","/").replace(".rss",".htm");return "";}
 static String normalized(String s){return s.replace('\u00a0',' ').replaceAll("[ \\t]+"," ").replaceAll(" *\\n *","\n").replaceAll("\\n{3,}","\n\n").trim();}
 static boolean junkBodyNode(Element e){
  String tag=e.tagName().toLowerCase(Locale.ROOT);
  if(Arrays.asList("nav","aside","footer","form").contains(tag))return true;
  String id=(e.id()+" "+e.className()+" "+e.attr("role")).toLowerCase(Locale.ROOT);
  // Unlike navigation/listing filters, a body filter cannot treat "sidebar-1"
  // as an advert: several publishers use it as their main column.
  return id.matches(".*(?:^|[ _-])(ads?|advert[^ ]*|sponsor[^ ]*|related[^ ]*|relate-news|tin-lien-quan|comment[^ ]*|social|share|newsletter|recommend[^ ]*|pagination)(?:[ _-]|$).*");
 }
 static boolean excludedBody(Element e){
  for(Element p=e;p!=null;p=p.parent())
   if(p.hasAttr("hidden")||"true".equals(p.attr("aria-hidden"))||junkBodyNode(p))return true;
  return false;
 }
 static String text(Element root){Element e=root.clone();e.select("script,style,iframe,form,nav,header,footer,aside,button,input,select,noscript,svg").remove();for(Element child:new ArrayList<Element>(e.getAllElements()))if(child!=e&&junkBodyNode(child))child.remove();e.select("[hidden],[aria-hidden=true],.subscription,.paywall,.sharedaddy,.td-post-source-tags,.td-a-rec,.td-post-sharing,.box-related,.widget,.message-signature").remove();
  for(Element tbl:e.select("table")){boolean nested=false;for(Element par=tbl.parent();par!=null&&par!=e;par=par.parent())if("table".equalsIgnoreCase(par.tagName())){nested=true;break;}if(!nested){Element rep=new Element("p");rep.text(String.join("\n",HtmlTableFormatter.formatTable(tbl)));tbl.replaceWith(rep);}}
  e.select("br").before("\n");for(Element p:e.select("p,h2,h3,li,blockquote,figcaption"))p.after(new TextNode("\n\n"));return normalized(e.wholeText());
 }
 static String joinFragments(List<String> fragments){StringBuilder out=new StringBuilder();for(String fragment:fragments){String t=normalized(fragment);if(t.isEmpty())continue;if(out.length()>0)out.append("\n\n");out.append(t);}return out.toString();}
 static boolean enough(String t){return t.length()>=60&&t.split("\\s+").length>=8;}
 static final String LEAD=".singular-sapo,.detail-sapo,.content-detail-sapo,.article__sapo,.sapo,.article-summary,.entry-summary,.standfirst,[data-component=standfirst],[itemprop=description],p.description";
 static final String BLOCKED="[data-testid=paywall],#gateway-content,.paywall-overlay,.subscription-wall,.reg-wall,[data-component=paywall]";
 static boolean jsonBodies(Object value,List<String> out,List<String> summaries,int depth){
  if(depth>12)return false;boolean blocked=false;
  if(value instanceof JSONArray){JSONArray a=(JSONArray)value;for(int i=0;i<a.length();i++)blocked|=jsonBodies(a.opt(i),out,summaries,depth+1);}
  else if(value instanceof JSONObject){JSONObject o=(JSONObject)value;
   String b=o.optString("articleBody",""),type=o.optString("@type","");
   if(!b.isEmpty()||type.toLowerCase(Locale.ROOT).contains("article")){
    String summary=o.optString("description","");if(!summary.isEmpty())summaries.add(Jsoup.parse(summary).text());
    blocked="false".equalsIgnoreCase(o.optString("isAccessibleForFree",""));
    if(!blocked&&!b.isEmpty())out.add(normalized(Jsoup.parse(b).wholeText()));
   }
   blocked|=jsonBodies(o.opt("@graph"),out,summaries,depth+1);
   blocked|=jsonBodies(o.opt("mainEntity"),out,summaries,depth+1);
  }return blocked;
 }
 static String hostBody(String h){
  if(h.endsWith(".espn.com"))h="espn.com";
  switch(h){
   case "baomoi.com":return ".content-body,.article__body,.article-content,.body-content";
   case "bbc.com":case "bbc.co.uk":return "article [data-component=text-block],#story-body,.story-body__inner";
   case "apnews.com":return ".RichTextStoryBody,.Page-articleBody";
   case "theguardian.com":return "#maincontent [data-gu-name=body],.article-body-commercial-selector,.content__article-body";
   case "nytimes.com":return "section[name=articleBody],.StoryBodyCompanionColumn";
   case "espn.com":return ".Story__Body,.article-body";
   case "scmp.com":return ".article-body,.article__body,[data-qa=article-body]";
   case "japantimes.co.jp":return ".article-body,.article-content,#article-body";
   case "bangkokpost.com":return ".article-content,.article-body,.detail-content";
   case "reutersbest.com":return ".entry-content,.post-content";
   case "npr.org":return "#storytext,.storytext";
   case "dw.com":return ".rich-text,[class*=richText],.text";
   case "aljazeera.com":return ".wysiwyg,.article__body";
   case "euronews.com":return ".c-article-content,.c-article-content__body,[class*=ArticleContent],.article-body";
   case "abc.net.au":return "[data-component=ArticleBody],[data-component=ArticleContent],[class*=articleBody],.article-body";
   case "reuters.com":return "[data-testid=article-body],article [data-testid^=paragraph],.article-body";
   case "vnexpress.net":return "article.fck_detail,.fck_detail,[itemprop=articleBody]";
   case "baotintuc.vn":case "vnanet.vn":return ".detail-content,.detail-body,.article-content,.sample-grl,.content-detail,.cms-body";
   case "tanvanhay.vn":case "vanvn.vn":return ".tdb_single_content .tdb-block-inner,.td-post-content,.entry-content";
   case "world.kbs.co.kr":return ".comp_view_default .body_txt,.body_txt.fr-view";
   case "viendongonline.com":case "viendongdaily.com":return "#id-detail-description,#detail-news-controller";
   case "voatiengviet.com":return ".wsw,.body-content,.content-floated-wrap";
   case "rfa.org":return ".article-body,.article__body,[data-testid=article-body],.article-content";
   case "baocalitoday.com":case "tinnguoiviet.com":case "nguoi-viet.com":case "baotreonline.com":return ".td-post-content,.tdb_single_content .tdb-block-inner,.entry-content,.article-content";
   case "english.kyodonews.net":return ".article-body,.article_body,.article__body,article";
   case "sp.m.jiji.com":return ".newsArticle__body,.article-body,.news-body";
   case "ansa.it":return ".news-txt,.article-body,.article_body,article";
   case "tass.com":return ".news-text,[class*=NewsText],article";
   case "ukrinform.net":return "#news-content,.newsText,.article-body,article";
   case "english.news.cn":return "#detailContent,#detail .detail";
   case "en.antaranews.com":return ".post-content,.article-content,[itemprop=articleBody]";
   case "aa.com.tr":return ".embed-responsive.prose,.detay-icerik,.article-body,.content-detail";
   case "channelnewsasia.com":return ".content__body,.c-rte--article,.article-body";
   case "en.yna.co.kr":return "article.story-news";
   case "space.com":return "#article-body";
   case "baokhanhhoa.vn":return ".td-post-content";
   default:return NewsSources.container(h);
  }
 }
 static boolean hasBody(String t,String title,List<String> summaries){
  return ArticleBodyPolicy.hasBody(t,title,summaries);
 }
 static String prose(Element e){Element c=e.clone();c.select(LEAD+",h1,"+BLOCKED+",.article-tools,.article-tags,.tag-list,.caption,.author-info,.article-author,.article-source,.author_mail,[rel=author]").remove();return text(c);}
 static final class Unavailable extends IOException {
  final boolean mayRetry;
  Unavailable(String message,boolean mayRetry){super(message);this.mayRetry=mayRetry;}
 }
 static boolean sameCanonical(String a,String b){
  try{return NewsSources.same(a,b)&&URI.create(a).getPath().replaceAll("/+$","").equals(URI.create(b).getPath().replaceAll("/+$",""));}catch(Exception e){return false;}
 }
 static String body(Document original,String url)throws IOException{
  Document d=original.clone();String title=NewsSources.heading(original),h=NewsSources.host(url);
  if(h.equals("vnexpress.net")){Element heading=d.selectFirst("h1.title-detail");if(heading!=null)title=heading.text().trim();}
  if(title.isEmpty()){Element og=d.selectFirst("meta[property=og:title]");if(og!=null)title=og.attr("content").trim();}
  // VNA publishes complete photo galleries: the visible introduction may also
  // be the meta description. Read it and the actual captions, never image OCR.
  if(h.equals("vnanet.vn")&&!d.select(".slider-glr .caption-image-grl").isEmpty()){
   LinkedHashSet<String> captions=new LinkedHashSet<>();
   for(Element e:d.select(".sample-grl,.slider-glr .caption-image-grl")){
    if(e.hasAttr("hidden")||"true".equals(e.attr("aria-hidden")))continue;
    String t=text(e);if(!t.isEmpty())captions.add(t);
   }
   String gallery=joinFragments(new ArrayList<>(captions));
   if(enough(gallery))return joinFragments(Arrays.asList(title,"Bài ảnh — phần giới thiệu và chú thích ảnh.",gallery));
  }
  List<String> summaries=new ArrayList<>(),structured=new ArrayList<>();
  for(Element m:d.select("meta[name=description],meta[property=og:description],meta[name=twitter:description]"))summaries.add(m.attr("content"));
  boolean blocked=false;
  for(Element gate:d.select(BLOCKED)){
   boolean hidden=false;for(Element parent=gate;parent!=null;parent=parent.parent())
    if(parent.hasAttr("hidden")||"true".equals(parent.attr("aria-hidden"))||parent.attr("style").replace(" ","").toLowerCase(Locale.ROOT).contains("display:none")){hidden=true;break;}
   if(!hidden){blocked=true;break;}
  }
  for(Element script:d.select("script[type=application/ld+json]"))try{blocked|=jsonBodies(new JSONTokener(script.data()).nextValue(),structured,summaries,0);}catch(Exception ignored){}
  if(blocked)throw new Unavailable("Trang nguồn yêu cầu đăng nhập hoặc đăng ký để đọc toàn văn.",false);
  String lead="";for(Element e:d.select(LEAD))if(!excludedBody(e)){String t=e.text().trim();if(t.length()>15){summaries.add(t);if(lead.isEmpty())lead=t;}}
  String vnExpressBody="";
  if(h.equals("vnexpress.net")){
   // The publisher's main column can itself be named sidebar-1.
   ArrayList<String> fragments=new ArrayList<>();Set<String> distinct=new HashSet<>();
   for(Element e:d.select(".fck_detail")){
    boolean nested=false;for(Element parent=e.parent();parent!=null;parent=parent.parent())
     if(Arrays.asList(parent.className().split(" ")).contains("fck_detail")){nested=true;break;}
    if(!nested&&!e.hasAttr("hidden")&&!"true".equals(e.attr("aria-hidden"))){
     String t=prose(e);if(!t.isEmpty()&&distinct.add(t))fragments.add(t);
    }
   }
   vnExpressBody=joinFragments(fragments);
   if(lead.isEmpty()){Element summary=d.selectFirst("p.description");if(summary!=null){lead=summary.text();summaries.add(lead);}}
  }
  d.select("script,style,noscript,nav,footer,aside,input,button,select,textarea,iframe,[hidden],[aria-hidden=true]").remove();

  if (h.equals("english.kyodonews.net")) d.select(".paywalled-content").remove();
  String best=hasBody(vnExpressBody,title,summaries)?vnExpressBody:"";
  LinkedHashSet<String> selectors=new LinkedHashSet<>(Arrays.asList((hostBody(h)+",[itemprop=articleBody]").split(",")));
  String[] markers=NewsMarkers.BY_HOST.get(h);if(markers!=null)for(String marker:markers)selectors.add("."+marker);
  for(String selector:selectors){
   LinkedHashSet<Element> selected=new LinkedHashSet<>(d.select(selector.trim()));
   List<String> fragments=new ArrayList<>();Set<String> seen=new HashSet<>();
   for(Element e:selected){
    boolean nested=false;for(Element parent=e.parent();parent!=null;parent=parent.parent())if(selected.contains(parent)){nested=true;break;}
    if(nested||e.tagName().equals("meta")||excludedBody(e))continue;
    String t=prose(e);if(!t.isEmpty()&&seen.add(t))fragments.add(t);
   }
   String t=joinFragments(fragments);
   boolean completeShort=h.equals("tanvanhay.vn")&&!t.isEmpty()&&!ArticleBodyPolicy.key(t).equals(ArticleBodyPolicy.key(title))&&selected.stream().anyMatch(e->e.selectFirst("p")!=null&&e.selectFirst(".more-link,.entry-summary,.read-more")==null&&(e.hasClass("td-post-content")||e.hasClass("entry-content")));
   if((hasBody(t,title,summaries)||completeShort)&&t.length()>best.length())best=t;
  }
  // Match publisher marker substrings and combine disjoint sections in document order.
  if(markers!=null){
   Element scope=d.selectFirst("article h1,main h1");
   while(scope!=null&&!Arrays.asList("article","main").contains(scope.tagName()))scope=scope.parent();
   if(scope==null)scope=d.selectFirst("article,main,[role=main]");
   if(scope==null)scope=d;
   LinkedHashSet<Element> marked=new LinkedHashSet<>();
   for(Element e:scope.getAllElements()){
    String attr=(e.id()+" "+e.className()).toLowerCase(Locale.ROOT);
    for(String marker:markers)if(attr.contains(marker.toLowerCase(Locale.ROOT))){marked.add(e);break;}
    if(marked.size()>=200)break;
   }
   ArrayList<String> combined=new ArrayList<>();Set<String> seen=new HashSet<>();
   for(Element e:marked){
    boolean nested=false;for(Element parent=e.parent();parent!=null;parent=parent.parent())if(marked.contains(parent)){nested=true;break;}
    if(!nested&&!excludedBody(e)){String t=prose(e);if(!t.isEmpty()&&seen.add(t))combined.add(t);}
   }
   String t=joinFragments(combined);
   if(hasBody(t,title,summaries)&&t.length()>best.length()&&(best.isEmpty()||ArticleBodyPolicy.key(t).contains(ArticleBodyPolicy.key(best))))best=t;
  }
  for(String t:structured)if(hasBody(t,title,summaries)&&t.length()>best.length())best=t;
  for(Element e:d.select("article,main,[role=main]"))if(e.selectFirst("h1")!=null||(!title.isEmpty()&&e.tagName().equals("article")&&d.select("article").size()==1)){
   Element c=e.clone();c.select(LEAD+",header,footer,aside,nav,.article-list,.news-list,.more-stories,.most-read,.read-next").remove();
   if(e.tagName().equals("article")||c.selectFirst("article h1")==null)c.select("article").remove();
   int paragraphs=0;for(Element para:c.select("p"))if(para.text().trim().length()>=28&&!excludedBody(para))paragraphs++;
   String t=prose(c);
   if(paragraphs>=2&&hasBody(t,title,summaries)&&t.length()>best.length()
     &&(best.isEmpty()||ArticleBodyPolicy.key(t).contains(ArticleBodyPolicy.key(best))))best=t;
  }
  if(best.isEmpty())throw new Unavailable("Chưa lấy được toàn văn; trang có thể chỉ trả về tóm tắt.",true);
  List<String> parts=new ArrayList<>();if(!title.isEmpty()&&!best.startsWith(title))parts.add(title);
  if(!lead.isEmpty()&&!best.contains(lead))parts.add(lead);
  parts.add(best);return joinFragments(parts);
 }
 static String nextPage(Document doc,String url){Element a=doc.selectFirst("link[rel=next][href],a[rel=next][href]");if(a==null)return "";String next=NewsSources.cleanUrl(url,a.attr("href"));try{URI b=URI.create(url),n=URI.create(next);boolean query=b.getPath().equals(n.getPath())&&String.valueOf(n.getQuery()).matches(".*(?:^|&)(?:page|p|trang)=\\d+(?:&.*)?");boolean path=!b.getPath().equals(n.getPath())&&b.getPath().replaceAll("/(?:page/)?\\d+/?$","").replaceAll("/+$","").equals(n.getPath().replaceAll("/(?:page/)?\\d+/?$","").replaceAll("/+$",""));return NewsSources.same(url,next)&&!url.equals(next)&&(query||path)?next:"";}catch(Exception e){return "";}}
}
