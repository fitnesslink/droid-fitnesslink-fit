package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;
import java.lang.reflect.Proxy;

/**
 * Test-only stand-in for the class of the same name. Unit tests run against an android.jar whose
 * methods throw, and the session view model needs a database: this one is always empty and forgets every write.
 */
public final class SQLiteDatabase {
    public interface CursorFactory { }

    public static final int CONFLICT_REPLACE = 5;
    public static final int CONFLICT_IGNORE = 4;

    private SQLiteDatabase() { }

    public static SQLiteDatabase create(CursorFactory factory) { return new SQLiteDatabase(); }

    public void execSQL(String sql) { }

    public void execSQL(String sql, Object[] bindArgs) { }

    public Cursor rawQuery(String sql, String[] selectionArgs) { return empty(); }

    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy) { return empty(); }

    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy, String limit) { return empty(); }

    public long insert(String table, String nullColumnHack, ContentValues values) { return 1; }

    public long insertWithOnConflict(String table, String nullColumnHack, ContentValues values, int conflict) { return 1; }

    public int update(String table, ContentValues values, String where, String[] args) { return 0; }

    public int delete(String table, String where, String[] args) { return 0; }

    public void beginTransaction() { }

    public void setTransactionSuccessful() { }

    public void endTransaction() { }

    private static Cursor empty() {
        return (Cursor) Proxy.newProxyInstance(SQLiteDatabase.class.getClassLoader(), new Class<?>[] {Cursor.class}, (proxy, method, args) -> {
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            if (type == double.class) return 0.0;
            return null;
        });
    }
}
