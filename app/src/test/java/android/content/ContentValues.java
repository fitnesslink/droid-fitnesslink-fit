package android.content;

/**
 * Test-only stand-in for the class of the same name. Unit tests run against an android.jar whose
 * methods throw, and the session's database writes need something to fill in: this one keeps nothing.
 */
public final class ContentValues {
    public ContentValues() { }

    public ContentValues(int size) { }

    public void put(String key, String value) { }

    public void put(String key, Integer value) { }

    public void put(String key, Long value) { }

    public void put(String key, Double value) { }

    public void put(String key, Float value) { }

    public void put(String key, Boolean value) { }

    public void put(String key, byte[] value) { }

    public void putNull(String key) { }

    public int size() { return 0; }
}
