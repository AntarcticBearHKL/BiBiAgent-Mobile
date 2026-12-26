package com.biibiagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.audiofx.DynamicsProcessing;
import android.os.Build;
import android.util.Log;

/* JADX INFO: local playback EQ + loudness levelling for every video in the app. */
final class AudioFxController {
    static final int[] BANDS = {31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000};
    static final String[] PRESET_NAMES = {"默认", "流行", "摇滚", "人声", "低音", "电子", "古典"};
    private static final float[][] PRESETS = {
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
            {-1, 0, 1, 3, 4, 3, 1, 0, -1, -2},
            {4, 3, 1, -1, -2, 0, 2, 3, 4, 3},
            {-3, -2, 0, 2, 4, 4, 2, 1, 0, -1},
            {6, 5, 4, 2, 0, -1, -2, -2, -1, 0},
            {5, 4, 2, 0, -1, 1, 2, 4, 5, 4},
            {0, 0, 0, 0, 1, 2, 2, 1, 0, -1}
    };
    private static final String TAG = "BiiBiiAgentAudioFx";
    private static AudioFxController instance;

    private final Context context;
    private final SharedPreferences prefs;
    private final float[] gains = new float[BANDS.length];
    private boolean enabled;
    private boolean unify;
    private float unifyStrength;
    private float preamp;
    private int preset;
    private int sessionId;
    private DynamicsProcessing processing;
    private boolean available = true;

    private AudioFxController(Context context) {
        Context app = context.getApplicationContext();
        this.context = app != null ? app : context;
        this.prefs = NativeTheme.prefs(this.context);
        this.enabled = this.prefs.getBoolean("fx_enabled", false);
        this.unify = this.prefs.getBoolean("fx_unify", false);
        this.unifyStrength = this.prefs.getFloat("fx_strength", 0.55f);
        this.preamp = this.prefs.getFloat("fx_preamp", 0.0f);
        this.preset = this.prefs.getInt("fx_preset", 0);
        for (int i = 0; i < BANDS.length; i++) {
            this.gains[i] = this.prefs.getFloat("fx_gain_" + i, PRESETS[Math.max(0, Math.min(PRESETS.length - 1, this.preset))][i]);
        }
    }

    static synchronized AudioFxController get(Context context) {
        if (instance == null) {
            instance = new AudioFxController(context);
        }
        return instance;
    }

    synchronized int ensureSession(Context context) {
        if (this.sessionId == 0) {
            try {
                AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (audio != null) {
                    this.sessionId = audio.generateAudioSessionId();
                }
            } catch (Throwable th) {
                Log.w(TAG, "generate session failed", th);
            }
        }
        return this.sessionId;
    }

    /** Each player gets its own AudioTrack session; effects bind to the active one. */
    synchronized int newSession(Context context) {
        try {
            AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                return audio.generateAudioSessionId();
            }
        } catch (Throwable th) {
            Log.w(TAG, "generate session failed", th);
        }
        return 0;
    }

    synchronized void bind(int session) {
        if (session <= 0 || Build.VERSION.SDK_INT < 28) {
            return;
        }
        if (this.processing != null && this.sessionId == session) {
            apply();
            return;
        }
        release();
        this.sessionId = session;
        create();
    }

    private void create() {
        if (Build.VERSION.SDK_INT < 28) {
            return;
        }
        try {
            DynamicsProcessing.Config.Builder builder = new DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
                    true, BANDS.length, true, 3, false, 0, true);
            DynamicsProcessing.Eq eq = new DynamicsProcessing.Eq(true, true, BANDS.length);
            for (int i = 0; i < BANDS.length; i++) {
                eq.setBand(i, new DynamicsProcessing.EqBand(true, BANDS[i], this.gains[i]));
            }
            builder.setPreEqAllChannelsTo(eq);
            builder.setMbcAllChannelsTo(mbc());
            builder.setLimiterAllChannelsTo(new DynamicsProcessing.Limiter(true, true, 0, 1.0f, 60.0f, 10.0f, -1.0f, 0.0f));
            builder.setInputGainAllChannelsTo(inputGain());
            this.processing = new DynamicsProcessing(0, this.sessionId, builder.build());
            this.processing.setEnabled(this.enabled);
            this.available = true;
            Log.i(TAG, "DynamicsProcessing attached session=" + this.sessionId);
        } catch (Throwable th) {
            this.processing = null;
            this.available = false;
            Log.w(TAG, "DynamicsProcessing unavailable", th);
        }
    }

    private DynamicsProcessing.Mbc mbc() {
        DynamicsProcessing.Mbc mbc = new DynamicsProcessing.Mbc(true, this.unify, 3);
        float strength = Math.max(0.0f, Math.min(1.0f, this.unifyStrength));
        float ratio = 1.0f + (7.0f * strength);
        float threshold = -12.0f - (24.0f * strength);
        float postGain = 6.0f * strength;
        float[] cutoffs = {200.0f, 2000.0f, 20000.0f};
        for (int i = 0; i < 3; i++) {
            mbc.setBand(i, new DynamicsProcessing.MbcBand(this.unify, cutoffs[i],
                    5.0f, 120.0f, ratio, threshold, 0.5f, -80.0f, 1.0f, 0.0f, postGain));
        }
        return mbc;
    }

    private float inputGain() {
        return this.preamp + (this.unify ? 4.0f * Math.max(0.0f, Math.min(1.0f, this.unifyStrength)) : 0.0f);
    }

    synchronized void apply() {
        if (this.processing == null) {
            return;
        }
        try {
            for (int i = 0; i < BANDS.length; i++) {
                this.processing.setPreEqBandAllChannelsTo(i, new DynamicsProcessing.EqBand(true, BANDS[i], this.gains[i]));
            }
            this.processing.setMbcAllChannelsTo(mbc());
            this.processing.setInputGainAllChannelsTo(inputGain());
            this.processing.setEnabled(this.enabled);
        } catch (Throwable th) {
            Log.w(TAG, "apply failed", th);
        }
    }

    synchronized void setEnabled(boolean value) {
        this.enabled = value;
        this.prefs.edit().putBoolean("fx_enabled", value).apply();
        apply();
    }

    synchronized void setUnify(boolean value) {
        this.unify = value;
        this.prefs.edit().putBoolean("fx_unify", value).apply();
        apply();
    }

    synchronized void setUnifyStrength(float value) {
        this.unifyStrength = Math.max(0.0f, Math.min(1.0f, value));
        this.prefs.edit().putFloat("fx_strength", this.unifyStrength).apply();
        apply();
    }

    synchronized void setPreamp(float value) {
        this.preamp = Math.max(-6.0f, Math.min(6.0f, value));
        this.prefs.edit().putFloat("fx_preamp", this.preamp).apply();
        apply();
    }

    synchronized void setGain(int index, float value) {
        if (index < 0 || index >= BANDS.length) {
            return;
        }
        this.gains[index] = Math.max(-12.0f, Math.min(12.0f, value));
        this.preset = -1;
        this.prefs.edit().putFloat("fx_gain_" + index, this.gains[index]).putInt("fx_preset", -1).apply();
        apply();
    }

    synchronized void setPreset(int index) {
        this.preset = Math.max(0, Math.min(PRESETS.length - 1, index));
        System.arraycopy(PRESETS[this.preset], 0, this.gains, 0, this.gains.length);
        SharedPreferences.Editor editor = this.prefs.edit().putInt("fx_preset", this.preset);
        for (int i = 0; i < this.gains.length; i++) {
            editor.putFloat("fx_gain_" + i, this.gains[i]);
        }
        editor.apply();
        apply();
    }

    synchronized void reset() {
        this.preset = 0;
        System.arraycopy(PRESETS[0], 0, this.gains, 0, this.gains.length);
        this.preamp = 0.0f;
        this.unifyStrength = 0.55f;
        SharedPreferences.Editor editor = this.prefs.edit().putInt("fx_preset", 0).putFloat("fx_preamp", 0.0f).putFloat("fx_strength", 0.55f);
        for (int i = 0; i < this.gains.length; i++) {
            editor.putFloat("fx_gain_" + i, 0.0f);
        }
        editor.apply();
        apply();
    }

    synchronized void resetEqualizer() {
        this.preset = 0;
        System.arraycopy(PRESETS[0], 0, this.gains, 0, this.gains.length);
        SharedPreferences.Editor editor = this.prefs.edit().putInt("fx_preset", 0);
        for (int i = 0; i < this.gains.length; i++) {
            editor.putFloat("fx_gain_" + i, this.gains[i]);
        }
        editor.apply();
        apply();
    }

    synchronized float[] gains() {
        return (float[]) this.gains.clone();
    }

    synchronized boolean isEnabled() {
        return this.enabled;
    }

    synchronized boolean isUnify() {
        return this.unify;
    }

    synchronized float unifyStrength() {
        return this.unifyStrength;
    }

    synchronized float preamp() {
        return this.preamp;
    }

    synchronized int preset() {
        return this.preset;
    }

    synchronized boolean isAvailable() {
        return this.available;
    }

    synchronized String summary() {
        if (!this.enabled) {
            return "关闭";
        }
        String name = this.preset >= 0 && this.preset < PRESET_NAMES.length ? PRESET_NAMES[this.preset] : "自定义";
        return this.unify ? name + " · 统一" : name;
    }

    /* Frequency response in dB for the UI curve; log-frequency interpolation. */
    synchronized float[] response(float[] frequencies) {
        float[] out = new float[frequencies.length];
        float[] logBands = new float[BANDS.length];
        for (int i = 0; i < BANDS.length; i++) {
            logBands[i] = (float) Math.log10(BANDS[i]);
        }
        for (int i = 0; i < frequencies.length; i++) {
            float f = Math.max(20.0f, frequencies[i]);
            float lf = (float) Math.log10(f);
            if (lf <= logBands[0]) {
                out[i] = this.gains[0];
            } else if (lf >= logBands[BANDS.length - 1]) {
                out[i] = this.gains[BANDS.length - 1];
            } else {
                int hi = 1;
                while (hi < BANDS.length && logBands[hi] < lf) {
                    hi++;
                }
                int lo = hi - 1;
                float t = (lf - logBands[lo]) / (logBands[hi] - logBands[lo]);
                t = t * t * (3.0f - (2.0f * t));
                out[i] = this.gains[lo] + ((this.gains[hi] - this.gains[lo]) * t);
            }
        }
        return out;
    }

    synchronized void release() {
        if (this.processing != null) {
            try {
                this.processing.setEnabled(false);
                this.processing.release();
            } catch (Throwable th) {
                Log.w(TAG, "release failed", th);
            }
            this.processing = null;
        }
    }
}
