package com.google.android.accessibility.talkback.plugins

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Same provider slugs and legacy province mapping as Launcher's OutageProvince. */
internal object AssistantOutages {
  private val names = linkedMapOf<String, String>()
  private val aliases = linkedMapOf<String, String>()
  private fun fold(text: String) = AssistantExtendedFetchers.fold(text)
  private fun add(name: String, vararg old: String) {
    val slug = if (name == "Huế") "thua-thien-hue" else fold(name).replace(' ', '-')
    names[slug] = name
    aliases[fold(name)] = slug
    for (prior in old) aliases[fold(prior)] = slug
  }

  init {
    add("An Giang", "Kiên Giang", "Phú Quốc", "Rạch Giá", "Long Xuyên")
    add("Bắc Ninh", "Bắc Giang")
    add("Cà Mau", "Bạc Liêu")
    add("Cần Thơ", "Hậu Giang", "Sóc Trăng")
    add("Cao Bằng")
    add("Đà Nẵng", "Quảng Nam", "Tam Kỳ", "Hội An", "Danang")
    add("Đắk Lắk", "Phú Yên", "Buôn Ma Thuột", "Tuy Hòa")
    add("Điện Biên", "Điện Biên Phủ")
    add("Đồng Nai", "Bình Phước", "Biên Hòa", "Đồng Xoài")
    add("Đồng Tháp", "Tiền Giang", "Cao Lãnh", "Mỹ Tho")
    add("Gia Lai", "Bình Định", "Quy Nhơn", "Pleiku")
    add("Hà Nội", "Hanoi", "Hà Tây")
    add("Hà Tĩnh")
    add("Hải Phòng", "Hải Dương", "Haiphong")
    add("Hồ Chí Minh", "HCM", "TPHCM", "Sài Gòn", "Bình Dương", "Bà Rịa Vũng Tàu", "Vũng Tàu", "Thủ Dầu Một")
    add("Huế", "Thừa Thiên Huế")
    add("Hưng Yên", "Thái Bình")
    add("Khánh Hòa", "Ninh Thuận", "Nha Trang", "Phan Rang Tháp Chàm")
    add("Lai Châu")
    add("Lâm Đồng", "Đắk Nông", "Bình Thuận", "Đà Lạt", "Phan Thiết", "Gia Nghĩa")
    add("Lạng Sơn")
    add("Lào Cai", "Yên Bái")
    add("Nghệ An", "Vinh", "Vinh Nghệ An")
    add("Ninh Bình", "Nam Định", "Hà Nam", "Phủ Lý")
    add("Phú Thọ", "Vĩnh Phúc", "Hòa Bình", "Việt Trì", "Vĩnh Yên")
    add("Quảng Ngãi", "Kon Tum")
    add("Quảng Ninh", "Hạ Long")
    add("Quảng Trị", "Quảng Bình", "Đông Hà", "Đồng Hới")
    add("Sơn La")
    add("Tây Ninh", "Long An", "Tân An")
    add("Thái Nguyên", "Bắc Kạn")
    add("Thanh Hóa")
    add("Tuyên Quang", "Hà Giang")
    add("Vĩnh Long", "Trà Vinh", "Bến Tre")
  }

  fun day(): String = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))
    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT))

  fun resolve(label: String): String? {
    val parts = label.split(',').map(::fold)
    val name = when {
      parts.last() in listOf("viet nam", "vietnam", "vn") -> parts.dropLast(1).lastOrNull()
      parts.size < 3 -> parts.last()
      else -> null
    } ?: return null
    return aliases[name.replaceFirst(Regex("^(?:thanh pho|tinh|tp) "), "").replaceFirst(Regex(" (?:province|city|municipality)$"), "")]
  }

  fun selection(norm: String, mode: String, useGps: Boolean, city: String,
    savedLabel: String, savedAt: Long, gpsSlug: String, gpsAt: Long, now: Long = System.currentTimeMillis()): String? {
    val explicit = aliases.keys.sortedByDescending { it.length }.firstOrNull { " $it " in " $norm " }
    if (explicit != null) return aliases[explicit]
    if (Regex("""\b(?:tai|o|tinh|thanh pho) \w""").containsMatchIn(norm) && "o day" !in norm) return null
    if (mode in names && "o day" !in norm) return mode
    if (mode == "weather" && !useGps && "o day" !in norm) return resolve(city)
    if (gpsAt in 1..now && gpsAt >= savedAt && gpsSlug in names) return gpsSlug
    return if (savedAt in 1..now) resolve(savedLabel) else null
  }

  fun url(slug: String): String {
    require(slug in names) { "Tỉnh/thành chưa được hỗ trợ" }
    return "https://baohatinh.vn/cong-cu/lich-cat-dien/$slug"
  }

  fun parse(slug: String, html: String, date: String, norm: String): String {
    val name = names.getValue(slug)
    val title = Regex("""(?is)<h1\b[^>]*>(.{1,240}?)</h1>""").find(html) ?: error("Thiếu tên tỉnh")
    val heading = fold(AssistantExtendedFetchers.stripTags(title.groupValues[1]))
    check(Regex("""lich (cat|cup) dien (?:tinh |tp |thanh pho )?${fold(name)}""").matches(heading)) { "Sai tỉnh" }
    val text = AssistantExtendedFetchers.stripTags(html.substring(title.range.last + 1))
    val info = Regex("""Hôm nay (\d{2}/\d{2}/\d{4})\s*, (.{1,64}?) (chưa ghi nhận|ghi nhận (\d+)) lịch cúp điện theo kế hoạch""")
      .find(text.take(1600)) ?: error("Thiếu lịch")
    check(info.groupValues[1] == date && resolve(info.groupValues[2]) == slug) { "Sai ngày hoặc tỉnh" }
    val total = info.groupValues[4]
    val district = Regex("""\b(?:quan|huyen|thi xa|phuong) (.+)""").find(norm)?.groupValues?.get(1)
      ?.replace(Regex(""" (?:hom nay|ngay mai|co cat dien|cat dien|cup dien|tai|tinh|thanh pho) .*$| hom nay$"""), "")
      ?.removeSuffix(" " + fold(name))?.trim().orEmpty()
    val summary = "Lịch cắt điện $name ngày $date: " +
      if (total.isEmpty()) "chưa ghi nhận lịch theo kế hoạch." else "$total lịch theo kế hoạch."
    val records = Regex("""(\d{2}:\d{2} ngày \d{2}/\d{2}/\d{4}) → (\d{2}:\d{2} ngày \d{2}/\d{2}/\d{4}) [^<]{0,55}?Khu vực điện lực: (.{1,120}?) Địa điểm: (.{1,600}?)(?= Lý do:| \d{2}:\d{2} ngày |$)""")
      .findAll(text).filter { date in it.groupValues[1] && (district.isEmpty() || district in fold(it.value)) }
      .take(3).joinToString(". ") { it.value.replace("→", "đến") }
    val details = when {
      records.isNotBlank() -> " Một số mục, không phải toàn bộ lịch: $records."
      total.isNotEmpty() -> " Chưa lấy được chi tiết phù hợp cho khu vực."
      else -> ""
    }
    return "$summary$details Nguồn: Báo Hà Tĩnh tổng hợp từ các đơn vị điện lực."
  }
}
