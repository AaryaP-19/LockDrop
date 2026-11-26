package in.aarya.encryptor.ui;

import in.aarya.encryptor.crypto.FileCipher;
import in.aarya.encryptor.crypto.ProgressListener;

import javax.swing.SwingWorker;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

/**
 * Runs one encryption or decryption on a background thread.
 *
 * <p><b>Why a background thread?</b> Swing has a single UI thread (the Event Dispatch Thread,
 * EDT) that paints the window and handles clicks. Encrypting a large file directly on it
 * would freeze the window until it finished. {@link SwingWorker} runs
 * {@link #doInBackground()} on a separate thread and calls {@link #process} and
 * {@link #done()} back on the EDT, where it is safe to update the UI.
 *
 * <p><b>Why not {@code SwingWorker.cancel(true)}?</b> That calls {@code done()} immediately,
 * while the background thread may still be deleting its temporary file. Instead,
 * {@link #requestCancel()} only interrupts the thread; {@code FileCipher} notices between
 * segments, cleans up and throws {@code InterruptedException}, and only then does
 * {@code done()} run. So the UI always reports what really happened.
 */
final class CipherWorker extends SwingWorker<Void, long[]> {

    enum Operation { ENCRYPT, DECRYPT }

    /** Callbacks to the window. All of them are called on the EDT. */
    interface Listener {
        void progress(long bytesDone, long totalBytes);

        void succeeded();

        void cancelled();

        void failed(Throwable error);
    }

    private final Operation operation;
    private final Path input;
    private final Path output;
    private final char[] password;
    private final Listener listener;

    // "lock" guards "runner" and "cancelRequested", which are used by two threads: the EDT
    // (Cancel button) and the worker thread. Without synchronisation, one thread may not see
    // the other's changes.
    private final Object lock = new Object();
    private Thread runner;
    private boolean cancelRequested;

    private int lastPercent = -1; // only used on the worker thread

    /**
     * @param password the worker takes ownership of this array and wipes it when finished
     */
    CipherWorker(Operation operation, Path input, Path output, char[] password, Listener listener) {
        this.operation = operation;
        this.input = input;
        this.output = output;
        this.password = password;
        this.listener = listener;
    }

    Operation operation() {
        return operation;
    }

    /** Asks the running operation to stop. Safe to call from the EDT at any time. */
    void requestCancel() {
        synchronized (lock) {
            cancelRequested = true;
            if (runner != null) {
                runner.interrupt();
            }
        }
    }

    @Override
    protected Void doInBackground() throws Exception {
        try {
            synchronized (lock) {
                if (cancelRequested) {
                    throw new InterruptedException("Cancelled before starting");
                }
                runner = Thread.currentThread();
            }
            ProgressListener progress = this::reportProgress;
            if (operation == Operation.ENCRYPT) {
                FileCipher.encrypt(input, output, password, progress);
            } else {
                FileCipher.decrypt(input, output, password, progress);
            }
            return null;
        } finally {
            // Wipe the password copy as soon as it's no longer needed, whatever happened.
            Arrays.fill(password, '\0');
            synchronized (lock) {
                runner = null;
            }
            // A cancel that arrived just after the work finished must not leave the interrupt
            // flag set on SwingWorker's (reused) pool thread.
            Thread.interrupted();
        }
    }

    /** Called on the worker thread for every 64 KB segment. */
    private void reportProgress(long done, long total) {
        // publish() hands values over to the EDT. Only send when the percentage changes: a
        // 4 GB file has 65,000 segments, and the UI needs at most 100 updates.
        int percent = total <= 0 ? 100 : (int) Math.min(100, done * 100 / total);
        if (percent != lastPercent) {
            lastPercent = percent;
            publish(new long[] {done, total});
        }
    }

    @Override
    protected void process(List<long[]> chunks) {
        // Swing may bundle several publish() calls into one; only the newest value matters.
        long[] latest = chunks.get(chunks.size() - 1);
        listener.progress(latest[0], latest[1]);
    }

    @Override
    protected void done() {
        try {
            get(); // re-throws whatever doInBackground() threw, wrapped in ExecutionException
            listener.succeeded();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof InterruptedException) {
                listener.cancelled();
            } else {
                listener.failed(cause);
            }
        } catch (CancellationException e) {
            listener.cancelled(); // only if someone calls SwingWorker.cancel() directly
        } catch (InterruptedException e) {
            // get() doesn't wait inside done() (the work is already finished), so this is not
            // expected. Restore the flag, as is the convention, and report it.
            Thread.currentThread().interrupt();
            listener.failed(e);
        }
    }
}
