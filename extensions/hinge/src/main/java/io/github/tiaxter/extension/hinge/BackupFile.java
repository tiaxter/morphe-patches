package io.github.tiaxter.extension.hinge;

import android.database.Cursor;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * A ZIP with a text file for each table, which has a row in JSON on each line. The rows have the names of their columns,
 * so that a backup can be read by a version of the patch with other columns.
 */
final class BackupFile {

    private static final int FORMAT = 1;
    private static final String INFO = "backup.json";
    private static final String EXTENSION = ".jsonl";
    private static final String BYTES = "base64";

    private BackupFile() {
    }

    /** The stores can be null, if their patch was not applied. */
    static void write(OutputStream out, HistoryStore history, StatsStore stats) throws IOException {
        Writer writer = new Writer(out);
        if (history != null) history.export(writer);
        if (stats != null) stats.export(writer);
        writer.finish();
    }

    /** What a backup had. */
    static final class Restored {
        int profiles;
        int people;
    }

    /** Adds what is in the backup to what there is. If it fails, nothing changes. */
    static Restored read(InputStream in, HistoryStore history, StatsStore stats) throws IOException {
        Restored restored = new Restored();
        Runnable read = () -> {
            try {
                read(in, (table, row) -> {
                    if (history != null && history.restore(table, row)) {
                        if (table.equals("history")) restored.profiles++;
                    } else if (stats != null && stats.restore(table, row)) {
                        if (table.equals("people")) restored.people++;
                    }
                });
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
        Runnable withStats = stats == null ? read : () -> stats.inTransaction(read);
        try {
            if (history == null) withStats.run();
            else history.inTransaction(withStats);
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return restored;
    }

    static final class Writer {
        private final ZipOutputStream zip;

        Writer(OutputStream out) throws IOException {
            zip = new ZipOutputStream(out);
            try {
                String info = new JSONObject().put("app", "hinge").put("format", FORMAT)
                        .put("created", System.currentTimeMillis()).toString();
                zip.putNextEntry(new ZipEntry(INFO));
                zip.write(info.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            } catch (JSONException e) {
                throw new IOException(e);
            }
        }

        /** Writes every row of the cursor, and closes it. */
        void table(String name, Cursor cursor) throws IOException {
            zip.putNextEntry(new ZipEntry(name + EXTENSION));
            try (Cursor rows = cursor) {
                while (rows.moveToNext()) {
                    JSONObject row = new JSONObject();
                    for (int i = 0; i < rows.getColumnCount(); i++) {
                        if (!rows.isNull(i)) row.put(rows.getColumnName(i), value(rows, i));
                    }
                    // A new line in a text is escaped
                    zip.write((row + "\n").getBytes(StandardCharsets.UTF_8));
                }
            } catch (JSONException e) {
                throw new IOException(e);
            }
            zip.closeEntry();
        }

        void finish() throws IOException {
            zip.finish();
        }

        private static Object value(Cursor cursor, int column) throws JSONException {
            switch (cursor.getType(column)) {
                case Cursor.FIELD_TYPE_INTEGER:
                    return cursor.getLong(column);
                case Cursor.FIELD_TYPE_BLOB:
                    return new JSONObject().put(BYTES, Base64.encodeToString(cursor.getBlob(column), Base64.NO_WRAP));
                default:
                    return cursor.getString(column);
            }
        }
    }

    static final class Row {
        private final JSONObject json;

        private Row(JSONObject json) {
            this.json = json;
        }

        /** The values of these columns, to bind them to a statement. A column that is not there is null. */
        Object[] values(String... columns) {
            Object[] values = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                Object value = json.isNull(columns[i]) ? null : json.opt(columns[i]);
                values[i] = value instanceof JSONObject
                        ? Base64.decode(((JSONObject) value).optString(BYTES), Base64.DEFAULT) : value;
            }
            return values;
        }
    }

    interface Reader {
        void read(String table, Row row) throws IOException;
    }

    /** Fails if it is not a backup, or if it is of a newer version. */
    static void read(InputStream in, Reader reader) throws IOException {
        ZipInputStream zip = new ZipInputStream(in);
        ZipEntry entry = zip.getNextEntry();
        if (entry == null || !entry.getName().equals(INFO)) throw new IOException("Not a backup");
        try {
            JSONObject info = new JSONObject(lines(zip).readLine());
            if (!info.optString("app").equals("hinge") || info.getInt("format") > FORMAT) {
                throw new IOException("Another format");
            }
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (!name.endsWith(EXTENSION)) continue;
                String table = name.substring(0, name.length() - EXTENSION.length());
                BufferedReader lines = lines(zip);
                for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                    reader.read(table, new Row(new JSONObject(line)));
                }
            }
        } catch (JSONException | NullPointerException e) {
            throw new IOException("Damaged");
        }
    }

    /** Never closed, because that closes the ZIP. An entry ends as a file does, so it reads nothing of the next one. */
    private static BufferedReader lines(ZipInputStream zip) {
        return new BufferedReader(new InputStreamReader(zip, StandardCharsets.UTF_8));
    }
}
