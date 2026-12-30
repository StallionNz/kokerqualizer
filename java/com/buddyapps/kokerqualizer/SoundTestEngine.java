package com.buddyapps.kokerqualizer;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Random;

public class SoundTestEngine {
    public static final int MODE_SINE = 0;
    public static final int MODE_SUB_SWEEP = 1;
    public static final int MODE_FULL_SWEEP = 2;
    public static final int MODE_PINK_NOISE = 3;

    public static final int CH_LEFT = -1;
    public static final int CH_BOTH = 0;
    public static final int CH_RIGHT = 1;

    public interface FreqCallback {
        void onCurrentFreq(float hz);
    }

    public interface ErrorCallback {
        void onError(String message);
    }

    public interface RouteCallback {
        void onRoute(String route);
    }

    public interface StopCallback {
        void onStopped();
    }

    private static final int FALLBACK_SAMPLE_RATE = 48000;
    private final int sampleRate;
    private final AudioManager audioManager;
    private final AudioAttributes audioAttributes;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean playing = false;
    private volatile int mode = MODE_SINE;
    private volatile float targetFreqHz = 50f;
    private volatile int channelMode = CH_BOTH;
    private volatile float volume = 0.55f;
    private volatile float duckGain = 1f;
    private volatile boolean pausedByFocus = false;
    private volatile boolean suppressFade = false;
    private volatile boolean abortFade = false;
    private volatile int runGen = 0;
    private volatile FreqCallback freqCallback;
    private volatile ErrorCallback errorCallback;
    private volatile RouteCallback routeCallback;
    private volatile StopCallback stopCallback;
    private volatile String lastError;
    private volatile Thread thread;

    public SoundTestEngine(Context context) {
        audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        // Batch 6: run at the device's native output rate (usually 48 kHz) instead of
        // forcing 44.1 kHz through the platform resampler, which can soften/alias
        // high-frequency test tones and sweeps.
        sampleRate = resolveNativeSampleRate(audioManager);
        audioAttributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
    }

    static int resolveNativeSampleRate(AudioManager manager) {
        try {
            if (manager != null) {
                String raw = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE);
                if (raw != null) {
                    int rate = Integer.parseInt(raw.trim());
                    if (rate >= 8000 && rate <= 192000) return rate;
                }
            }
        } catch (Throwable ignored) {}
        return FALLBACK_SAMPLE_RATE;
    }

    public int getSampleRate() { return sampleRate; }
    public void setMode(int mode) { this.mode = mode; }
    public int getMode() { return mode; }
    public void setTargetFreqHz(float hz) { this.targetFreqHz = Math.max(20f, Math.min(20000f, hz)); }
    public float getTargetFreqHz() { return targetFreqHz; }
    public void setChannelMode(int ch) { this.channelMode = ch; }
    public int getChannelMode() { return channelMode; }
    public void setVolume(float vol) { this.volume = Math.max(0.05f, Math.min(0.95f, vol)); }
    public float getVolume() { return volume; }
    public void setFreqCallback(FreqCallback cb) { this.freqCallback = cb; }
    public void setErrorCallback(ErrorCallback cb) { this.errorCallback = cb; }
    public void setRouteCallback(RouteCallback cb) { this.routeCallback = cb; }
    public void setStopCallback(StopCallback cb) { this.stopCallback = cb; }
    public void clearCallbacks() {
        freqCallback = null;
        errorCallback = null;
        routeCallback = null;
        stopCallback = null;
        mainHandler.removeCallbacksAndMessages(null);
    }
    public String getLastError() { return lastError; }
    public boolean isPlaying() { return playing; }

    public boolean start() {
        Thread fading = null;
        synchronized (this) {
            if (playing) return false;
            if (thread != null && thread.isAlive()) {
                abortFade = true;
                fading = thread;
            }
        }
        if (fading != null) {
            // Join outside the monitor: runLoop's finally takes it to clear the thread.
            try {
                fading.join(120);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this) {
            if (playing || (thread != null && thread.isAlive())) return false;
            lastError = null;
            duckGain = 1f;
            pausedByFocus = false;
            suppressFade = false;
            abortFade = false;
            runGen++;
            playing = true;
            thread = new Thread(this::runLoop, "KokerSoundTest");
            thread.start();
            return true;
        }
    }

    public void stop() {
        // Never join here: callers include the UI thread and the sleep-timer shutdown.
        // The audio loop exits after its current buffer and clears the thread reference.
        playing = false;
        pausedByFocus = false;
        runGen++;
    }

    /** Soft-knee clamp: linear to 0.9, then tanh knee asymptoting at 0.98 (no hard clip). */
    static double softClamp(double amp) {
        double a = Math.abs(amp);
        if (a <= 0.9) return amp;
        return Math.signum(amp) * (0.9 + 0.08 * Math.tanh((a - 0.9) / 0.08));
    }

    /** AudioTrack.write may accept only part of the buffer; loop until all shorts are queued. */
    private static void writeFully(AudioTrack track, short[] pcm) {
        int offset = 0;
        while (offset < pcm.length) {
            int written = track.write(pcm, offset, pcm.length - offset);
            if (written < 0) {
                throw new IllegalStateException("AudioTrack.write failed (code=" + written + ")");
            }
            if (written == 0) {
                throw new IllegalStateException("AudioTrack.write returned no audio frames");
            }
            offset += written;
        }
    }

    private void runLoop() {
        final int sampleRateHz = sampleRate;
        int minBuf = AudioTrack.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT);
        int bufBytes = Math.max(minBuf, 4096);
        AudioTrack track = null;
        AudioFocusRequest focusRequest = null;
        final Thread owner = Thread.currentThread();
        boolean hadError = false;
        try {
            if (audioManager == null) throw new IllegalStateException("Audio service unavailable");
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(audioAttributes)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(change -> {
                        if (owner != thread) return;
                        if (change == AudioManager.AUDIOFOCUS_LOSS) {
                            suppressFade = true;
                            stop();
                        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            pausedByFocus = true;
                            duckGain = 0f;
                        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                            duckGain = 0.2f;
                        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
                            pausedByFocus = false;
                            duckGain = 1f;
                        }
                    }, mainHandler)
                    .build();
            int focusResult = audioManager.requestAudioFocus(focusRequest);
            if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                throw new IllegalStateException("Audio focus request denied (result=" + focusResult + ")");
            }
            track = new AudioTrack.Builder()
                    .setAudioAttributes(audioAttributes)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRateHz)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();

            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioTrack was not initialized (state=" + track.getState() + ")");
            }

            int framesPerChunk = 1024;
            short[] pcm = new short[framesPerChunk * 2];
            double phase = 0.0;
            double sweepPos = 0.0;
            float env = 0f;
            Random rnd = new Random();

            // Paul Kellet pink noise state
            double b0 = 0, b1 = 0, b2 = 0, b3 = 0, b4 = 0, b5 = 0, b6 = 0;

            track.play();
            long lastReportMs = 0;
            String lastReportedRoute = null;

            while (playing) {
                int m = mode;
                int ch = channelMode;
                float vol = pausedByFocus ? 0f : volume * duckGain;
                float freq = targetFreqHz;

                for (int i = 0; i < framesPerChunk; i++) {
                    env = Math.min(1f, env + 0.002f); // smooth clickless fade-in
                    double sample;

                    if (m == MODE_PINK_NOISE) {
                        double white = rnd.nextDouble() * 2.0 - 1.0;
                        b0 = 0.99886 * b0 + white * 0.0555179;
                        b1 = 0.99332 * b1 + white * 0.0750759;
                        b2 = 0.96900 * b2 + white * 0.1538520;
                        b3 = 0.86650 * b3 + white * 0.3104856;
                        b4 = 0.55000 * b4 + white * 0.5329522;
                        b5 = -0.7616 * b5 - white * 0.0168980;
                        sample = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11;
                        b6 = white * 0.115926;
                    } else {
                        if (m == MODE_SUB_SWEEP) {
                            sweepPos += 1.0 / (sampleRateHz * 6.0); // 6 sec sweep 20..120 Hz
                            if (sweepPos >= 1.0) sweepPos -= 1.0;
                            freq = (float) (20.0 * Math.pow(120.0 / 20.0, sweepPos));
                        } else if (m == MODE_FULL_SWEEP) {
                            sweepPos += 1.0 / (sampleRateHz * 10.0); // 10 sec sweep 20..16000 Hz
                            if (sweepPos >= 1.0) sweepPos -= 1.0;
                            freq = (float) (20.0 * Math.pow(16000.0 / 20.0, sweepPos));
                        }
                        phase += (2.0 * Math.PI * freq) / sampleRateHz;
                        if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI;
                        sample = Math.sin(phase);
                    }

                    double amp = sample * vol * env;
                    amp = softClamp(amp);
                    short val = (short) (amp * 32767.0);
                    pcm[i * 2] = (ch == CH_RIGHT) ? 0 : val;
                    pcm[i * 2 + 1] = (ch == CH_LEFT) ? 0 : val;
                }

                writeFully(track, pcm);

                long now = System.currentTimeMillis();
                if (now - lastReportMs > 90) {
                    lastReportMs = now;
                    RouteCallback routeCb = routeCallback;
                    if (routeCb != null) {
                        String route = describeRoutedDevice(track.getRoutedDevice());
                        if (!route.equals(lastReportedRoute)) {
                            lastReportedRoute = route;
                            final int gen = runGen;
                            mainHandler.post(() -> {
                                if (gen != runGen) return;
                                try { routeCb.onRoute(route); } catch (Throwable ignored) {}
                            });
                        }
                    }
                    FreqCallback cb = freqCallback;
                    if (cb != null) {
                        final float reportHz = freq;
                        final int gen = runGen;
                        mainHandler.post(() -> {
                            if (gen != runGen) return;
                            try { cb.onCurrentFreq(reportHz); } catch (Throwable ignored) {}
                        });
                    }
                }
            }
            if (track != null && !suppressFade) {
                // Four fresh buffers continue the live oscillator. Do not replay pcm[i] *= g.
                int fadeFrames = 512;
                short[] fadePcm = new short[fadeFrames * 2];
                for (int step = 1; step <= 4; step++) {
                    if (abortFade) break;
                    float envFade = 1f - (step / 4f);
                    int m = mode;
                    int ch = channelMode;
                    float vol = (pausedByFocus ? 0f : volume * duckGain) * envFade;
                    float freq = targetFreqHz;
                    for (int i = 0; i < fadeFrames; i++) {
                        double sample;
                        if (m == MODE_PINK_NOISE) {
                            double white = rnd.nextDouble() * 2.0 - 1.0;
                            b0 = 0.99886 * b0 + white * 0.0555179;
                            b1 = 0.99332 * b1 + white * 0.0750759;
                            b2 = 0.96900 * b2 + white * 0.1538520;
                            b3 = 0.86650 * b3 + white * 0.3104856;
                            b4 = 0.55000 * b4 + white * 0.5329522;
                            b5 = -0.7616 * b5 - white * 0.0168980;
                            sample = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11;
                            b6 = white * 0.115926;
                        } else {
                            if (m == MODE_SUB_SWEEP) {
                                sweepPos += 1.0 / (sampleRateHz * 6.0);
                                if (sweepPos >= 1.0) sweepPos -= 1.0;
                                freq = (float) (20.0 * Math.pow(120.0 / 20.0, sweepPos));
                            } else if (m == MODE_FULL_SWEEP) {
                                sweepPos += 1.0 / (sampleRateHz * 10.0);
                                if (sweepPos >= 1.0) sweepPos -= 1.0;
                                freq = (float) (20.0 * Math.pow(16000.0 / 20.0, sweepPos));
                            }
                            phase += (2.0 * Math.PI * freq) / sampleRateHz;
                            if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI;
                            sample = Math.sin(phase);
                        }
                        double amp = Math.max(-0.98, Math.min(0.98, sample * vol));
                        short val = (short) (amp * 32767.0);
                        fadePcm[i * 2] = (ch == CH_RIGHT) ? 0 : val;
                        fadePcm[i * 2 + 1] = (ch == CH_LEFT) ? 0 : val;
                    }
                    try { writeFully(track, fadePcm); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            hadError = true;
            String detail = t.getMessage();
            final String errMsg = "Audio output failed: " + (detail == null || detail.trim().isEmpty()
                    ? t.getClass().getSimpleName() : detail);
            lastError = errMsg;
            final ErrorCallback cb = errorCallback;
            if (cb != null) {
                final int gen = runGen;
                mainHandler.post(() -> {
                    if (gen != runGen) return;
                    try { cb.onError(errMsg); } catch (Throwable ignored) {}
                });
            }
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Throwable ignored) {}
                try { track.release(); } catch (Throwable ignored) {}
            }
            if (audioManager != null && focusRequest != null) {
                try { audioManager.abandonAudioFocusRequest(focusRequest); } catch (Throwable ignored) {}
            }
            duckGain = 1f;
            playing = false;
            synchronized (SoundTestEngine.this) {
                if (Thread.currentThread() == thread) thread = null;
            }
            if (!hadError) {
                final StopCallback scb = stopCallback;
                if (scb != null) {
                    final int gen = runGen;
                    mainHandler.post(() -> {
                        if (gen != runGen) return;
                        if (!playing) {
                            try { scb.onStopped(); } catch (Throwable ignored) {}
                        }
                    });
                }
            }
        }
    }

    private static String describeRoutedDevice(AudioDeviceInfo device) {
        if (device == null) return "No routed device reported";
        CharSequence name = device.getProductName();
        String product = name == null ? "" : name.toString().trim();
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "Phone speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "Phone earpiece";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_BLE_SPEAKER:
                return product.isEmpty() ? "Bluetooth device" : "Bluetooth: " + product;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "Wired headphones";
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB audio";
            default: return product.isEmpty() ? "Audio device type " + device.getType() : product;
        }
    }
}
