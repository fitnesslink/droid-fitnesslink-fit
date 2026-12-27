package android.os;

import java.util.ArrayDeque;

/**
 * Test-only stand-in for the class of the same name. Unit tests run against an android.jar whose
 * methods throw, and the session view model needs somewhere to post to.
 */
public class Handler {
    public interface Callback {
        boolean handleMessage(Message msg);
    }

    private static final ArrayDeque<Runnable> QUEUE = new ArrayDeque<>();

    public Handler() { }

    public Handler(Looper looper) { }

    public Handler(Looper looper, Callback callback) { }

    public Handler(Looper looper, Callback callback, boolean async) { }

    public final Looper getLooper() { return Looper.getMainLooper(); }

    /** Runs everything posted so far, and what that posts: one turn of the main loop. */
    public static void drain() {
        Runnable next;
        while ((next = poll()) != null) next.run();
    }

    private static synchronized Runnable poll() { return QUEUE.poll(); }

    public static synchronized void clear() { QUEUE.clear(); }

    public final boolean post(Runnable r) {
        synchronized (Handler.class) { QUEUE.add(r); }
        return true;
    }

    /** Dropped: tests move time by hand. */
    public final boolean postDelayed(Runnable r, long delayMillis) { return true; }

    public final void removeCallbacks(Runnable r) {
        synchronized (Handler.class) { QUEUE.remove(r); }
    }
}
