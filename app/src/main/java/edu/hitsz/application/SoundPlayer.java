package edu.hitsz.application;

/** Small port to keep the reused prop classes independent of the audio platform. */
public final class SoundPlayer {
    public interface Sink { void play(String name); }
    private static volatile Sink sink;
    public static synchronized void bind(Sink target) { sink = target; }
    public static synchronized void unbind(Sink target) { if (sink == target) sink = null; }
    public static void playOnce(String path) {
        Sink current = sink;
        if (current != null) current.play(path.substring(path.lastIndexOf('/') + 1).replace(".wav", ""));
    }
    private SoundPlayer() {}
}
