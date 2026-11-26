package in.aarya.encryptor.crypto;

/**
 * Receives progress updates while a file is being encrypted or decrypted.
 *
 * <p>It is called on the thread doing the work (not the Swing UI thread), once per 64 KB
 * segment. A UI must hand the numbers over to its own thread before touching components;
 * the app's {@code SwingWorker} does exactly that.
 */
@FunctionalInterface
public interface ProgressListener {

    /** A listener that ignores all updates; used when the caller passes {@code null}. */
    ProgressListener NONE = (bytesDone, totalBytes) -> { };

    /**
     * @param bytesDone  bytes of the input file processed so far
     * @param totalBytes size of the input file in bytes (may be 0 for an empty file)
     */
    void onProgress(long bytesDone, long totalBytes);
}
