package android.os;

/**
 * Test-only stand-in for the class of the same name. Unit tests run against an android.jar whose
 * methods throw, and the session view model needs an uptime clock.
 */
public final class SystemClock {
    private SystemClock() { }

    public static long elapsedRealtime() { return System.nanoTime() / 1_000_000L; }

    public static long uptimeMillis() { return elapsedRealtime(); }
}
