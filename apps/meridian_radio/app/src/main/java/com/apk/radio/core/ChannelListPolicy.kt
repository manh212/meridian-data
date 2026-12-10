package com.apk.radio.core

import java.text.Normalizer
import java.util.Locale

object ChannelListPolicy {
    data class Decision(val group: String, val radio: Boolean, val topic: String = "")
    /** User playlists own their labels and channels; built-in group filters apply only to default. */
    fun custom(name: String, group: String, radio: Boolean): Decision {
        val n = fold(name)
        val vovRadio = n.startsWith("vov") && !n.startsWith("vovtv") && !n.startsWith("vov tv")
        return Decision(group.trim().ifBlank { "Chưa phân nhóm" },radio || vovRadio)
    }
    fun fold(s: String) = Normalizer.normalize(s.lowercase(Locale.ROOT).replace('đ','d'),Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").replace(Regex("[^\\p{L}\\p{N}]+")," ").trim().replace(Regex("\\s+")," ")
    fun baseName(name: String) = name.substringBefore(" — Quốc tế:").trim()
    fun identity(name: String): String {
        val base=baseName(name)
        SportsTvCatalog.idForName(base)?.let { return "sports:$it" }
        var n=fold(base.replace("+","plus")).replace(Regex("\\b(hd|sd|fhd|full hd|1080p|720p)\\b"),"")
            .replace(Regex("\\b(server|sv|nguon|du phong)\\s*\\d*\\b"),"").trim()
        n=n.replace(Regex("\\b\\d+\\s*fps\\b"),"").trim()
        val compact=n.replace(" ","")
        val onAliases=mapOf("onviegiaitri" to "1","onphimviet" to "2","onsports" to "3","onmovies" to "4","onmoviesyoutv" to "4","onechannel" to "5","ono2tv" to "7","onbibi" to "8","oninfotv" to "9","oncine" to "10","onstyletv" to "12","onmusic" to "15","ontrendingtv" to "17","onviedramas" to "19","onvfamily" to "20","onkids" to "21","onlife" to "22")
        onAliases[compact]?.let { return "vtvcab$it" }
        val provinces=linkedMapOf("vinhlong" to "thvl","angiang" to "atv","camau" to "ctv","cantho" to "canthotv","dongnai" to "dnnrtv","dongthap" to "thdt","lamdong" to "ltvlamdong","tayninh" to "tvtayninh","danang" to "dnrt","daklak" to "drt","gialai" to "gtv","hatinh" to "bhttv","hue" to "huetv","khanhhoa" to "ktv","nghean" to "ntv","quangngai" to "qngtv","quangtri" to "qttv","thanhhoa" to "ttvthanhhoa","hanoi" to "hanoi","bacninh" to "btvbacninh","caobang" to "crtv","dienbien" to "dtv","haiphong" to "thp","hungyen" to "hytv","laichau" to "ltvlaichau","langson" to "lstv","laocai" to "thlc","ninhbinh" to "nbtv","phutho" to "ptv","quangninh" to "qtv","sonla" to "stv","thainguyen" to "tnthainguyen","tuyenquang" to "ttvtuyenquang")
        if(!n.contains("radio") && !Regex("fm\\s*\\d|mhz|khz").containsMatchIn(n) && !n.startsWith("vtv") && !n.startsWith("vov")) {
            provinces.entries.firstOrNull { compact.contains(it.key) }?.let { province ->
                val short=n.substringBefore(" bao ").substringBefore(" th ")
                val number=Regex("\\d+").find(short)?.value ?: ""
                return province.value+number
            }
        }
        Regex("^vtv\\s*cab\\s*(\\d+)\\b").find(n)?.let { return "vtvcab${it.groupValues[1]}" }
        Regex("^sctv\\s*(\\d+)\\b").find(n)?.let { return "sctv${it.groupValues[1]}" }
        Regex("^htv\\s*(\\d+)\\b").find(n)?.let { return "htv${it.groupValues[1]}" }
        Regex("^vtv\\s*(\\d+)\\b").find(n)?.let {
            val region=when { n.contains("tay nam bo")->"tnb";n.contains("tay nguyen")->"tn";else->"" }
            return "vtv${it.groupValues[1]}$region"
        }
        Regex("^(thvl|thdt|dnrtv|atv|qtv|thp|ntv|btv|tntv|hanoitv|canthotv)\\s*(\\d+)\\b").find(n)?.let { return it.groupValues[1]+it.groupValues[2] }
        n=n.substringBefore(" bao ").substringBefore(" th ").replace(Regex("[^\\p{L}\\p{N}]"),"")
        return n.ifBlank { base }
    }
    fun classify(name: String, group: String, url: String = "", radio: Boolean = false): Decision? {
        val g=fold(group);val n=fold(baseName(name))
        if(listOf("cola tv","ga vang","khan dai tv","xoi che tv").any { g.contains(it) || n.contains(it) })return null
        val vov=Regex("\\bvov\\b").containsMatchIn(g) || n.startsWith("vov") && !n.startsWith("vovtv") && !n.startsWith("vov tv")
        if(radio || g.contains("radio") || vov)return Decision(if(vov)"Radio VOV" else if(g.contains("nuoc ngoai") || g.contains("quoc te") || g.contains("uk"))"Radio quốc tế" else group.trim().ifBlank { "Radio" },true)
        if(SportsTvCatalog.idForName(baseName(name))!=null)return Decision(SportsTvCatalog.group,false)
        // Keep the provider visible; an FPT CDN URL alone may also be a movie in LIVE EVENTS.
        if(g.contains("fpt play") || g.contains("fptplay"))return Decision("Sự kiện FPT Play",false)
        if(n.startsWith("vtvcab") || n.startsWith("vtv cab") || g.contains("vtvcab") || g.contains("vtv cab"))return Decision("VTVCab",false)
        if(n.startsWith("htv") || g.startsWith("htv") || g.contains("kenh htv"))return Decision("HTV",false)
        if(n.startsWith("sctv") || g=="sctv" || g=="kenh sctv")return Decision("SCTV",false)
        if(Regex("^vtv\\s*\\d").containsMatchIn(n) || g=="vtv" || g=="kenh vtv")return Decision("VTV",false)
        if(n.startsWith("tv360") || Regex("^360 (phim|c[123] |the thao|cong thuc|bundesliga|golf|tennis|hoat hinh|hanh dong|k drama|hai |anime|thieu nhi)").containsMatchIn(n) ||
            g.contains("su kien tv360") || (g in setOf("giai tri","the thao") && url.contains("/tv360/")))return Decision("Sự kiện TV360",false)
        if(g.contains("vtvprime"))return Decision("Sự kiện VTVPrime",false)
        if(g.contains("live events") || g=="su kien" || g=="su kien truc tiep")return Decision("LIVE EVENTS – Sự kiện trực tiếp",false)
        if((g.contains("dia phuong") || g.contains("trong nuoc") || g in setOf("mien bac","mien trung","mien nam")) && !Regex("[\\p{IsCyrillic}]").containsMatchIn(name) && n !in setOf("nei monggol tv","ovaa tv"))return Decision("Địa phương",false)
        if(n.startsWith("antv") || n.startsWith("qpvn") || n.startsWith("vietnam today") || n.startsWith("viet nam today"))return Decision("Thiết yếu",false)
        val foreign=Regex("[\\p{IsCyrillic}]").containsMatchIn(name) || n in setOf("nei monggol tv","ovaa tv") || listOf("quoc te","nuoc ngoai","international","han quoc","trung quoc","thai lan","israel","tvb","in the box").any(g::contains) ||
            g in setOf("kenh the thao","kenh tin tuc","kenh phim truyen","kenh giai tri","kenh thieu nhi","kenh ca nhac","kenh dac sac","kenh thiet yeu")
        if(foreign) {
            val topic=when {
                g.contains("the thao")->"Thể thao"
                g.contains("han quoc")->"Hàn Quốc"
                g.contains("trung quoc")->"Trung Quốc"
                g.contains("thai lan")->"Thái Lan"
                g.contains("israel")->"Israel"
                g.contains("tvb")->"TVB"
                g.contains("tin tuc")->"Tin tức"
                g.contains("phim")->"Phim"
                g.contains("thieu nhi")->"Thiếu nhi"
                g.contains("ca nhac")->"Âm nhạc"
                g.contains("dac sac")->"Khám phá"
                g.contains("giai tri")->"Giải trí"
                else->"Tổng hợp"
            }
            return Decision("Kênh quốc tế",false,topic)
        }
        return Decision(when {g.contains("ban hang")->"Mua sắm";g.contains("thiet yeu")->"Thiết yếu";else->group.trim().ifBlank { "Tổng hợp" }},false)
    }
}
