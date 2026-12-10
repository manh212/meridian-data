package com.google.android.accessibility.talkback.plugins

import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.text.Normalizer
import kotlin.random.Random

data class Poem(
  val id: Int,
  val authorId: Int,
  val authorName: String,
  val groupName: String,
  val title: String,
  val content: String,
  val lineCount: Int,
) {
  fun toSpokenText(): String = buildString {
    append("Bài thơ: ").append(title).append('.')
    if (authorName.isNotBlank()) {
      append("\nTác giả: ").append(authorName).append('.')
    }
    append("\n")
    append(formatPoetryForSpeech(content))
  }

  companion object {
    private val END_PUNCTUATION = setOf('.', '!', '?', ',', ';', ':', '…', '—', '–', '-', '"', '”', '’', ')')

    fun formatPoetryForSpeech(rawContent: String): String {
      val stanzas = rawContent.trim().split(Regex("\n{2,}"))
      val outStanzas = ArrayList<String>(stanzas.size)
      stanzas.forEachIndexed { sIdx, stanza ->
        val lines = stanza.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isNotEmpty()) {
          val isLastStanza = sIdx == stanzas.lastIndex
          val formattedLines = lines.mapIndexed { lIdx, line ->
            val lastChar = line.last()
            if (lastChar in END_PUNCTUATION) {
              line
            } else if (lIdx == lines.lastIndex && isLastStanza) {
              "$line."
            } else {
              "$line,"
            }
          }
          outStanzas.add(formattedLines.joinToString("\n"))
        }
      }
      return outStanzas.joinToString("\n")
    }
  }
}

data class AuthorInfo(
  val id: Int,
  val name: String,
  val info: String,
  val poemCount: Int,
)

data class GroupInfo(
  val id: Int,
  val authorId: Int,
  val name: String,
  val info: String,
)

data class PoetryStats(
  val poemCount: Int,
  val authorCount: Int,
  val groupCount: Int,
)

/**
 * Bộ tra cứu kho thơ Việt Nam tối ưu cho plugin meridian_assistant.mpk.
 * Mở DB ở chế độ chỉ đọc (OPEN_READONLY), tìm tiếng Việt có dấu hoặc không dấu (kể cả đ/d) trong < 5 ms.
 */
class PoetryRepository(dbFile: File) : Closeable {
  private val db: SQLiteDatabase =
    SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)

  private val totalPoems: Int by lazy {
    db.rawQuery("SELECT COUNT(*) FROM poems", null).use { c ->
      if (c.moveToFirst()) c.getInt(0) else 0
    }
  }

  fun countPoemsByAuthorFallback(authorQuery: String): Int {
    val norm = normalizeSearchKey(authorQuery)
    if (norm.isEmpty()) return 0
    return db.rawQuery(
      "SELECT COUNT(*) FROM poems WHERE author_search = ? OR author_search LIKE ?",
      arrayOf(norm, "%$norm%"),
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
  }

  fun getStats(): PoetryStats {
    val p = totalPoems
    val a = db.rawQuery("SELECT COUNT(*) FROM authors", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    val g = db.rawQuery("SELECT COUNT(*) FROM groups", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    return PoetryStats(p, a, g)
  }

  fun findByTitle(titleQuery: String, authorQuery: String? = null, limit: Int = 5): List<Poem> {
    val normTitle = normalizeSearchKey(titleQuery)
    if (normTitle.isEmpty()) return emptyList()
    val normAuthor = authorQuery?.let(::normalizeSearchKey).orEmpty()

    val exactSql =
      if (normAuthor.isNotEmpty()) {
        "SELECT id, author_id, author_name, group_name, title, content, line_count " +
          "FROM poems WHERE title_search = ? AND author_search LIKE ? LIMIT ?"
      } else {
        "SELECT id, author_id, author_name, group_name, title, content, line_count " +
          "FROM poems WHERE title_search = ? ORDER BY (author_name != '') DESC, id ASC LIMIT ?"
      }
    val exactArgs =
      if (normAuthor.isNotEmpty()) arrayOf(normTitle, "%$normAuthor%", limit.toString())
      else arrayOf(normTitle, limit.toString())
    val exact = queryPoems(exactSql, exactArgs)
    if (exact.isNotEmpty()) return exact

    val ftsQuery = buildString {
      normTitle.split(' ').filter { it.isNotEmpty() }.forEach { token ->
        append("title_search:").append(token).append("* ")
      }
      if (normAuthor.isNotEmpty()) {
        normAuthor.split(' ').filter { it.isNotEmpty() }.forEach { token ->
          append("author_search:").append(token).append("* ")
        }
      }
    }.trim()
    if (ftsQuery.isEmpty()) return emptyList()

    return queryPoems(
      "SELECT p.id, p.author_id, p.author_name, p.group_name, p.title, p.content, p.line_count " +
        "FROM poems p WHERE p.id IN (" +
        "  SELECT docid FROM poems_meta_fts WHERE poems_meta_fts MATCH ? LIMIT ?" +
        ") ORDER BY (p.title_search = ?) DESC, (p.title_search LIKE ?) DESC, LENGTH(p.title_search) ASC LIMIT ?",
      arrayOf(ftsQuery, (limit * 6).toString(), normTitle, "$normTitle%", limit.toString()),
    )
  }

  fun findByAuthor(authorQuery: String, limit: Int = 10, randomPick: Boolean = false): List<Poem> {
    val normAuthor = normalizeSearchKey(authorQuery)
    if (normAuthor.isEmpty()) return emptyList()

    val authorId =
      db.rawQuery(
        "SELECT id FROM authors WHERE name_search = ? OR name_search LIKE ? OR name_search LIKE ? " +
          "ORDER BY (name_search = ?) DESC, (name_search LIKE ?) DESC, poem_count DESC LIMIT 1",
        arrayOf(normAuthor, "$normAuthor%", "%$normAuthor%", normAuthor, "$normAuthor%"),
      ).use { c -> if (c.moveToFirst()) c.getInt(0) else null }

    if (authorId != null) {
      if (randomPick) {
        val count =
          db.rawQuery("SELECT COUNT(*) FROM poems WHERE author_id = ?", arrayOf(authorId.toString()))
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        if (count <= 0) return emptyList()
        val offset = Random.nextInt(count)
        return queryPoems(
          "SELECT id, author_id, author_name, group_name, title, content, line_count " +
            "FROM poems WHERE author_id = ? LIMIT 1 OFFSET ?",
          arrayOf(authorId.toString(), offset.toString()),
        )
      }
      return queryPoems(
        "SELECT id, author_id, author_name, group_name, title, content, line_count " +
          "FROM poems WHERE author_id = ? ORDER BY id ASC LIMIT ?",
        arrayOf(authorId.toString(), limit.toString()),
      )
    }

    val ftsQuery =
      normAuthor.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { "author_search:$it*" }
    if (ftsQuery.isEmpty()) return emptyList()
    return queryPoems(
      "SELECT p.id, p.author_id, p.author_name, p.group_name, p.title, p.content, p.line_count " +
        "FROM poems p WHERE p.id IN (" +
        "  SELECT docid FROM poems_meta_fts WHERE poems_meta_fts MATCH ? LIMIT ?" +
        ") LIMIT ?",
      arrayOf(ftsQuery, (limit * 3).toString(), limit.toString()),
    )
  }

  fun findByVerse(verseQuery: String, limit: Int = 5): List<Poem> {
    val norm = normalizeSearchKey(verseQuery)
    if (norm.isEmpty()) return emptyList()

    val phraseMatch = "\"$norm\""
    val exactPhrase =
      queryPoems(
        "SELECT p.id, p.author_id, p.author_name, p.group_name, p.title, p.content, p.line_count " +
          "FROM poems p WHERE p.id IN (" +
          "  SELECT docid FROM poems_content_fts WHERE poems_content_fts MATCH ? LIMIT ?" +
          ") ORDER BY (p.author_name != '') DESC, p.id ASC LIMIT ?",
        arrayOf(phraseMatch, (limit * 4).toString(), limit.toString()),
      )
    if (exactPhrase.isNotEmpty()) return exactPhrase

    val tokenMatch = norm.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    if (tokenMatch.isEmpty()) return emptyList()
    return queryPoems(
      "SELECT p.id, p.author_id, p.author_name, p.group_name, p.title, p.content, p.line_count " +
        "FROM poems p WHERE p.id IN (" +
        "  SELECT docid FROM poems_content_fts WHERE poems_content_fts MATCH ? LIMIT ?" +
        ") ORDER BY (p.author_name != '') DESC, p.id ASC LIMIT ?",
      arrayOf(tokenMatch, (limit * 4).toString(), limit.toString()),
    )
  }

  fun findAuthorInfo(authorQuery: String): AuthorInfo? {
    val norm = normalizeSearchKey(authorQuery)
    if (norm.isEmpty()) return null
    return db.rawQuery(
      "SELECT id, name, info, poem_count FROM authors " +
        "WHERE name_search = ? OR name_search LIKE ? OR name_search LIKE ? " +
        "ORDER BY (name_search = ?) DESC, (name_search LIKE ?) DESC, poem_count DESC LIMIT 1",
      arrayOf(norm, "$norm%", "%$norm%", norm, "$norm%"),
    ).use { c ->
      if (!c.moveToFirst()) null
      else AuthorInfo(c.getInt(0), c.getString(1), c.getString(2), c.getInt(3))
    }
  }

  fun findGroupAndPoems(groupQuery: String, limit: Int = 10): Pair<GroupInfo, List<Poem>>? {
    val norm = normalizeSearchKey(groupQuery)
    if (norm.isEmpty()) return null
    val group = db.rawQuery(
      "SELECT id, author_id, name, info FROM groups " +
        "WHERE name_search = ? OR name_search LIKE ? OR name_search LIKE ? " +
        "ORDER BY (name_search = ?) DESC, (name_search LIKE ?) DESC LIMIT 1",
      arrayOf(norm, "$norm%", "%$norm%", norm, "$norm%"),
    ).use { c ->
      if (!c.moveToFirst()) null
      else GroupInfo(c.getInt(0), c.getInt(1), c.getString(2), c.getString(3))
    } ?: return null

    val poems = queryPoems(
      "SELECT id, author_id, author_name, group_name, title, content, line_count " +
        "FROM poems WHERE group_id = ? ORDER BY id ASC LIMIT ?",
      arrayOf(group.id.toString(), limit.toString()),
    )
    return group to poems
  }

  fun randomPoem(maxLines: Int = 40): Poem? {
    if (totalPoems <= 0) return null
    val eligibleCount =
      db.rawQuery(
        "SELECT COUNT(*) FROM poems WHERE author_name != '' AND line_count BETWEEN 4 AND ?",
        arrayOf(maxLines.toString()),
      ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    return if (eligibleCount > 0) {
      val offset = Random.nextInt(eligibleCount)
      queryPoems(
        "SELECT id, author_id, author_name, group_name, title, content, line_count " +
          "FROM poems WHERE author_name != '' AND line_count BETWEEN 4 AND ? LIMIT 1 OFFSET ?",
        arrayOf(maxLines.toString(), offset.toString()),
      ).firstOrNull()
    } else {
      val offset = Random.nextInt(totalPoems)
      queryPoems(
        "SELECT id, author_id, author_name, group_name, title, content, line_count " +
          "FROM poems LIMIT 1 OFFSET ?",
        arrayOf(offset.toString()),
      ).firstOrNull()
    }
  }

  private fun queryPoems(sql: String, args: Array<String>): List<Poem> {
    val results = ArrayList<Poem>()
    db.rawQuery(sql, args).use { c ->
      while (c.moveToNext()) {
        results.add(
          Poem(
            id = c.getInt(0),
            authorId = c.getInt(1),
            authorName = c.getString(2),
            groupName = c.getString(3),
            title = c.getString(4),
            content = c.getString(5),
            lineCount = c.getInt(6),
          )
        )
      }
    }
    return results
  }

  override fun close() {
    if (db.isOpen) db.close()
  }

  companion object {
    private val COMBINING_MARKS = Regex("\\p{Mn}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")

    fun normalizeSearchKey(input: String): String {
      if (input.isBlank()) return ""
      val foldedD = input.replace('đ', 'd').replace('Đ', 'd')
      val nfd = Normalizer.normalize(foldedD, Normalizer.Form.NFD)
      return NON_ALNUM.replace(COMBINING_MARKS.replace(nfd, "").lowercase(), " ").trim()
    }
  }
}
