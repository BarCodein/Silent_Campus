package org.quietcampus.storage;

import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteConnection;

import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.*;

class MemorySnapshotTest {
    @Test
    void restoredMemoryDatabaseCanGrowAndSerializeAgain() throws Exception {
        byte[] snapshot;
        try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var sql = db.createStatement()) {
            sql.execute("PRAGMA temp_store=MEMORY");
            sql.execute("CREATE TABLE sample(id INTEGER PRIMARY KEY, data BLOB)");
            sql.execute("INSERT INTO sample VALUES (1, zeroblob(16))");
            snapshot = db.unwrap(SQLiteConnection.class).serialize("main");
        }
        try (var db = DriverManager.getConnection("jdbc:sqlite::memory:"); var sql = db.createStatement()) {
            sql.execute("PRAGMA temp_store=MEMORY");
            var sqlite = db.unwrap(SQLiteConnection.class);
            sqlite.deserialize("main", snapshot);
            sql.execute("INSERT INTO sample VALUES (2, zeroblob(131072))");
            var next = sqlite.serialize("main");
            assertTrue(next.length > snapshot.length);
            try (var rows = sql.executeQuery("SELECT count(*) FROM sample")) {
                assertTrue(rows.next());
                assertEquals(2, rows.getInt(1));
            }
        }
    }
}
