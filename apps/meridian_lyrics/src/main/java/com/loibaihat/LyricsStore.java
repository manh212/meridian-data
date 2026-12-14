package com.loibaihat;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

final class LyricsStore extends SQLiteOpenHelper {
    static final class Song {
        final long id, revision;
        final String title, artist, author, source, original, label, key;
        final List<String> lines;

        Song(long id, long revision, String title, String artist, String author, String source,
             String original, List<String> lines) {
            this.id = id;
            this.revision = revision;
            this.title = title.trim();
            this.artist = artist.trim();
            this.author = author.trim();
            this.source = source;
            this.original = original;
            this.lines = new ArrayList<>(lines);
            label = this.title + (this.artist.isEmpty() ? "" : " - " + this.artist)
                + (this.author.isEmpty() ? "" : " - Sáng tác " + this.author);
            key = KhoLoi.chuanHoa(label);
        }

        Song withLines(List<String> updated) {
            return new Song(id, revision, title, artist, author, source, original, updated);
        }

        String text() {
            return String.join("\n", lines);
        }
    }

    LyricsStore(Context context) {
        super(context.getApplicationContext(), "meridian_lyrics.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE songs(id INTEGER PRIMARY KEY AUTOINCREMENT, revision INTEGER NOT NULL,"
            + " title TEXT NOT NULL, artist TEXT NOT NULL, author TEXT NOT NULL, source TEXT NOT NULL,"
            + " original TEXT NOT NULL, body TEXT NOT NULL, identity_key TEXT UNIQUE NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new IllegalStateException("Unsupported lyrics database version");
    }

    List<Song> list() {
        List<Song> songs = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,revision,title,artist,author,source FROM songs ORDER BY title COLLATE LOCALIZED", null)) {
            while (c.moveToNext()) {
                songs.add(new Song(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                    c.getString(4), c.getString(5), "", java.util.Collections.emptyList()));
            }
        }
        return songs;
    }

    Song read(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT revision,title,artist,author,source,original,body FROM songs WHERE id=?",
                new String[]{Long.toString(id)})) {
            if (!c.moveToFirst()) throw new IllegalStateException();
            return new Song(id, c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
                c.getString(4), c.getString(5), Arrays.asList(c.getString(6).split("\n")));
        }
    }

    private String[] selector(Song s) {
        return new String[]{Long.toString(s.id), Long.toString(s.revision)};
    }

    long save(Song s) {
        if (s.title.isEmpty() || s.text().trim().isEmpty()) throw new IllegalArgumentException();
        ContentValues row = new ContentValues();
        row.put("title", s.title);
        row.put("artist", s.artist);
        row.put("author", s.author);
        row.put("source", s.source);
        row.put("revision", s.revision + 1);
        row.put("original", s.original);
        row.put("body", s.text());
        row.put("identity_key", new org.json.JSONArray(Arrays.asList(s.title, s.artist, s.author))
            .toString().toLowerCase(Locale.ROOT));
        SQLiteDatabase db = getWritableDatabase();
        if (s.id == 0) return db.insertOrThrow("songs", null, row);
        if (db.update("songs", row, "id=? AND revision=?", selector(s)) != 1)
            throw new IllegalStateException();
        return s.id;
    }

    void delete(Song s) {
        if (getWritableDatabase().delete("songs", "id=? AND revision=?", selector(s)) != 1)
            throw new IllegalStateException();
    }
}
