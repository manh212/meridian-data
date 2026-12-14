package com.audiobook.blind;
import java.util.*;
/** Reader convenience order, not a measured readership league table. */
final class NewsPriority {
 static final List<String> FIRST=Arrays.asList("vnexpress.net","dantri.com.vn","tuoitre.vn","thanhnien.vn","vietnamnet.vn","baomoi.com","nld.com.vn","plo.vn","tienphong.vn","vov.vn","laodong.vn","nhandan.vn","baotintuc.vn","vietnamplus.vn");
 static int rank(NewsCatalog.Source s){String host=RadioNewsCatalog.canonicalHost(s.url);int index=FIRST.indexOf(host);if(index>=0)return index;boolean foreign=NewsCatalog.foreign(s.url)||s.name.contains("English")||host.equals("vietnamnews.vn");return foreign?200:100;}
 static List<NewsCatalog.Source> order(List<NewsCatalog.Source> items){List<NewsCatalog.Source> sorted=new ArrayList<>(items);sorted.sort(Comparator.comparingInt(NewsPriority::rank));return Collections.unmodifiableList(sorted);}
}
