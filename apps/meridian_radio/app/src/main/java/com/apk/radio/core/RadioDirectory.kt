package com.apk.radio.core

import java.text.Collator
import java.net.URI
import java.util.Locale

object RadioDirectory {
    data class Province(val name: String, val aliases: List<String>)
    val provinces = listOf(
        Province("Hà Nội",listOf("ha noi","hanoi")), Province("Hải Phòng",listOf("hai phong","haiphong","hai duong")),
        Province("Huế",listOf("hue","thua thien")), Province("Đà Nẵng",listOf("da nang","danang","quang nam")),
        Province("Cần Thơ",listOf("can tho","cantho","hau giang","soc trang")),
        Province("TP. Hồ Chí Minh",listOf("ho chi minh","tp hcm","tphcm","sai gon","saigon","ba ria","vung tau","binh duong","voh")),
        Province("Lai Châu",listOf("lai chau","laichau")), Province("Điện Biên",listOf("dien bien","dienbien")),
        Province("Sơn La",listOf("son la","sonla")), Province("Lạng Sơn",listOf("lang son","langson")),
        Province("Cao Bằng",listOf("cao bang","caobang")), Province("Tuyên Quang",listOf("tuyen quang","tuyenquang","ha giang")),
        Province("Lào Cai",listOf("lao cai","laocai","yen bai")), Province("Thái Nguyên",listOf("thai nguyen","thainguyen","bac kan")),
        Province("Phú Thọ",listOf("phu tho","phutho","hoa binh","vinh phuc")), Province("Bắc Ninh",listOf("bac ninh","bacninh","bac giang")),
        Province("Hưng Yên",listOf("hung yen","hungyen","thai binh")), Province("Ninh Bình",listOf("ninh binh","ninhbinh","nam dinh","ha nam")),
        Province("Quảng Ninh",listOf("quang ninh","quangninh","qnr1","qnr2")), Province("Thanh Hóa",listOf("thanh hoa","thanhhoa")),
        Province("Nghệ An",listOf("nghe an","nghean")), Province("Hà Tĩnh",listOf("ha tinh","hatinh")),
        Province("Quảng Trị",listOf("quang tri","quangtri","quang binh")), Province("Quảng Ngãi",listOf("quang ngai","quangngai","kon tum")),
        Province("Gia Lai",listOf("gia lai","gialai","binh dinh")), Province("Khánh Hòa",listOf("khanh hoa","khanhhoa","ninh thuan")),
        Province("Lâm Đồng",listOf("lam dong","lamdong","dak nong","binh thuan")), Province("Đắk Lắk",listOf("dak lak","daklak","phu yen")),
        Province("Đồng Nai",listOf("dong nai","dongnai","binh phuoc")), Province("Tây Ninh",listOf("tay ninh","tayninh","long an")),
        Province("Vĩnh Long",listOf("vinh long","vinhlong","ben tre","tra vinh","thvl")), Province("Đồng Tháp",listOf("dong thap","dongthap","tien giang")),
        Province("Cà Mau",listOf("ca mau","camau","bac lieu")), Province("An Giang",listOf("an giang","angiang","kien giang"))
    )
    private fun normalized(value: String) = RadioStreams.normalizedName(value).replace(Regex("[^a-z0-9.]+"), " ").trim()
    private fun has(value: String, phrase: String) = (" $value ").contains(" $phrase ")
    fun province(name: String): String? {
        val value = normalized(name)
        return provinces.firstOrNull { p -> p.aliases.any { has(value,it) } }?.name
    }
    fun isDomestic(name: String, url: String = "", group: String = ""): Boolean {
        val value=normalized(name); val category=normalized(group)
        if (listOf("quoc te","nuoc ngoai","international","foreign").any { has(category,it) }) return false
        if (Regex("^(bbc|cnn|npr|soma ?fm|(?:radio ?)?paradise|heart|capital|dw|rfi|france ?24)(?: |$)").containsMatchIn(value)) return false
        if (value == "dj" && url.contains("stream.zeno.fm/ehbutdfccm0uv")) return true
        if (province(name)!=null) return true
        if (Regex("^(vov|voh)(?:[0-9]| |$)").containsMatchIn(value)) return true
        if (listOf("viet nam","vietnam","nhac vang","cai luong","phat giao","dan ca","m radio","radio dj").any { has(value,it) }) return true
        if (listOf("viet nam","vietnam","dia phuong","trong nuoc").any { has(category,it) }) return true
        return runCatching { URI(url).host?.lowercase(Locale.ROOT)?.endsWith(".vn") == true }.getOrDefault(false)
    }
    /** Classify once per item, instead of rescanning 34 provinces on every comparison. */
    fun <T> sorted(items: List<T>, name: (T) -> String, url: (T) -> String, group: (T) -> String): List<T> {
        val collator = Collator.getInstance(Locale("vi", "VN")).apply { strength = Collator.PRIMARY }
        data class Ranked<T>(val item: T, val name: String, val domestic: Int)
        return items.map { item ->
            val n = name(item)
            Ranked(item, n, if (isDomestic(n, url(item), group(item))) 0 else 1)
        }.sortedWith(Comparator { a, b ->
            a.domestic.compareTo(b.domestic).takeIf { it != 0 }
                ?: collator.compare(a.name,b.name).takeIf { it != 0 } ?: a.name.compareTo(b.name)
        }).map { it.item }
    }
    fun ordering(): (String,String,String,String,String,String) -> Int {
        val collator=Collator.getInstance(Locale("vi","VN")).apply { strength=Collator.PRIMARY }
        return { an,au,ag,bn,bu,bg ->
            val country=(if(isDomestic(an,au,ag)) 0 else 1).compareTo(if(isDomestic(bn,bu,bg)) 0 else 1)
            if(country!=0) country else collator.compare(an,bn).let { if(it!=0) it else an.compareTo(bn) }
        }
    }
}
