package com.audiobook.blind;
import java.util.*;
final class NewsMarkers {
 static final Map<String,String[]> BY_HOST=new HashMap<>();
 static {
  BY_HOST.put("apnews.com",new String[]{"RichTextStoryBody","Page-articleBody","ArticlePage-articleBody"});
  BY_HOST.put("reutersbest.com",new String[]{"entry-content","post-content","article-content"});
  BY_HOST.put("vietcetera.com",new String[]{"styles_articleDetailContent","article-content-detail"});
  BY_HOST.put("nasa.gov",new String[]{"entry-content","usa-article-content"});
  BY_HOST.put("news.un.org",new String[]{"block-views-block-content-fields-block-body"});
  BY_HOST.put("baomoi.com",new String[]{"content-body"});
  BY_HOST.put("vnexpress.net",new String[]{"fck_detail","article-body","article__body","content_detail"});
  BY_HOST.put("dantri.com.vn",new String[]{"singular-content","dt-news__content","article-body","article-content"});
  BY_HOST.put("tuoitre.vn",new String[]{"detail-content","detail__content","article-content","content-detail"});
  BY_HOST.put("baotintuc.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("thanhnien.vn",new String[]{"detail-content","detail__content","article-content"});
  BY_HOST.put("vtv.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("phunuonline.com.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("suckhoedoisong.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("baoxaydung.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("nld.com.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("tienphong.vn",new String[]{"article-body","article-content","content-detail"});
  BY_HOST.put("vietnamnet.vn",new String[]{"maincontent","content-detail","article-content","article-body"});
  BY_HOST.put("znews.vn",new String[]{"the-article-body","article-body","detail-content"});
  BY_HOST.put("zingnews.vn",new String[]{"the-article-body","article-body","detail-content"});
  BY_HOST.put("sggp.org.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("vov.vn",new String[]{"article-content","content-detail","article-body"});
  BY_HOST.put("vietnamplus.vn",new String[]{"article-content","detail-content","content-detail"});
  BY_HOST.put("nhandan.vn",new String[]{"article__body","cms-body","singular-content","article-body","detail-content"});
  BY_HOST.put("qdnd.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("cand.com.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("baovephapluat.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("baochinhphu.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("vnanet.vn",new String[]{"sample-grl","detail-content","article-content","content-detail"});
  BY_HOST.put("voz.vn",new String[]{"message-body","message-inner","bbWrapper","message-userContent"});
  BY_HOST.put("tanvanhay.vn",new String[]{"entry-content","post-content","td-post-content","article-content"});
  BY_HOST.put("nguoihanoi.vn",new String[]{"detail-content","article-content","news-detail","content-detail"});
  BY_HOST.put("vanhoctre.com",new String[]{"td-post-content","entry-content","post-content","article-content"});
  BY_HOST.put("vietnamlawmagazine.vn",new String[]{"article__body","article-body","article-content"});
  BY_HOST.put("vietnamnews.vn",new String[]{"detail__content","abody","article-body","article-content","content-detail"});
  BY_HOST.put("en.vneconomy.vn",new String[]{"detail-content","article-content","content-detail"});
  BY_HOST.put("vtcnews.vn",new String[]{"edittor-content"});
  BY_HOST.put("foxsports.com",new String[]{"article-content-body","story-body"});
  BY_HOST.put("euronews.com",new String[]{"c-article-content","article-body"});
  BY_HOST.put("abc.net.au",new String[]{"article-body","ArticleBody"});
  BY_HOST.put("npr.org",new String[]{"storytext","article-body","article-content"});
  BY_HOST.put("bbc.com",new String[]{"ssrcss-uf6aof","article-body","story-body"});
  BY_HOST.put("bbc.co.uk",new String[]{"ssrcss-uf6aof","article-body","story-body"});
  BY_HOST.put("theguardian.com",new String[]{"article-body-commercial-selector","article-body","content__article-body"});
  BY_HOST.put("france24.com",new String[]{"t-content","article-body","content-detail"});
  BY_HOST.put("dw.com",new String[]{"rich-text","article-body","content-detail"});
  BY_HOST.put("aljazeera.com",new String[]{"wysiwyg","article-body","article-content"});
  BY_HOST.put("nytimes.com",new String[]{"meteredContent","article-body","story-content"});
 }
 static String[] forHost(String h){String[] v=BY_HOST.get(h);return v!=null?v:new String[]{"article-body","article-content","content-body","detail-content","content-detail","maincontent","story-body","entry-content"};}
}
