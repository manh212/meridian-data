package com.audiobook.blind;
import java.util.*;
/** Source URLs from the user-supplied Football 2.11 project, checked 2026-11-13. */
final class FootballNewsCatalog {
 static final List<NewsCatalog.Source> VERIFIED=Collections.unmodifiableList(Arrays.asList(
 new NewsCatalog.Source("Bóng Đá Plus","https://bongdaplus.vn/","https://bongdaplus.vn/",true,new NewsSources.Category("Bóng đá","https://bongdaplus.vn/")),
 new NewsCatalog.Source("Bongda.com.vn","https://bongda.com.vn/","https://bongda.com.vn/feed.rss",false,new NewsSources.Category("Bóng đá","https://bongda.com.vn/feed.rss")),
 new NewsCatalog.Source("Dân Trí","https://dantri.com.vn/","https://dantri.com.vn/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://dantri.com.vn/rss/the-thao.rss")),
 new NewsCatalog.Source("Tuổi Trẻ","https://tuoitre.vn/","https://tuoitre.vn/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://tuoitre.vn/rss/the-thao.rss")),
 new NewsCatalog.Source("Thanh Niên","https://thanhnien.vn/","https://thanhnien.vn/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://thanhnien.vn/rss/the-thao.rss")),
 new NewsCatalog.Source("VietnamNet","https://vietnamnet.vn/","https://vietnamnet.vn/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://vietnamnet.vn/rss/the-thao.rss")),
 new NewsCatalog.Source("VnExpress","https://vnexpress.net/","https://vnexpress.net/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://vnexpress.net/rss/the-thao.rss")),
 new NewsCatalog.Source("Nhân Dân","https://nhandan.vn/","https://nhandan.vn/rss/the-thao-128.rss",false,new NewsSources.Category("Thể thao","https://nhandan.vn/rss/the-thao-128.rss")),
 new NewsCatalog.Source("VOV","https://vov.vn/","https://vov.vn/rss/the-thao.rss",false,new NewsSources.Category("Thể thao","https://vov.vn/rss/the-thao.rss")),
 new NewsCatalog.Source("VietnamPlus","https://vietnamplus.vn/","https://www.vietnamplus.vn/rss/the-thao-9.rss",false,new NewsSources.Category("Thể thao","https://www.vietnamplus.vn/rss/the-thao-9.rss")),
 new NewsCatalog.Source("Sky Sports (English)","https://skysports.com/","https://www.skysports.com/rss/12040",false,new NewsSources.Category("Thể thao","https://www.skysports.com/rss/12040")),
 new NewsCatalog.Source("CBS Sports (English)","https://cbssports.com/","https://www.cbssports.com/rss/headlines/soccer/",false,new NewsSources.Category("Thể thao","https://www.cbssports.com/rss/headlines/soccer/")),
 new NewsCatalog.Source("FOX Sports (English)","https://foxsports.com/","https://www.foxsports.com/soccer",true,new NewsSources.Category("Thể thao","https://www.foxsports.com/soccer")),
 new NewsCatalog.Source("Sporting News (English)","https://sportingnews.com/","https://www.sportingnews.com/us/soccer",true,new NewsSources.Category("Thể thao","https://www.sportingnews.com/us/soccer")),
 new NewsCatalog.Source("The Independent (English)","https://independent.co.uk/","https://www.independent.co.uk/sport/football/rss",false,new NewsSources.Category("Bóng đá","https://www.independent.co.uk/sport/football/rss")),
 new NewsCatalog.Source("Bóng đá 24h","https://bongda24h.vn/","https://bongda24h.vn/nhan-dinh-bong-da-c344-p1.html",true,new NewsSources.Category("Nhận định bóng đá","https://bongda24h.vn/nhan-dinh-bong-da-c344-p1.html"))
 ));
 static List<NewsCatalog.Source> augment(List<NewsCatalog.Source> base){List<NewsCatalog.Source> out=new ArrayList<>(base);for(NewsCatalog.Source source:VERIFIED){int found=-1;for(int i=0;i<out.size();i++)if(RadioNewsCatalog.canonicalHost(out.get(i).url).equals(RadioNewsCatalog.canonicalHost(source.url))){found=i;break;}if(found<0){out.add(source);RadioNewsCatalog.ADDED_HOSTS.add(RadioNewsCatalog.canonicalHost(source.url));}else{NewsCatalog.Source old=out.get(found);LinkedHashMap<String,NewsSources.Category> categories=new LinkedHashMap<>();for(NewsSources.Category c:old.categories)categories.put(c.url,c);for(NewsSources.Category c:source.categories){boolean named=false;for(NewsSources.Category oldCategory:categories.values())if(oldCategory.name.trim().equalsIgnoreCase(c.name.trim()))named=true;if(!named)categories.putIfAbsent(c.url,c);}out.set(found,new NewsCatalog.Source(old.name,old.url,old.feed,old.html,categories.values().toArray(new NewsSources.Category[0])));}}return Collections.unmodifiableList(out);}
 static boolean article(String url){return !NewsSources.host(url).equals("bongda24h.vn")||!url.matches(".*-c[0-9]+(?:-p[0-9]+)?\\.html(?:\\?.*)?$");}
 static boolean foreign(String u){return Arrays.asList("cbssports.com","independent.co.uk").contains(NewsSources.host(u));}
}
