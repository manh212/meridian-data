package com.audiobook.blind;
import java.util.*;
/** Catalog transferred from the user's Radio Khiem Thi 5.25 source; paths, not just hosts, identify sources. */
public final class NewsCatalog {
 public static final class Source {
  public final String name,url,feed; public final boolean html; public final List<NewsSources.Category> categories;
  Source(String n,String u,String f,boolean h,NewsSources.Category... c){name=n;url=u;feed=f;html=h;categories=Collections.unmodifiableList(Arrays.asList(c));}
 }
 private static NewsSources.Category c(String n,String u){return new NewsSources.Category(n,u);}
 public static final List<Source> BASE=Collections.unmodifiableList(Arrays.asList(
 new Source("VnExpress","https://vnexpress.net/","https://vnexpress.net/rss/tin-moi-nhat.rss",false,c("Tin mới nhất","https://vnexpress.net/rss/tin-moi-nhat.rss"),c("Thời sự","https://vnexpress.net/rss/thoi-su.rss"),c("Thế giới","https://vnexpress.net/rss/the-gioi.rss"),c("Kinh doanh","https://vnexpress.net/rss/kinh-doanh.rss"),c("Thể thao","https://vnexpress.net/rss/the-thao.rss"),c("Sức khỏe","https://vnexpress.net/rss/suc-khoe.rss"),c("Giải trí","https://vnexpress.net/rss/giai-tri.rss"),c("Công nghệ","https://vnexpress.net/rss/cong-nghe.rss")),
 new Source("Dân trí","https://dantri.com.vn/","https://dantri.com.vn/rss/home.rss",false,c("Trang chủ","https://dantri.com.vn/rss/home.rss"),c("Thời sự","https://dantri.com.vn/rss/thoi-su.rss"),c("Thế giới","https://dantri.com.vn/rss/the-gioi.rss"),c("Kinh doanh","https://dantri.com.vn/rss/kinh-doanh.rss"),c("Thể thao","https://dantri.com.vn/rss/the-thao.rss"),c("Giáo dục","https://dantri.com.vn/rss/giao-duc.rss"),c("Sức khỏe","https://dantri.com.vn/rss/suc-khoe.rss"),c("Công nghệ","https://dantri.com.vn/rss/cong-nghe.rss")),
 new Source("Tuổi Trẻ Online","https://tuoitre.vn/","https://tuoitre.vn/rss/tin-moi-nhat.rss",false,c("Tin mới nhất","https://tuoitre.vn/rss/tin-moi-nhat.rss"),c("Thời sự","https://tuoitre.vn/rss/thoi-su.rss"),c("Thế giới","https://tuoitre.vn/rss/the-gioi.rss"),c("Kinh doanh","https://tuoitre.vn/rss/kinh-doanh.rss"),c("Công nghệ","https://tuoitre.vn/rss/cong-nghe.rss"),c("Thể thao","https://tuoitre.vn/rss/the-thao.rss"),c("Giáo dục","https://tuoitre.vn/rss/giao-duc.rss"),c("Sức khỏe","https://tuoitre.vn/rss/suc-khoe.rss")),
 new Source("Báo Tin tức","https://baotintuc.vn/","https://baotintuc.vn/rss/home.rss",false,c("Tin mới nhất","https://baotintuc.vn/rss/home.rss"),c("Thời sự","https://baotintuc.vn/rss/chinh-tri-321.rss"),c("Kinh tế","https://baotintuc.vn/rss/kinh-te-128.rss"),c("Thế giới","https://baotintuc.vn/rss/the-gioi-130.rss"),c("Văn hóa","https://baotintuc.vn/rss/van-hoa-158.rss"),c("Thể thao","https://baotintuc.vn/rss/the-thao-273.rss")),
 new Source("Thanh Niên","https://thanhnien.vn/","https://thanhnien.vn/rss/home.rss",false,c("Trang chủ","https://thanhnien.vn/rss/home.rss"),c("Thời sự","https://thanhnien.vn/rss/thoi-su.rss"),c("Thế giới","https://thanhnien.vn/rss/the-gioi.rss"),c("Chuyện lạ","https://thanhnien.vn/rss/the-gioi/chuyen-la.rss"),c("Kinh tế","https://thanhnien.vn/rss/kinh-te.rss"),c("Sức khỏe","https://thanhnien.vn/rss/suc-khoe.rss"),c("Công nghệ","https://thanhnien.vn/rss/cong-nghe.rss"),c("Thể thao","https://thanhnien.vn/rss/the-thao.rss"),c("Bóng đá Việt Nam","https://thanhnien.vn/rss/the-thao/bong-da-viet-nam.rss"),c("Bóng đá Quốc tế","https://thanhnien.vn/rss/the-thao/bong-da-quoc-te.rss"),c("Giải trí","https://thanhnien.vn/rss/giai-tri.rss"),c("Podcast","https://thanhnien.vn/rss/podcast.rss")),
 new Source("Báo Mới","https://baomoi.com/","https://baomoi.com/",true,c("Nóng","https://baomoi.com/"),c("Mới","https://baomoi.com/tin-moi.epi"),c("Thời sự","https://baomoi.com/thoi-su.epi"),c("Thế giới","https://baomoi.com/the-gioi.epi"),c("Kinh tế","https://baomoi.com/kinh-te.epi"),c("Pháp luật","https://baomoi.com/phap-luat.epi"),c("Đời sống","https://baomoi.com/doi-song.epi"),c("Văn hóa","https://baomoi.com/van-hoa.epi"),c("Giải trí","https://baomoi.com/giai-tri.epi"),c("Du lịch","https://baomoi.com/du-lich.epi"),c("Thể thao","https://baomoi.com/the-thao.epi"),c("Bóng đá","https://baomoi.com/bong-da.epi"),c("Bóng đá Việt Nam","https://baomoi.com/bong-da-viet-nam.epi"),c("Bóng đá Quốc tế","https://baomoi.com/bong-da-quoc-te.epi"),c("ASEAN Cup 2026","https://baomoi.com/asean-cup-2026-top1556.epi"),c("Bão số 4","https://baomoi.com/bao-so-4-top457.epi"),c("Trí tuệ nhân tạo","https://baomoi.com/ai-tri-tue-nhan-tao-top1324.epi"),c("Mỹ - Iran","https://baomoi.com/my-iran-top1541.epi"),c("Khám phá Việt Nam","https://baomoi.com/kham-pha-viet-nam-top335.epi"),c("Khám phá thế giới","https://baomoi.com/kham-pha-the-gioi-top363.epi"),c("Chuyển động kinh doanh","https://baomoi.com/chuyen-dong-kinh-doanh-top1490.epi"),c("Lifestyle","https://baomoi.com/lifestyle-top1540.epi"),c("Góc công nghệ","https://baomoi.com/goc-cong-nghe-top1537.epi"),c("Tiêu điểm xe","https://baomoi.com/tieu-diem-xe-top1535.epi"),c("Video","https://baomoi.com/tin-video.epi"),c("Video nóng 24H","https://baomoi.com/video-nong-24h-top1498.epi")),
 new Source("Al Jazeera (English)","https://www.aljazeera.com/","https://www.aljazeera.com/news/",true,c("Tin mới","https://www.aljazeera.com/news/")),
 new Source("DW – Deutsche Welle (English)","https://www.dw.com/en/top-stories/s-9097","https://www.dw.com/en/top-stories/s-9097",true,c("Tin mới","https://www.dw.com/en/top-stories/s-9097")),
 new Source("Euronews (English)","https://www.euronews.com/","https://www.euronews.com/news/international",true,c("Thế giới","https://www.euronews.com/news/international")),
 new Source("NPR – National Public Radio (English)","https://www.npr.org/","https://www.npr.org/sections/news/",true,c("Tin mới","https://www.npr.org/sections/news/")),
 new Source("ABC News Australia (English)","https://www.abc.net.au/","https://www.abc.net.au/news/justin",true,c("Tin mới","https://www.abc.net.au/news/justin")),
 new Source("Tản Văn Hay","https://tanvanhay.vn/","https://tanvanhay.vn/",true,c("Tác phẩm mới","https://tanvanhay.vn/"),c("Đất hóa tâm hồn","https://tanvanhay.vn/dat-hoa-tam-hon/"),c("Trong mắt tôi","https://tanvanhay.vn/trong-mat-toi/"),c("Thương nhớ ngày xưa","https://tanvanhay.vn/thuong-nho-ngay-xua/"),c("Khi con tim lý sự","https://tanvanhay.vn/khi-con-tim-ly-su/")),
 new Source("Hội Nhà văn Việt Nam - Văn VN","https://vanvn.vn/","https://vanvn.vn/tac-pham-moi/ky-tan-van/",true,c("Ký và tản văn","https://vanvn.vn/tac-pham-moi/ky-tan-van/"),c("Thơ","https://vanvn.vn/tac-pham-moi/tho/"))));
 public static final List<Source> ALL=NewsPriority.order(NewsReferenceCatalog.augment(FootballNewsCatalog.augment(RadioNewsCatalog.augment(BASE))));
 static boolean foreign(String url){String h=NewsSources.host(url);return NewsReferenceCatalog.group(url)==NewsTopics.Group.WORLD||Arrays.asList("aljazeera.com","dw.com","euronews.com","npr.org","abc.net.au").contains(h)||RadioNewsCatalog.foreign(url)||FootballNewsCatalog.foreign(url);}
 static boolean bbcVietnamese(String url) {
  String host=NewsSources.host(url);
  if (!Arrays.asList("bbc.com", "bbc.co.uk", "feeds.bbci.co.uk").contains(host)) return false;
  try { return java.net.URI.create(url).getPath().matches("/vietnamese(?:/.*)?"); }
  catch (IllegalArgumentException invalid) { return false; }
 }
 static boolean removed(String url){if(bbcVietnamese(url))return false;String h=NewsSources.host(url);return Arrays.asList("bbc.com","bbc.co.uk","feeds.bbci.co.uk","apnews.com","reutersbest.com","vnanet.vn","scmp.com","japantimes.co.jp","espn.com","theguardian.com","bangkokpost.com","nytimes.com").contains(h);}
 static String key(String u){return u.replaceAll("/+$", "");}
 public static Source find(String u){for(Source s:ALL)if(key(s.url).equals(key(u)))return s;return null;}
 static boolean publisherWithoutCatalog(String base, String target) {
  String from=RadioNewsCatalog.canonicalHost(base),to=RadioNewsCatalog.canonicalHost(target);
  return !from.isEmpty() && (to.equals(from) || to.endsWith("."+from));
 }
 static boolean publisher(String base,String target){
  String a=NewsSources.host(base),b=NewsSources.host(target);
  if(a.isEmpty()||b.isEmpty())return false;
  if(bbcVietnamese(base))return bbcVietnamese(target);
  if(a.equals(b)||b.endsWith("."+a)||RadioNewsCatalog.canonicalHost(base).equals(RadioNewsCatalog.canonicalHost(target)))return true;
  if(a.equals("vnanet.vn")&&NewsReader.vnaTracking(base)
    &&Arrays.asList("vietnamlawmagazine.vn","vietnamnews.vn","vietnamplus.vn","en.vietnamplus.vn","baotintuc.vn").contains(b))return true;
  if(b.equals("tuoitre.vn"))try{String path=java.net.URI.create(target).getPath();if(a.equals("nld.com.vn")&&(path.startsWith("/nld/")||path.equals("/tto-nld.htm")))return true;if(a.equals("phunuonline.com.vn")&&(path.startsWith("/phunuonline/")||path.equals("/tto-phunuonline.htm")))return true;}catch(Exception ignored){}
  if((a.equals("feeds.bbci.co.uk")||a.equals("bbc.com")||a.equals("bbc.co.uk"))&&(b.equals("bbc.com")||b.equals("bbc.co.uk")))return true;
  if((a.equals("cand.vn")||a.equals("cand.com.vn"))&&(b.equals("cand.vn")||b.equals("cand.com.vn")))return true;
  for(Source s:ALL)for(NewsSources.Category c:s.categories)if(key(c.url).equals(key(base))){String h=NewsSources.host(s.url);if(b.equals(h)||b.endsWith("."+h))return true;}
  return false;
 }
 private NewsCatalog(){}
}
