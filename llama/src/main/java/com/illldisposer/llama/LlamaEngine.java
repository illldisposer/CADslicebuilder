package com.illldisposer.llama;

/** CADslicebuilder / Cadi: on-device GGUF language model via llama.cpp. Not thread-safe across sessions. */
public final class LlamaEngine implements AutoCloseable {
    static {
        System.loadLibrary("cadi_llama");
    }

    /** Receives generated text pieces; return false to stop generation. */
    public interface TokenCallback {
        boolean onToken(String piece);
    }

    private long handle;
    private final String path;

    private LlamaEngine(long handle, String path) {
        this.handle = handle;
        this.path = path;
    }

    /** Loads a GGUF model. Throws when the file cannot be loaded. */
    public static LlamaEngine load(String path, int contextSize, int threads) {
        long h = nativeLoad(path, contextSize, threads);
        if (h == 0) throw new IllegalStateException("Modell konnte nicht geladen werden: " + path);
        return new LlamaEngine(h, path);
    }

    public String getPath() { return path; }

    /** Formats chat messages with the model's own template (ChatML fallback). */
    public synchronized String format(String[] roles, String[] contents) {
        return nativeFormat(handle, roles, contents);
    }

    public String generate(String prompt, int maxTokens, float temperature, TokenCallback callback) {
        long h = handle;
        if (h == 0) return "";
        return nativeGenerate(h, prompt, maxTokens, temperature, callback);
    }

    public void stop() {
        long h = handle;
        if (h != 0) nativeStop(h);
    }

    @Override
    public synchronized void close() {
        if (handle != 0) {
            nativeFree(handle);
            handle = 0;
        }
    }

    private static native long nativeLoad(String path, int contextSize, int threads);
    private static native void nativeFree(long handle);
    private static native void nativeStop(long handle);
    private static native String nativeFormat(long handle, String[] roles, String[] contents);
    private static native String nativeGenerate(long handle, String prompt, int maxTokens, float temperature, TokenCallback callback);
}
