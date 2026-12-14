package com.audiobook.blind;

/**
 * Danh mục báo theo quốc gia và trang thể thao quốc tế (bản 2.8).
 * Mỗi nước có trang thông tin đại diện (hãng thông tấn, báo nhà nước, trang chính phủ) kèm đầy đủ chuyên mục;
 * thêm 10 trang thể thao – bóng đá lớn nhất thế giới. Toàn bộ là RSS/Atom công khai, đọc được từ Việt Nam.
 */
final class TheGioiCatalog {
    private TheGioiCatalog() {}

    static void register() {
        // Đông Nam Á
        add("Đông Nam Á","Lào · Laotian Times","https://laotiantimes.com/","Tin mới nhất","https://laotiantimes.com/feed/","Kinh tế","https://laotiantimes.com/category/business/feed/");
        add("Đông Nam Á","Campuchia · Koh Santepheap","https://www.kohsantepheapdaily.com.kh/","Tin mới nhất","https://www.kohsantepheapdaily.com.kh/feed/");
        add("Đông Nam Á","Campuchia · Khmer Times","https://www.khmertimeskh.com/","Tin mới nhất","https://www.khmertimeskh.com/feed/");
        add("Đông Nam Á","Myanmar · Global New Light","https://www.gnlm.com.mm/","Tin mới nhất","https://www.gnlm.com.mm/feed/","Kinh tế","https://www.gnlm.com.mm/category/business/feed/","Thế giới","https://www.gnlm.com.mm/category/world/feed/");
        add("Đông Nam Á","Malaysia · Free Malaysia Today","https://www.freemalaysiatoday.com/","Tin mới nhất","https://www.freemalaysiatoday.com/feed/","Malaysia","https://www.freemalaysiatoday.com/category/nation/feed/","Thế giới","https://www.freemalaysiatoday.com/category/world/feed/","Kinh tế","https://www.freemalaysiatoday.com/category/business/feed/");
        add("Đông Nam Á","Singapore · The Business Times","https://www.businesstimes.com.sg/","Tin mới nhất","https://www.businesstimes.com.sg/rss/top-stories");
        add("Đông Nam Á","Indonesia · Antara (tiếng Indonesia)","https://www.antaranews.com/","Tin mới nhất","https://www.antaranews.com/rss/terkini.xml");
        add("Đông Nam Á","Philippines · Rappler","https://www.rappler.com/","Tin mới nhất","https://www.rappler.com/feed/");
        add("Đông Nam Á","Philippines · Philstar","https://www.philstar.com/","Tin mới nhất","https://www.philstar.com/rss/headlines","Quốc gia","https://www.philstar.com/rss/nation","Thế giới","https://www.philstar.com/rss/world","Kinh doanh","https://www.philstar.com/rss/business","Thể thao","https://www.philstar.com/rss/sports");
        add("Đông Nam Á","Brunei · The Scoop","https://thescoop.co/","Tin mới nhất","https://thescoop.co/feed/");
        add("Đông Nam Á","Timor-Leste · Tatoli","https://tatoli.tl/","Tin mới nhất","https://tatoli.tl/feed/");

        // Đông Á
        add("Đông Á","Nhật Bản · Mainichi Shimbun","https://mainichi.jp/","Tin mới nhất","https://mainichi.jp/rss/etc/mainichi-flash.rss","Thể thao","https://mainichi.jp/rss/etc/mainichi-sports.rss");
        add("Đông Á","Hồng Kông · Thông cáo chính phủ","https://www.info.gov.hk/gia/general/today.htm","Tin mới nhất","https://www.info.gov.hk/gia/rss/general_en.xml");
        add("Đông Á","Đài Loan · Taipei Times","https://www.taipeitimes.com/","Tin mới nhất","https://www.taipeitimes.com/xml/index.rss");

        // Bắc Mỹ
        add("Bắc Mỹ","Canada · Global News","https://globalnews.ca/","Tin mới nhất","https://globalnews.ca/feed/","Thế giới","https://globalnews.ca/category/world/feed/","Kinh tế","https://globalnews.ca/category/money/feed/");
        add("Bắc Mỹ","Mexico · Mexico News Daily","https://mexiconewsdaily.com/","Tin mới nhất","https://mexiconewsdaily.com/feed/");
        add("Bắc Mỹ","Mỹ · NPR","https://www.npr.org/","Tin mới nhất","https://feeds.npr.org/1001/rss.xml","Thế giới","https://feeds.npr.org/1004/rss.xml","Kinh doanh","https://feeds.npr.org/1006/rss.xml","Công nghệ","https://feeds.npr.org/1019/rss.xml","Sức khỏe","https://feeds.npr.org/1128/rss.xml","Thể thao","https://feeds.npr.org/1055/rss.xml");
        add("Bắc Mỹ","Mỹ · Politico","https://www.politico.com/","Tin mới nhất","https://rss.politico.com/politics-news.xml","Quốc hội","https://rss.politico.com/congress.xml","Quốc phòng","https://rss.politico.com/defense.xml","Năng lượng","https://rss.politico.com/energy.xml","Y tế","https://rss.politico.com/healthcare.xml","Công nghệ","https://rss.politico.com/technology.xml");

        // Mỹ Latinh
        add("Mỹ Latinh","Brazil · Agência Brasil","https://agenciabrasil.ebc.com.br/","Tin mới nhất","https://agenciabrasil.ebc.com.br/rss/ultimasnoticias/feed.xml","Chính trị","https://agenciabrasil.ebc.com.br/rss/politica/feed.xml","Kinh tế","https://agenciabrasil.ebc.com.br/rss/economia/feed.xml","Thế giới","https://agenciabrasil.ebc.com.br/rss/internacional/feed.xml","Sức khỏe","https://agenciabrasil.ebc.com.br/rss/saude/feed.xml","Thể thao","https://agenciabrasil.ebc.com.br/rss/esportes/feed.xml");
        add("Mỹ Latinh","Brazil · G1","https://g1.globo.com/","Tin mới nhất","https://g1.globo.com/rss/g1/","Chính trị","https://g1.globo.com/rss/g1/politica/","Kinh tế","https://g1.globo.com/rss/g1/economia/","Thế giới","https://g1.globo.com/rss/g1/mundo/");
        add("Mỹ Latinh","Brazil · Folha de S.Paulo","https://www.folha.uol.com.br/","Tin mới nhất","https://feeds.folha.uol.com.br/emcimadahora/rss091.xml","Thế giới","https://feeds.folha.uol.com.br/mundo/rss091.xml","Kinh tế","https://feeds.folha.uol.com.br/mercado/rss091.xml");
        add("Mỹ Latinh","Cuba · Radio HC","https://www.radiohc.cu/","Tin mới nhất","https://www.radiohc.cu/rss");
        add("Mỹ Latinh","Cuba · OnCuba News","https://oncubanews.com/","Tin mới nhất","https://oncubanews.com/feed/");

        // Trung Đông
        add("Trung Đông","Israel · The Jerusalem Post","https://www.jpost.com/","Tin mới nhất","https://www.jpost.com/rss/rssfeedsfrontpage.aspx","Israel","https://www.jpost.com/rss/rssfeedsisraelnews.aspx","Trung Đông","https://www.jpost.com/rss/rssfeedsmiddleeastnews.aspx");
        add("Trung Đông","Qatar · Al Jazeera (English)","https://www.aljazeera.com/","Tin mới nhất","https://www.aljazeera.com/xml/rss/all.xml");
        add("Trung Đông","Qatar · Doha News","https://dohanews.co/","Tin mới nhất","https://dohanews.co/feed/");
        add("Trung Đông","Ả Rập Xê Út · Arab News","https://www.arabnews.com/","Tin mới nhất","https://www.arabnews.com/rss.xml");
        add("Trung Đông","UAE · The National","https://www.thenationalnews.com/","Tin mới nhất","https://www.thenationalnews.com/arc/outboundfeeds/rss/?outputType=xml");
        add("Trung Đông","Yemen · Almashhad Al-Yemeni","https://www.almashhad-alyemeni.com/","Tin mới nhất","https://www.almashhad-alyemeni.com/feed/");
        add("Trung Đông","Iran · Mehr News (English)","https://en.mehrnews.com/","Tin mới nhất","https://en.mehrnews.com/rss");

        // Châu Âu
        add("Châu Âu","Hà Lan · NOS","https://nos.nl/","Tin mới nhất","https://feeds.nos.nl/nosnieuwsalgemeen","Trong nước","https://feeds.nos.nl/nosnieuwsbinnenland","Thế giới","https://feeds.nos.nl/nosnieuwsbuitenland","Kinh tế","https://feeds.nos.nl/nosnieuwseconomie","Thể thao","https://feeds.nos.nl/nossportalgemeen","Công nghệ","https://feeds.nos.nl/nosnieuwstech");
        add("Châu Âu","Hà Lan · DutchNews","https://www.dutchnews.nl/","Tin mới nhất","https://www.dutchnews.nl/feed/");
        add("Châu Âu","Hà Lan · NL Times","https://nltimes.nl/","Tin mới nhất","https://nltimes.nl/rss.xml");
        add("Châu Âu","Ý · ANSA (English)","https://www.ansa.it/english/","Tin mới nhất","https://www.ansa.it/english/english_rss.xml");
        add("Châu Âu","Ý · ANSA (tiếng Ý)","https://www.ansa.it/","Tin mới nhất","https://www.ansa.it/sito/ansait_rss.xml");
        add("Châu Âu","Nga · TASS","https://tass.com/","Tin mới nhất","https://tass.com/rss/v2.xml");
        add("Châu Âu","Nga · Meduza (English)","https://meduza.io/en","Tin mới nhất","https://meduza.io/rss/en/all");
        add("Châu Âu","Nga · The Moscow Times","https://www.themoscowtimes.com/","Tin mới nhất","https://www.themoscowtimes.com/rss/news");
        add("Châu Âu","Bỉ · The Bulletin","https://www.thebulletin.be/","Tin mới nhất","https://www.thebulletin.be/rss.xml");
        add("Châu Âu","Tây Ban Nha · El País (English)","https://english.elpais.com/","Tin mới nhất","https://feeds.elpais.com/mrss-s/pages/ep/site/english.elpais.com/portada");
        add("Châu Âu","Anh · Chính phủ Anh (gov.uk)","https://www.gov.uk/","Tin mới nhất","https://www.gov.uk/search/news-and-communications.atom");

        // Châu Phi
        add("Châu Phi","Nam Phi · SABC News","https://www.sabcnews.com/","Tin mới nhất","https://www.sabcnews.com/sabcnews/feed/");
        add("Châu Phi","Nam Phi · News24","https://www.news24.com/","Tin mới nhất","https://www.news24.com/rss");
        add("Châu Phi","Ethiopia · Ethiopian Monitor","https://www.ethiopianmonitor.com/","Tin mới nhất","https://www.ethiopianmonitor.com/feed/");
        add("Châu Phi","Ethiopia · The Reporter","https://www.thereporterethiopia.com/","Tin mới nhất","https://www.thereporterethiopia.com/feed/");

        // Châu Đại Dương

        // Thể thao quốc tế
        add("Thể thao quốc tế","BBC Sport","https://www.bbc.com/sport","Bóng đá","https://feeds.bbci.co.uk/sport/football/rss.xml","Bóng gậy","https://feeds.bbci.co.uk/sport/cricket/rss.xml","Quần vợt","https://feeds.bbci.co.uk/sport/tennis/rss.xml","Đua xe F1","https://feeds.bbci.co.uk/sport/formula1/rss.xml","Bóng bầu dục","https://feeds.bbci.co.uk/sport/rugby-union/rss.xml","Đánh gôn","https://feeds.bbci.co.uk/sport/golf/rss.xml","Quyền anh","https://feeds.bbci.co.uk/sport/boxing/rss.xml");
        add("Thể thao quốc tế","Sky Sports","https://www.skysports.com/","Bóng đá","https://www.skysports.com/rss/12040","Tin mới nhất","https://www.skysports.com/rss/11095","Đua xe F1","https://www.skysports.com/rss/12433","Quần vợt","https://www.skysports.com/rss/12080","Bóng gậy","https://www.skysports.com/rss/12018","Đánh gôn","https://www.skysports.com/rss/12028","Quyền anh","https://www.skysports.com/rss/12003","Bóng bầu dục","https://www.skysports.com/rss/12009");
        add("Thể thao quốc tế","Marca (English)","https://www.marca.com/en/","Tin mới nhất","https://e00-marca.uecdn.es/rss/en/index.xml","Bóng đá Tây Ban Nha","https://e00-marca.uecdn.es/rss/futbol/primera-division.xml");
        add("Thể thao quốc tế","Gazzetta dello Sport (Ý)","https://www.gazzetta.it/","Tin mới nhất","https://www.gazzetta.it/rss/home.xml","Bóng đá","https://www.gazzetta.it/rss/calcio.xml");
        add("Thể thao quốc tế","CBS Sports (Mỹ)","https://www.cbssports.com/","Tin mới nhất","https://www.cbssports.com/rss/headlines/");
        add("Thể thao quốc tế","FOX Sports (Mỹ)","https://www.foxsports.com/","Bóng đá","https://api.foxsports.com/v2/content/optimized-rss?partnerKey=MB0Wehpmuj2lUhuRhQaafhBjAJqaPU244mlTDK1i&size=30&tags=fs/soccer");
        add("Thể thao quốc tế","Football Italia","https://www.football-italia.net/","Tin mới nhất","https://www.football-italia.net/feed/");
        add("Thể thao quốc tế","90min","https://www.90min.com/","Tin mới nhất","https://www.90min.com/feed");
        add("Thể thao quốc tế","The Guardian Sport (Anh)","https://www.theguardian.com/uk/sport","Tin mới nhất","https://www.theguardian.com/uk/sport/rss");
        add("Thể thao quốc tế","FourFourTwo","https://www.fourfourtwo.com/","Tin mới nhất","https://www.fourfourtwo.com/feeds.xml");
    }

    /** Một nguồn: các cặp (tên chuyên mục, địa chỉ RSS) theo thứ tự; chuyên mục đầu là Tin mới nhất. */
    private static void add(String region, String name, String home, String... topics) {
        if (topics.length < 2 || topics.length % 2 != 0) return;
        Catalog.Topic[] list = new Catalog.Topic[topics.length / 2];
        for (int i = 0; i < list.length; i++) list[i] = new Catalog.Topic(topics[i * 2], topics[i * 2 + 1]);
        Catalog.add(new Catalog.Source(name, home, Catalog.Group.WORLD, region, list));
    }

    /** Số nguồn và số chuyên mục mới thêm: dùng cho phần hướng dẫn trong ứng dụng. */
    static int[] counts() {
        int sources = 0, topics = 0;
        for (Catalog.Source s : Catalog.ALL) if (s.group == Catalog.Group.WORLD && !s.region.isEmpty()) { sources++; topics += s.topics.size(); }
        return new int[]{sources, topics};
    }
}
