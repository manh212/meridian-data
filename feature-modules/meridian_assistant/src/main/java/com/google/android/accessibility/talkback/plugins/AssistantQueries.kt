package com.google.android.accessibility.talkback.plugins

import java.math.BigDecimal
import java.text.Normalizer
import java.util.Locale
import java.time.LocalDate
import java.time.ZoneId

internal object AssistantQueries {
  enum class WeatherKind { WEATHER, RAIN, AQI, UV, WIND, HUMIDITY, SUN, MULTI_DAY, ADVICE }

  class LocationClarification(message: String) : IllegalArgumentException(message)

  data class WeatherQuery(
    val location: String?,
    val day: Int,
    val kind: WeatherKind,
    val detail: Boolean,
    val useCurrentLocation: Boolean = false,
  )

  data class ExchangeQuery(val amount: BigDecimal, val from: String, val to: String)

  private val cities = linkedMapOf(
    "thanh pho ho chi minh" to "TP. Hồ Chí Minh", "tp ho chi minh" to "TP. Hồ Chí Minh",
    "ho chi minh" to "TP. Hồ Chí Minh", "tp hcm" to "TP. Hồ Chí Minh",
    "hcm" to "TP. Hồ Chí Minh", "sai gon" to "TP. Hồ Chí Minh",
    "ha noi" to "Hà Nội", "da nang" to "Đà Nẵng", "hai phong" to "Hải Phòng",
    "can tho" to "Cần Thơ", "hue" to "Huế", "nha trang" to "Nha Trang",
  )

  private val currencies = linkedMapOf(
    "do la my" to "USD", "do la uc" to "AUD", "do la canada" to "CAD",
    "do la singapore" to "SGD", "do la hong kong" to "HKD", "do uc" to "AUD", "do my" to "USD", "do la" to "USD",
    "bang anh" to "GBP", "nhan dan te" to "CNY", "yen nhat" to "JPY",
    "won han" to "KRW", "baht thai" to "THB", "bat thai" to "THB", "dai te" to "TWD", "ringgit" to "MYR", "franc thuy si" to "CHF", "dong viet nam" to "VND", "tien viet" to "VND",
    "euro" to "EUR", "usd" to "USD", "aud" to "AUD", "cad" to "CAD",
    "sgd" to "SGD", "hkd" to "HKD", "gbp" to "GBP", "cny" to "CNY",
    "jpy" to "JPY", "krw" to "KRW", "eur" to "EUR", "thb" to "THB", "twd" to "TWD", "myr" to "MYR", "chf" to "CHF", "vnd" to "VND", "dong" to "VND",
  )

  fun normalize(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
      .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
      .replace(Regex("[?!.]+$"), "").replace(Regex("\\s+"), " ").trim()

  private fun originalFragment(text: String, fragment: String): String {
    val raw = Normalizer.normalize(text, Normalizer.Form.NFC)
    val folded = StringBuilder()
    val offsets = mutableListOf<Int>()
    raw.forEachIndexed { index, character ->
      val value = Normalizer.normalize(character.toString().lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
      value.forEach { item ->
        if (!item.isWhitespace() || folded.lastOrNull() != ' ') {
          folded.append(if (item.isWhitespace()) ' ' else item)
          offsets += index
        }
      }
    }
    val needle = normalize(fragment)
    val start = folded.indexOf(needle)
    require(start >= 0 && needle.isNotEmpty()) { "Hãy nhắc lại tên địa điểm" }
    return raw.substring(offsets[start], offsets[start + needle.length - 1] + 1)
  }

  fun incompleteQuestion(text: String): Boolean {
    val words = normalize(text).split(' ')
    return words.size in 3..4 && words.take(2) == listOf("hom", "nay") &&
      words.drop(2).all { it in setOf("la", "ngay", "thu") }
  }

  fun calendarQuery(text: String): Boolean {
    if (actionCommand(text)) return false
    val normalized = normalize(text)
    if (Regex("\\b(thoi tiet|nhiet do|mua|am lich|lich am|lich su|ngay nay nam xua)\\b").containsMatchIn(normalized)) return false
    return Regex("\\b(hom nay|ngay mai|ngay kia|hom qua|bay gio|hien tai)\\b").containsMatchIn(normalized) &&
      Regex("\\b(ngay (bao nhieu|may|gi)|thu may|ngay thang|ngay duong lich)\\b").containsMatchIn(normalized)
  }

  data class AddressQuery(val location: String?)

  fun addressQuery(text: String): Boolean = address(text) != null

  fun address(text: String): AddressQuery? {
    if (actionCommand(text)) return null
    val value = normalize(text).replace(Regex("^(?:(?:the|vay|con)(?: thi)?[,;:]? )+"), "").removePrefix("cho toi biet ").removePrefix("cho minh biet ")
      .removePrefix("doc ").removePrefix("xem ")
    if (Regex("(?:toi|minh) (?:(?:hien tai|hien|bay gio) )?(?:dang )?o dau").matches(value) ||
      Regex("(?:vi tri|dia chi|toa do)(?: (?:hien tai|bay gio|cua toi|cua minh|o day))*").matches(value)) return AddressQuery(null)
    if (Regex("(?:(?:vi tri|dia chi|toa do)(?: (?:cua toi|cua minh|hien tai|bay gio|o day))*)(?: (?:dang )?o dau)?").matches(value)) return AddressQuery(null)
    val place = Regex("(?:vi tri|dia chi|toa do)(?: (?:cua|tai|o))? (.+)").matchEntire(value)?.groupValues?.get(1)
      ?: Regex("(.+) (?:nam )?o dau").matchEntire(value)?.groupValues?.get(1) ?: return null
    if (place.length !in 2..100 || Regex("\\b(ip|email|mac|website|trang web|tai khoan|con tro|man hinh|ung dung|gan day)\\b").containsMatchIn(place)) return null
    if (Regex("^(toi|minh|ban)(?: |$)").containsMatchIn(place)) return null
    return AddressQuery(originalFragment(text, place))
  }

  fun weather(text: String, previous: WeatherQuery? = null, awaitingPlace: Boolean = false,
    today: LocalDate = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))): WeatherQuery? {
    val normalized = AssistantVietnameseDates.stripPoliteness(normalize(text))
    if (cancelCommand(text) || actionCommand(text)) return null
    if (normalized.contains("la gi") || normalized.startsWith("giai thich ") || calendarQuery(text) || addressQuery(text)) return null
    val uv = Regex("\\b(chi so uv|tia uv|tia cuc tim|uv hom nay)\\b").containsMatchIn(normalized)
    val wind = Regex("\\b(toc do gio|gio hom nay|gio co manh|gio bao nhieu)\\b").containsMatchIn(normalized)
    val humidity = Regex("\\b(do am)\\b").containsMatchIn(normalized)
    val sun = Regex("\\b(mat troi moc|mat troi lan|binh minh|hoang hon)\\b").containsMatchIn(normalized)
    if (Regex("\\b(mua|dat mua|tim mua|ban) (ao khoac|ao mua|o|du)\\b").containsMatchIn(normalized)) return null
    val clothingAdvice = Regex("\\b(ao mua|ao khoac)\\b").containsMatchIn(normalized) &&
      Regex("\\b(co can|co nen|nen mac|can mac|nen mang|can mang|nen dem|can dem|thoi tiet|troi)\\b").containsMatchIn(normalized)
    val advice = clothingAdvice ||
      Regex("\\b(mang o|mang du|canh bao thoi tiet)\\b").containsMatchIn(normalized)
    val multiDay = Regex("\\b([2-7] ngay toi|may ngay toi|cuoi tuan)\\b").containsMatchIn(normalized)
    val weather = uv || wind || humidity || sun || advice || multiDay ||
      Regex("\\b(thoi tiet|nhiet do|du bao|troi (hom nay|ngay mai|ngay kia|ngay mot|co nong|co lanh|the nao|ra sao))\\b").containsMatchIn(normalized)
    val rain = Regex("\\bmưa\\b", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
      Regex("\\b(du bao mua|troi co mua|sap mua|kha nang mua|canh bao mua|hom nay co mua|ngay mai co mua|toi nay co mua|chieu nay co mua)\\b").containsMatchIn(normalized)
    val aqi = Regex("\\b(chat luong khong khi|aqi|bui min|o nhiem khong khi|pm2 5|pm25)\\b").containsMatchIn(normalized)
    val knownPlaces = cities.entries.filter { containsWords(normalized, it.key) }.map { it.value }.distinct()
    val knownPlace = knownPlaces.singleOrNull()
    val placeReply = weatherPlaceReply(normalized, awaitingPlace)
    val timeReply = Regex("^(ngay mai|ngay kia|hom nay|hom qua|tuan sau|sau \\d+ ngay|(?:ngay )?\\d{1,2}(?:/| thang )\\d{1,2}(?:(?:/| nam )\\d{4})?)( (thi sao|the nao|ra sao|co mua khong))?$")
      .matches(normalized)
    val continuation = previous != null && !weather && !rain && !aqi &&
      (placeReply != null || timeReply || normalized == "chi tiet")
    if (!weather && !rain && !aqi && !continuation && !(awaitingPlace && placeReply != null)) return null
    if (!weather && !rain && !aqi && Regex("\\b(tu vi|ty gia|gia vang|dia chi|tet|am lich|lich am)\\b").containsMatchIn(normalized)) return null
    if (knownPlaces.size > 1) throw LocationClarification("Bạn muốn xem thời tiết ở địa điểm nào? Hãy nêu một địa điểm")
    val explicitCurrent = Regex("\\b(o day|vi tri hien tai|cho toi|cho minh)\\b").containsMatchIn(normalized)
    val locationTail = Regex("(?:^| )(?:o|tai) (.+)").find(normalized)?.groupValues?.get(1)
      ?: Regex("(?:thoi tiet|nhiet do|chat luong khong khi|aqi) (.+)").find(normalized)?.groupValues?.get(1)
    val rawPlace = locationTail?.replace(
      Regex("(?:^| )(?:hom nay|ngay mai|ngay kia|ngay \\d|tuan sau|bay gio|hien tai|the nao|ra sao|bao nhieu|co mua|chi tiet|co$|khong$|thi sao).*$"), ""
    )?.trim()?.removePrefix("thanh pho ")?.removePrefix("tinh ")
    val location = when {
      !rawPlace.isNullOrBlank() && rawPlace !in cities && cities.keys.any {
        rawPlace.endsWith(" $it") && cities[it] == knownPlace
      } -> originalFragment(text, rawPlace)
      continuation && placeReply != null && placeReply !in cities && knownPlace != null ->
        originalFragment(text, placeReply)
      knownPlace != null -> knownPlace
      explicitCurrent -> null
      !rawPlace.isNullOrBlank() -> originalFragment(text, rawPlace)
      placeReply != null -> originalFragment(text, placeReply)
      else -> previous?.location.takeIf { continuation && !weather && !rain && !aqi }
    }
    val resolvedSolar = runCatching { AssistantVietnameseDates.resolveSolarDate(text, today) }.getOrNull()
    val day = when {
      resolvedSolar != null ->
        java.time.temporal.ChronoUnit.DAYS.between(today, resolvedSolar).toInt()
      normalized.contains("hom qua") -> -1
      normalized.contains("ngay kia") || normalized.contains("ngay mot") -> 2
      normalized.contains("ngay mai") -> 1
      normalized.contains("tuan sau") -> 7
      normalized.contains("hom nay") || normalized.contains("hien tai") || normalized.contains("bay gio") -> 0
      else -> Regex("sau (\\d+) ngay").find(normalized)?.groupValues?.get(1)?.toIntOrNull()
        ?: previous?.day.takeIf { continuation } ?: 0
    }
    val kind = when {
      aqi -> WeatherKind.AQI
      uv -> WeatherKind.UV
      wind -> WeatherKind.WIND
      humidity -> WeatherKind.HUMIDITY
      sun -> WeatherKind.SUN
      advice -> WeatherKind.ADVICE
      multiDay && !rain -> WeatherKind.MULTI_DAY
      rain -> WeatherKind.RAIN
      weather -> WeatherKind.WEATHER
      else -> previous?.kind ?: WeatherKind.WEATHER
    }
    return WeatherQuery(location, day, kind,
      normalized.contains("chi tiet") || normalized.contains("du bao") || continuation && previous?.detail == true,
      explicitCurrent || location == null && previous?.useCurrentLocation == true)
  }

  private fun weatherPlaceReply(text: String, awaitingPlace: Boolean): String? {
    val introduced = Regex("^(khong[, ]+|o |tai )").containsMatchIn(text)
    var place = text.replace(Regex("^khong[, ]+"), "")
      .removePrefix("toi muon biet ").removePrefix("con ")
    if (place in setOf("o day", "cho toi", "cho minh")) return place
    place = place.removePrefix("o ").removePrefix("tai ")
      .removePrefix("thanh pho ").removePrefix("tinh ")
      .replace(Regex(" (co|thi sao|the nao|ra sao)$"), "").trim()
    if (place.length !in 2..100 || place.split(' ').size > 6 ||
      !Regex("[a-z0-9 -]+").matches(place)) return null
    if (cities.containsKey(place)) return place
    if (!awaitingPlace && !introduced ||
      cities.keys.any { containsWords(place, it) } && cities.keys.none { place.endsWith(" $it") }) return null
    if (Regex("\\b(la gi|la ai|bao nhieu|tai sao|dan so|dien tich|lich su|thanh lap|tu vi|ty gia|gia vang|tet|khong|dung|huy|gui|goi|tang|giam|xoa|bat|tat|ngay|hom|toi|minh|ban)\\b")
        .containsMatchIn(place)) return null
    return place
  }

  fun exchange(text: String, previous: ExchangeQuery? = null): ExchangeQuery? {
    val normalized = normalize(text)
    if (cancelCommand(text) || actionCommand(text)) return null
    if (normalized.contains("la gi") || normalized.startsWith("giai thich ")) return null
    val matches = mutableListOf<Pair<IntRange, String>>()
    for ((name, code) in currencies) {
      for (match in Regex("(?<![a-z])${Regex.escape(name)}(?![a-z])").findAll(normalized)) {
        if (matches.none { it.first.first <= match.range.last && it.first.last >= match.range.first }) {
          matches += match.range to code
        }
      }
    }
    if (matches.isEmpty() && !normalized.contains("ty gia")) return null
    if (matches.all { it.second == "VND" } && !Regex("\\d|\\b(ty gia|doi|sang|bao nhieu)\\b").containsMatchIn(normalized)) return null
    val codes = matches.sortedBy { it.first.first }.map { it.second }
    val amountPrefix = normalized.take(matches.minOfOrNull { it.first.first } ?: normalized.length).replace("ty gia", "")
    val rawAmount = Regex("-?\\d+(?:[.,]\\d+)*").find(amountPrefix)?.value
    val correction = previous != null && Regex("^(khong|con|toi muon|doi sang|sang)\\b").containsMatchIn(normalized)
    val amount = if (rawAmount == null && correction) previous!!.amount else if (rawAmount != null) {
      require(Regex("-?\\d+(?:[.,]\\d+)*").findAll(amountPrefix).count() == 1) {
        "Hãy nêu một số tiền, ví dụ 100 USD"
      }
      val canonical = when {
        Regex("-?\\d{1,3}(?:\\.\\d{3})+(?:,\\d+)?").matches(rawAmount) -> rawAmount.replace(".", "").replace(',', '.')
        Regex("-?\\d{1,3}(?:,\\d{3})+(?:\\.\\d+)?").matches(rawAmount) -> rawAmount.replace(",", "")
        else -> rawAmount.replace(',', '.')
      }
      val number = canonical.toBigDecimalOrNull()
        ?: throw IllegalArgumentException("Hãy nhập số tiền bằng chữ số, ví dụ 100 USD")
      val scale = when (amountPrefix.substringAfter(rawAmount).trim()) {
        "nghin", "ngan" -> BigDecimal("1000")
        "trieu" -> BigDecimal("1000000")
        "ty" -> BigDecimal("1000000000")
        else -> BigDecimal.ONE
      }
      number.multiply(scale)
    } else {
      val prefix = amountPrefix
      val simpleNumber = mapOf("mot" to 1, "hai" to 2, "ba" to 3, "bon" to 4, "nam" to 5,
        "sau" to 6, "bay" to 7, "tam" to 8, "chin" to 9, "muoi" to 10)
      val words = Regex("\\b(mot|hai|ba|bon|nam|sau|bay|tam|chin|muoi|tram|nghin|ngan|trieu|ty|phay)\\b")
        .findAll(prefix).map { it.value }.toList()
      require(words.size <= 1 && (words.isEmpty() || simpleNumber.containsKey(words[0]))) {
        "Hãy nhập số tiền bằng chữ số, ví dụ 100 USD"
      }
      words.singleOrNull()?.let(simpleNumber::get)?.toBigDecimal() ?: BigDecimal.ONE
    }
    require(amount.signum() >= 0 && amount <= BigDecimal("1000000000000")) { "Số tiền nằm ngoài phạm vi hỗ trợ" }
    val targetOnly = correction && (normalized.startsWith("doi sang ") || normalized.startsWith("sang "))
    val from = if (targetOnly) previous!!.from else codes.firstOrNull() ?: "USD"
    val to = if (targetOnly) codes.firstOrNull() ?: previous!!.to
      else codes.getOrNull(1) ?: if (correction) previous!!.to else "VND"
    return ExchangeQuery(amount, from, to)
  }

  fun calendarDate(text: String, today: LocalDate = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"))): LocalDate {
    AssistantVietnameseDates.resolveSolarDate(text, today)?.let { return it }
    val normalized = normalize(text)
    if (normalized.contains("hom qua")) return today.minusDays(1)
    if (normalized.contains("ngay mai")) return today.plusDays(1)
    if (normalized.contains("ngay kia")) return today.plusDays(2)
    val date = Regex("(?:ngay )?(\\d{1,2})(?:/| thang )(\\d{1,2})(?:(?:/| nam )(\\d{4}))?").find(normalized)
    if (date != null) {
      val year = date.groupValues[3].toIntOrNull() ?: today.year
      require(year in 1900..2199) { "Hiện hỗ trợ năm từ 1900 đến 2199" }
      return LocalDate.of(year, date.groupValues[2].toInt(), date.groupValues[1].toInt())
    }
    val day = Regex("ngay (\\d{1,2})(?:\\b|$)").find(normalized)?.groupValues?.get(1)?.toInt()
    return if (day == null) today else today.withDayOfMonth(day)
  }

  private fun containsWords(text: String, words: String): Boolean =
    Regex("(?:^| )${Regex.escape(words)}(?:$| )").containsMatchIn(text)

  fun cancelCommand(text: String): Boolean {
    val value = normalize(text).replace(Regex("\\b(ban|hay|vui long|lam on|giup|ho|gium|toi|minh|nhe|voi)\\b"), " ")
      .replace(Regex("\\s+"), " ").trim()
    return Regex("^(huy|dung|thoi|xong)( (lai|yeu cau|tac vu|nhiem vu|tro ly|tin nhan|cuoc goi|nghe))?$|^khong lam nua$")
      .matches(value)
  }

  fun actionCommand(text: String): Boolean {
    val value = normalize(text)
    if (value.startsWith("nhan dan te")) return false
    return Regex("^(tim|mo|vao|nhap|viet|soan|gui|goi|bam|nhan|cham|chon|cuon|vuot|tang|giam|bat|tat)\\b")
      .containsMatchIn(value) || Regex("^doc (?:(?:giup|ho)(?: toi|minh)? )?(muc|noi dung|dong|trang|o|tu|ky tu)\\b")
      .containsMatchIn(value)
  }
}

