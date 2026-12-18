package edu.hitsz.application;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import edu.hitsz.aircraftwar.R;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class AudioEngine implements SoundPlayer.Sink {
    private static final String GAME_OVER = "game_over";
    private final Context context;
    private final SoundPool pool;
    private final Map<String, Integer> effects = new HashMap<>();
    private final Set<Integer> loaded = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer music;
    private int musicId;
    private boolean enabled, active, released;

    public AudioEngine(Context context, boolean enabled) {
        this.context = context.getApplicationContext();
        this.enabled = enabled;
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        pool = new SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attributes).build();
        pool.setOnLoadCompleteListener((p, id, status) -> {
            if (!released && status == 0) loaded.add(id);
        });
        effects.put("get_supply", pool.load(context, R.raw.get_supply, 1));
        effects.put("bullet_hit", pool.load(context, R.raw.bullet_hit, 1));
        effects.put("bomb_explosion", pool.load(context, R.raw.bomb_explosion, 1));
        effects.put(GAME_OVER, pool.load(context, R.raw.game_over, 1));
        bind();
    }

    public void bind() { SoundPlayer.bind(this); }

    @Override public void play(String name) {
        // The results page plays this once, after pausing the battle audio.
        if (GAME_OVER.equals(name)) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> play(name));
            return;
        }
        if (active) playEffect(name);
    }

    private void playEffect(String name) {
        if (!enabled || released) return;
        Integer id = effects.get(name);
        if (id != null && loaded.contains(id)) pool.play(id, .6f, .6f, 1, 0, 1);
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) pause();
    }

    public void update(boolean boss) {
        if (released || !enabled) return;
        boolean resume = !active;
        active = true;
        int id = boss ? R.raw.bgm_boss : R.raw.bgm;
        boolean replace = id != musicId || (resume && music == null);
        if (replace) {
            releaseMusic();
            musicId = id;
            music = MediaPlayer.create(context, id);
            if (music != null) {
                music.setOnErrorListener((player, what, extra) -> {
                    if (music == player) releaseMusic();
                    Log.w("AircraftWar-Audio", "BGM playback failed: " + what + "/" + extra);
                    return true;
                });
                music.setLooping(true);
                music.setVolume(.4f, .4f);
            }
        }
        if (music != null && (resume || replace)) music.start();
    }

    public void pause() {
        if (released) return;
        active = false;
        main.removeCallbacksAndMessages(null);
        pool.autoPause();
        if (music != null && music.isPlaying()) music.pause();
    }

    public void finish() {
        pause();
        playEffect(GAME_OVER);
    }

    public void release() {
        if (released) return;
        pause();
        released = true;
        SoundPlayer.unbind(this);
        pool.release();
        releaseMusic();
    }

    private void releaseMusic() {
        if (music == null) return;
        music.release();
        music = null;
    }
}
