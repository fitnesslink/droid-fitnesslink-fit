package android.os;

/**
 * Test-only stand-in for the class of the same name. Unit tests run against an android.jar whose
 * methods throw, and the session view model needs a main looper to exist.
 */
public final class Looper {
    private static final Looper MAIN = new Looper();

    private Looper() { }

    public static Looper getMainLooper() { return MAIN; }

    public static Looper myLooper() { return MAIN; }

    public Thread getThread() { return Thread.currentThread(); }
}
