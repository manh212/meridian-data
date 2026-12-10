package com.google.android.accessibility.talkback.plugins

import android.content.Context
import java.util.Locale

/**
 * Bộ phân tích và trả lời toàn bộ câu hỏi về thơ dựa trên kho 55.455 bài thơ Việt Nam.
 */
object PoetryCommandHandler {
  @Volatile private var cachedRepo: PoetryRepository? = null

  private val RAW_POEM_WORD = Regex("(?i)(?:^|\\s)thơ(?:\\s|$|[.,?!])")
  private val NORM_POEM_PHRASES = Regex(
    "\\b(bai tho|nha tho|thi si|cau tho|tap tho|kho tho|doc tho|tim tho|ngam tho|ke tho|bao nhieu bai tho|may bai tho|nhung bai tho|tho cua|tho hay|tho tinh|tho luc bat|tho duong)\\b|" +
      "\\bcau\\s+.+?\\s+(?:la\\s+)?cua\\s+(?:bai\\s+nao|tac\\s+gia\\s+nao|ai)\\b|" +
      "\\bai\\s+(?:viet|sang\\s+tac)\\s+cau\\b"
  )

  private val ANALYSIS_HINTS = Regex(
    "\\b(phan tich|cam nhan|y nghia|noi dung chinh|nghe thuat|hoan canh sang tac|giai thich|binh giang)\\b"
  )

  fun isPoetryQuery(rawText: String, normText: String): Boolean {
    return RAW_POEM_WORD.containsMatchIn(rawText.lowercase(Locale.ROOT)) ||
      NORM_POEM_PHRASES.containsMatchIn(normText)
  }

  sealed class HandleResult {
    data class Answer(val text: String) : HandleResult()
    data class EnrichWithAi(val prompt: String) : HandleResult()
    data object NotHandled : HandleResult()
  }

  @Synchronized
  private fun getRepo(context: Context): PoetryRepository? {
    val existing = cachedRepo
    if (existing != null && PoetryDownloader.isReady(context)) return existing
    if (!PoetryDownloader.isReady(context)) return null
    return runCatching {
      PoetryRepository(PoetryDownloader.dbFile(context)).also { cachedRepo = it }
    }.getOrNull()
  }

  @Synchronized
  fun closeRepo() {
    runCatching { cachedRepo?.close() }
    cachedRepo = null
  }

  fun handle(context: Context, rawText: String, normText: String): HandleResult {
    if (!isPoetryQuery(rawText, normText)) return HandleResult.NotHandled

    PoetryDownloader.ensureStarted(context)
    val repo = getRepo(context)
    if (repo == null) {
      val msg = when {
        PoetryDownloader.isDownloading() -> {
          val pct = PoetryDownloader.progressPercent
          if (pct > 0) "Đang tự động tải kho thơ Việt Nam ($pct%). Bạn vui lòng hỏi lại sau vài giây."
          else "Đang tự động tải kho thơ Việt Nam về máy. Bạn vui lòng hỏi lại sau vài giây."
        }
        PoetryDownloader.lastError != null ->
          "Chưa tải xong kho thơ Việt Nam (${PoetryDownloader.lastError}). Đang thử tải lại, bạn vui lòng kiểm tra mạng và hỏi lại sau."
        else ->
          "Đang khởi tạo và tải kho thơ Việt Nam về máy. Bạn vui lòng hỏi lại sau vài giây."
      }
      return HandleResult.Answer(msg)
    }

    // 1. Hỏi phân tích / ý nghĩa bài thơ -> ghép nguyên văn từ kho 55.455 bài gửi AI
    if (ANALYSIS_HINTS.containsMatchIn(normText)) {
      val titleGuess = extractTitleCandidate(rawText)
      val poem = if (titleGuess.isNotBlank()) repo.findByTitle(titleGuess, limit = 1).firstOrNull() else null
      val prompt = if (poem != null) {
        "Dựa trên nguyên văn bài thơ sau trong kho thơ Việt Nam để trả lời người dùng:\n" +
          "Tên bài: ${poem.title}\n" +
          (if (poem.authorName.isNotBlank()) "Tác giả: ${poem.authorName}\n" else "") +
          "Nội dung:\n${poem.content}\n\nCâu hỏi của người dùng: $rawText"
      } else {
        rawText
      }
      return HandleResult.EnrichWithAi(prompt)
    }

    // 2. Thống kê tổng kho thơ
    if (Regex("\\b(kho tho|trong kho|du lieu tho|tro ly)\\b.*\\b(bao nhieu|may)\\b").containsMatchIn(normText) ||
      Regex("\\b(bao nhieu|may)\\b.*\\b(bai tho|tac gia|nha tho|tap tho)\\b.*\\b(trong kho|kho tho|cua tro ly|tat ca)\\b").containsMatchIn(normText)
    ) {
      val stats = repo.getStats()
      return HandleResult.Answer(
        "Kho thơ hiện có ${stats.poemCount} bài thơ hợp lệ của ${stats.authorCount} tác giả và ${stats.groupCount} tập thơ."
      )
    }

    // 3. Đếm số lượng bài thơ của một tác giả (hỗ trợ đa dạng cách hỏi)
    if (Regex("\\b(?:co|sang tac|viet)\\s+(?:tat ca\\s+|tong cong\\s+)?(?:bao nhieu|may)\\s+(?:bai\\s+tho|bai|tac\\s+pham|tho)\\b").containsMatchIn(normText) ||
      Regex("\\b(?:bao nhieu|may|so luong|tong so)\\s+(?:bai\\s+tho|bai|tac\\s+pham)\\s+cua\\b").containsMatchIn(normText)
    ) {
      val authorQuery = extractAuthorFromCountQuery(rawText)
      if (authorQuery.isNotBlank()) {
        val author = repo.findAuthorInfo(authorQuery)
        if (author != null) {
          val samples = repo.findByAuthor(author.name, limit = 5, randomPick = false)
          val sampleText = if (samples.isNotEmpty()) {
            " Một số bài tiêu biểu: ${samples.joinToString(", ") { it.title }}."
          } else ""
          return HandleResult.Answer(
            "Tác giả ${author.name} hiện có ${author.poemCount} bài thơ trong kho.$sampleText"
          )
        }
        val fallbackCount = repo.countPoemsByAuthorFallback(authorQuery)
        if (fallbackCount > 0) {
          return HandleResult.Answer(
            "Tìm thấy $fallbackCount bài thơ gắn với \"$authorQuery\" trong kho."
          )
        }
        return HandleResult.Answer("Chưa tìm thấy tác giả \"$authorQuery\" trong kho thơ.")
      }
    }

    // 4. Hỏi câu thơ thuộc bài nào / tác giả nào / ai viết
    if ((Regex("\\b(cau tho|co cau|la cua bai|thuoc bai|trong bai|cua bai tho nao|cua bai nao|cua tac gia nao|cua nha tho nao|tho cua ai)\\b").containsMatchIn(normText) ||
        Regex("\\bai\\s+(?:viet|sang\\s+tac)\\s+cau\\b").containsMatchIn(normText)) &&
      !Regex("^doc\\b").containsMatchIn(normText)
    ) {
      val verse = extractVerseQuery(rawText)
      if (verse.isNotBlank()) {
        val matches = repo.findByVerse(verse, limit = 3)
        if (matches.isEmpty()) {
          return HandleResult.Answer("Không tìm thấy bài thơ nào chứa câu \"$verse\" trong kho thơ.")
        }
        val best = matches.first()
        val answer = buildString {
          append("Câu thơ này nằm trong bài \"${best.title}\"")
          if (best.authorName.isNotBlank()) append(" của tác giả ${best.authorName}")
          if (best.groupName.isNotBlank()) append(" (tập ${best.groupName})")
          append(".")
          if (matches.size > 1) {
            val others = matches.drop(1).joinToString("; ") {
              if (it.authorName.isNotBlank()) "\"${it.title}\" (${it.authorName})" else "\"${it.title}\""
            }
            append(" Ngoài ra còn xuất hiện trong: $others.")
          }
        }
        return HandleResult.Answer(answer)
      }
    }

    // 5. Giới thiệu / tiểu sử / hỏi về nhà thơ
    if (Regex("\\b(gioi thieu|tieu su|thong tin|ke ve)\\b.*\\b(nha tho|thi si|tac gia)\\b").containsMatchIn(normText) ||
      Regex("\\b(nha tho|thi si|tac gia)\\s+.+?\\s+(?:la ai|sinh nam nao|que o dau)\\b").containsMatchIn(normText)
    ) {
      val authorQuery = rawText
        .replace(Regex("(?i).*?\\b(nhà\\s+thơ|thi\\s+sĩ|tác\\s+giả)\\s*"), "")
        .replace(Regex("(?i)\\s*(?:là\\s+ai|sinh\\s+năm\\s+nào|quê\\s+ở\\s+đâu).*"), "")
        .trim()
      if (authorQuery.isNotBlank()) {
        val author = repo.findAuthorInfo(authorQuery)
        if (author != null) {
          val bio = author.info.ifBlank { "Hiện có ${author.poemCount} bài thơ trong kho dữ liệu." }
          val shortBio = if (bio.length > 900) bio.substring(0, 900).substringBeforeLast('.') + "." else bio
          return HandleResult.Answer("${author.name} (${author.poemCount} bài thơ).\n$shortBio")
        }
      }
    }

    // 6. Liệt kê bài thơ của tác giả
    if (Regex("\\b(nhung bai tho|nhung bai nao|ke ten.*tho|liet ke.*tho|danh sach.*tho|tac pham cua|viet nhung bai)\\b").containsMatchIn(normText)) {
      val authorQuery = rawText
        .replace(Regex("(?i).*?\\b(?:của|nhà\\s+thơ|tác\\s+giả)\\s+"), "")
        .replace(Regex("(?i)\\s+(?:có\\s+những|viết\\s+những|sáng\\s+tác).*"), "")
        .replace(Regex("(?i)\\b(?:là\\s+gì|nào|vậy|nhé)\\b.*"), "")
        .trim()
      if (authorQuery.isNotBlank()) {
        val author = repo.findAuthorInfo(authorQuery)
        val poems = repo.findByAuthor(author?.name ?: authorQuery, limit = 10, randomPick = false)
        if (poems.isNotEmpty()) {
          val authorLabel = author?.name ?: poems.first().authorName.ifBlank { authorQuery }
          val countPrefix = if (author != null) " (${author.poemCount} bài)" else ""
          val titles = poems.joinToString(", ") { it.title }
          return HandleResult.Answer("Một số bài thơ của $authorLabel$countPrefix: $titles.")
        }
      }
    }

    // 7. Tìm theo tập thơ
    if (Regex("\\btap tho\\b").containsMatchIn(normText)) {
      val groupQuery = rawText
        .replace(Regex("(?i).*?\\btập\\s+thơ\\s+"), "")
        .replace(Regex("(?i)\\b(?:gồm\\s+những|nói\\s+về|là\\s+gì|có\\s+gì).*"), "")
        .trim()
      if (groupQuery.isNotBlank()) {
        val found = repo.findGroupAndPoems(groupQuery, limit = 8)
        if (found != null) {
          val (group, poems) = found
          val list = if (poems.isNotEmpty()) {
            " Gồm các bài: ${poems.joinToString(", ") { it.title }}."
          } else ""
          val info = if (group.info.isNotBlank()) "\n${group.info.take(500)}" else ""
          return HandleResult.Answer("Tập thơ ${group.name}.$list$info")
        }
      }
    }

    // 8. Đọc một bài thơ bất kỳ / ngẫu nhiên / tiếp theo / bài khác
    if (Regex("^(?:hay\\s+)?(?:doc|ngam|ke|chon|tim|nghe)?\\s*(?:cho\\s+(?:toi|minh|anh|em)\\s+)?(?:nghe\\s+)?(?:them\\s+)?(?:mot\\s+)?(?:bai\\s+)?tho(?:\\s+(?:bat\\s+ky|ngau\\s+nhien|khac|tiep\\s+theo|nua|hay|moi|nao\\s+do))?\\s*(?:di|nhe|nha)?$").containsMatchIn(normText) ||
      normText in setOf("doc bai khac", "bai tho khac", "tho khac", "doc tho di", "doc bai tiep theo", "bai tho tiep theo", "doc them bai nua")
    ) {
      val poem = repo.randomPoem()
        ?: return HandleResult.Answer("Hiện chưa có bài thơ nào trong kho.")
      return HandleResult.Answer(poem.toSpokenText())
    }

    // 9. Đọc thơ theo chủ đề ("đọc bài thơ về mẹ", "tìm thơ về mùa xuân")
    Regex("(?i)^(?:hãy\\s+)?(?:đọc|ngâm|tìm|chọn)\\s+(?:giúp\\s+|hộ\\s+|cho\\s+(?:tôi|mình)\\s+)?(?:một\\s+)?(?:bài\\s+)?thơ\\s+(?:về|chủ\\s+đề)\\s+(.+)$")
      .find(rawText.trim())?.let { m ->
        val topic = m.groupValues[1].trim()
        val candidates = repo.findByTitle(topic, limit = 8).ifEmpty { repo.findByVerse(topic, limit = 8) }
        val picked = candidates.randomOrNull()
        if (picked != null) return HandleResult.Answer(picked.toSpokenText())
      }

    // 10. Đọc thơ của tác giả cụ thể
    Regex("(?i)^(?:hãy\\s+)?(?:đọc|ngâm|tìm)\\s+(?:giúp\\s+|hộ\\s+|cho\\s+(?:tôi|mình)\\s+)?(?:một\\s+)?(?:bài\\s+)?thơ\\s+(?:của|nhà\\s+thơ|tác\\s+giả)\\s+(.+)$")
      .find(rawText.trim())?.let { m ->
        val authorQuery = m.groupValues[1].trim()
        val poem = repo.findByAuthor(authorQuery, limit = 1, randomPick = true).firstOrNull()
        if (poem != null) return HandleResult.Answer(poem.toSpokenText())
      }

    // 11. Tìm / đọc bài thơ theo tên bài (và tác giả nếu có "của ...")
    val (titleQuery, authorQuery) = extractTitleAndAuthor(rawText)
    if (titleQuery.isNotBlank()) {
      val byTitle = repo.findByTitle(titleQuery, authorQuery.ifBlank { null }, limit = 1).firstOrNull()
      if (byTitle != null) return HandleResult.Answer(byTitle.toSpokenText())

      val byVerse = repo.findByVerse(titleQuery, limit = 1).firstOrNull()
      if (byVerse != null) return HandleResult.Answer(byVerse.toSpokenText())

      val byAuthor = repo.findByAuthor(titleQuery, limit = 1, randomPick = true).firstOrNull()
      if (byAuthor != null) return HandleResult.Answer(byAuthor.toSpokenText())
    }

    return HandleResult.Answer("Không tìm thấy bài thơ hoặc thông tin phù hợp với \"$rawText\" trong kho thơ.")
  }

  private fun extractVerseQuery(raw: String): String {
    val quoted = Regex("[\"'“”‘’]([^\"'“”‘’]{4,})[\"'“”‘’]").find(raw)
    if (quoted != null) return quoted.groupValues[1].trim()
    return raw
      .replace(Regex("(?i)^(?:hãy\\s+)?(?:tìm|cho\\s+(?:tôi|mình)\\s+(?:hỏi|biết)|hỏi|xem|ai\\s+(?:viết|sáng\\s+tác))\\s*(?:bài\\s+thơ\\s+(?:nào\\s+)?(?:có\\s+)?|câu\\s+thơ\\s+|câu\\s+)?"), "")
      .replace(Regex("(?i)\\b(?:là\\s+của|thuộc|nằm\\s+trong|ở\\s+trong|của)\\s+(?:bài\\s+thơ\\s+nào|bài\\s+nào|tác\\s+giả\\s+nào|ai|nhà\\s+thơ\\s+nào).*"), "")
      .trim()
  }

  private fun extractAuthorFromCountQuery(raw: String): String {
    val ofAuthor = Regex("(?i)\\b(?:bao\\s+nhiêu|mấy|số\\s+lượng|tổng\\s+số)\\s+(?:bài\\s+thơ|bài|tác\\s+phẩm)\\s+của\\s+(?:nhà\\s+thơ\\s+|thi\\s+sĩ\\s+|tác\\s+giả\\s+)?(.+?)(?:[?.!]|\\s+(?:vậy|nhỉ|ạ|thế))?$").find(raw.trim())
    if (ofAuthor != null) return ofAuthor.groupValues[1].trim()

    return raw
      .replace(Regex("(?i)^(?:cho\\s+(?:tôi|mình)\\s+hỏi|hỏi|xem)?\\s*(?:nhà\\s+thơ|thi\\s+sĩ|tác\\s+giả)?\\s*"), "")
      .replace(Regex("(?i)\\s*(?:hiện\\s+)?(?:có|sáng\\s+tác|viết)\\s+(?:tất\\s+cả\\s+|tổng\\s+cộng\\s+)?(?:bao\\s+nhiêu|mấy)\\s+(?:bài\\s+thơ|bài|tác\\s+phẩm|thơ).*"), "")
      .trim()
  }

  private fun extractTitleCandidate(raw: String): String = extractTitleAndAuthor(raw).first

  private fun extractTitleAndAuthor(raw: String): Pair<String, String> {
    val cleaned = raw.trim()
      .replace(Regex("(?i)^(?:hãy\\s+)?(?:đọc|ngâm|tìm|mở|xem|tra\\s+cứu|phân\\s+tích|nêu\\s+ý\\s+nghĩa|giải\\s+thích|cảm\\s+nhận)\\s+(?:giúp\\s+|hộ\\s+|cho\\s+(?:tôi|mình|nghe)\\s+)*"), "")
      .replace(Regex("(?i)^(?:một\\s+)?(?:bài\\s+thơ|bài|thơ)\\s+"), "")
      .replace(Regex("(?i)\\s+(?:đi|nhé|nha|với|giúp\\s+tôi|cho\\s+tôi)\\s*$"), "")
      .trim()
      .trim('"', '\'', '“', '”', '.', '?', '!')

    val splitByAuthor = Regex("(?i)^(.+?)\\s+(?:của\\s+(?:nhà\\s+thơ|tác\\s+giả|thi\\s+sĩ)?|tác\\s+giả)\\s+(.+)$").find(cleaned)
    return if (splitByAuthor != null) {
      splitByAuthor.groupValues[1].trim() to splitByAuthor.groupValues[2].trim()
    } else {
      cleaned to ""
    }
  }
}
