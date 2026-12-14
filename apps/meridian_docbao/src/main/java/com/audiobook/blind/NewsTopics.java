package com.audiobook.blind;

import java.text.Normalizer;
import java.util.Locale;

final class NewsTopics {
    enum Group { DOMESTIC, WORLD, SPORTS, CUSTOM, OVERSEAS }

    static String normal(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)
            .replaceAll("\\p{M}","").replace('đ','d').replaceAll("[^a-z0-9 ]"," ").replaceAll("\\s+"," ").trim();
    }

    enum Topic {
        LATEST("Tin mới",""),
        VIETNAM("Tin Việt Nam","thoi su|chinh tri|xa hoi|trong nuoc|viet nam|tin viet nam"),
        WORLD("Tin quốc tế","the gioi|quoc te|world|international"),
        SPORTS("Thể thao","the thao|bong da|sports?|football|soccer"),
        BUSINESS("Kinh tế","kinh te|kinh doanh|tai chinh|business|economy"),
        HEALTH("Sức khỏe","suc khoe|y te|health"),
        TECHNOLOGY("Công nghệ","cong nghe|khoa hoc|tech|science|technology"),
        CULTURE("Văn hóa và giải trí","van hoa|giai tri|culture|entertainment"),
        EDUCATION("Giáo dục","giao duc|education"),
        LAW("Pháp luật","phap luat|phap dinh|law|crime"),
        DOMESTIC_OPINION("Bình luận trong nước","binh luan|goc nhin|y kien|quan diem"),
        WORLD_OPINION("Bình luận quốc tế","binh luan|goc nhin|y kien|quan diem|opinion|analysis|editorial");

        final String label;
        final java.util.regex.Pattern names;
        Topic(String label,String regex){
            this.label=label;names=java.util.regex.Pattern.compile("(?:^| )(?:"+regex+")(?:$| )");
        }

        String feed(NewsCatalog.Source source){
            if(this==LATEST){
                if(NewsSources.host(source.url).equals("baomoi.com"))return "https://baomoi.com/tin-moi.epi";
                return source.feed;
            }
            if(this==DOMESTIC_OPINION&&NewsCatalog.foreign(source.url))return "";
            if(this==VIETNAM&&NewsCatalog.foreign(source.url))return "";
            if(this==WORLD_OPINION&&!NewsCatalog.foreign(source.url))return "";
            for(NewsSources.Category category:source.categories){
                if(names.matcher(normal(category.name)).find())return category.url;
            }
            if(this==WORLD&&NewsCatalog.foreign(source.url))return source.feed;
            return "";
        }
    }
}
