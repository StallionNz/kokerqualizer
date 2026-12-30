package com.buddyapps.kokerqualizer;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

/**
 * One-shot measurement run: play pink noise, listen on the microphone, hand back a curve.
 *
 * <p>This owns its threads for the same reason {@code SoundTestEngine} does — it is real-time audio,
 * not queued work, so it does not go through {@code KokerWork}. Playback runs on its own writer
 * thread because a blocking {@code AudioTrack.write()} would otherwise stall the recording loop and
 * overrun the microphone buffer. The recording loop reads one FFT frame at a time, skips the first
 * few frames while the speaker and any automatic gain control settle, and analyses the rest.
 *
 * <p>Only {@link MeasurementAnalyzer} decides what the recording means; this class only moves audio
 * and reports progress. Short microphone reads are accumulated until they fill one FFT frame, so a
 * read smaller than {@link MeasurementAnalyzer#FFT_SIZE} is not thrown away. Every callback is
 * delivered on the main thread, and a cancelled run never delivers a result. No audio is written
 * anywhere.
 */
public final class MicMeasurementSession {

    public interface Listener {
        /** @param stage one of the {@code STAGE_*} constants */
        void onProgress(int percent, int stage);

        void onResult(MeasurementAnalyzer.Result result);

        /** @param code one of the {@code ERROR_*} constants */
        void onError(int code);
    }

    public static final int STAGE_STARTING = 0;
    public static final int STAGE_PLAYING = 1;
    public static final int STAGE_ANALYZING = 2;
    public static final int STAGE_DONE = 3;

    public static final int ERROR_PERMISSION = 1;
    public static final int ERROR_RECORDER = 2;
    public static final int ERROR_TRACK = 3;
    public static final int ERROR_UNKNOWN = 4;
    public static final int ERROR_FOCUS = 5;

    private static final int SAMPLE_RATE = 44100;
    private static final int FALLBACK_SAMPLE_RATE = 48000;
    private static final int MAX_ZERO_READS = 100;
    private static final int DURATION_MS = 6000;
    private static final int SKIP_FRAMES = 10;
    private static final int MAX_FRAMES = 120;
    private static final float PLAY_AMPLITUDE = 0.6f;
    private static final int PCM_RAIL = 32000;

    private final Context appCtx;
    private final AudioManager audioManager;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile boolean running = false;
    private volatile boolean playing = false;
    private volatile boolean cancelled = false;
    private volatile boolean stimulusFailed = false;
    private volatile int runId = 0;
    private volatile Listener listener;
    private Thread thread;

    public MicMeasurementSession(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        this.audioManager = (AudioManager) this.appCtx.getSystemService(Context.AUDIO_SERVICE);
    }

    public boolean isRunning() {
        return running;
    }

    /** True while the pink-noise stimulus is writing; the mic capture window is running too. */
    public boolean isPlaying() {
        return playing;
    }

    /**
     * Start a run. Returns false when a run is already in progress or the microphone permission is
     * missing; in the permission case {@link Listener#onError(int)} is delivered with
     * {@link #ERROR_PERMISSION}.
     */
    public synchronized boolean start(Listener l) {
        if (running || l == null) return false;
        if (appCtx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            final Listener target = l;
            main.post(() -> target.onError(ERROR_PERMISSION));
            return false;
        }
        listener = l;
        cancelled = false;
        stimulusFailed = false;
        final int myRunId = ++runId;
        running = true;
        thread = new Thread(() -> run(myRunId), "koker-measure");
        thread.start();
        return true;
    }

    /**
     * Ask the run to stop. Never joins: the run releases its own audio objects after the current
     * buffer, so this is safe from the UI thread and from {@code onPause}.
     */
    public synchronized void stop() {
        cancelled = true;
        playing = false;
        listener = null;
    }

    private void run(final int myRunId) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        AudioRecord record = null;
        AudioTrack track = null;
        AudioFocusRequest focusRequest = null;
        Thread writer = null;
        try {
            // Inside the try so the finally block still clears running when stop() wins the race.
            if (cancelled || myRunId != runId) return;
            if (appCtx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                fail(ERROR_PERMISSION, myRunId);
                return;
            }
            AudioAttributes mediaAttrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            if (audioManager != null) {
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(mediaAttrs)
                        .setAcceptsDelayedFocusGain(false)
                        .setOnAudioFocusChangeListener(change -> {
                            if (change == AudioManager.AUDIOFOCUS_LOSS
                                    || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                failFromFocusLoss(myRunId);
                            }
                        }, main)
                        .build();
                if (audioManager.requestAudioFocus(focusRequest)
                        != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    fail(ERROR_FOCUS, myRunId);
                    return;
                }
            }

            boolean preferUnprocessed = audioManager != null
                    && "true".equals(audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
            int[] rates = new int[]{SAMPLE_RATE, FALLBACK_SAMPLE_RATE};
            int[] sources = preferUnprocessed
                    ? new int[]{MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC}
                    : new int[]{MediaRecorder.AudioSource.MIC};
            int sampleRate = SAMPLE_RATE;

            outer:
            for (int r : rates) {
                int minRecord = AudioRecord.getMinBufferSize(
                        r, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minRecord <= 0) continue;
                int recordBuffer = Math.max(minRecord * 2, MeasurementAnalyzer.FFT_SIZE * 2 * 6);
                for (int src : sources) {
                    AudioRecord candidate = null;
                    try {
                        candidate = new AudioRecord(src, r,
                                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, recordBuffer);
                        if (candidate.getState() == AudioRecord.STATE_INITIALIZED) {
                            record = candidate;
                            sampleRate = r;
                            break outer;
                        }
                    } catch (Throwable ignored) {}
                    if (candidate != null) {
                        try { candidate.release(); } catch (Throwable ignored) {}
                    }
                }
            }
            if (record == null) {
                fail(ERROR_RECORDER, myRunId);
                return;
            }

            int minTrack = AudioTrack.getMinBufferSize(
                    sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            if (minTrack <= 0) {
                fail(ERROR_TRACK, myRunId);
                return;
            }
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minTrack, 8192))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                fail(ERROR_TRACK, myRunId);
                return;
            }

            final AudioTrack out = track;
            // AudioTrack.write() only queues data until playback has been started.
            // Starting the writer without play() records silence during the measurement.
            track.play();
            playing = true;
            writer = new Thread(() -> writeStimulus(out, myRunId), "koker-measure-out");
            writer.start();
            record.startRecording();
            postProgress(0, STAGE_PLAYING, myRunId);

            short[] buffer = new short[MeasurementAnalyzer.FFT_SIZE];
            float[][] spectra = new float[MAX_FRAMES][];
            MeasurementAnalyzer.PcmFramer framer = new MeasurementAnalyzer.PcmFramer();
            int frames = 0;
            int skipped = 0;
            int zeroReads = 0;
            long clipped = 0;
            long total = 0;
            long startMs = SystemClock.elapsedRealtime();
            long endMs = startMs + DURATION_MS;

            while (!cancelled && myRunId == runId && frames < MAX_FRAMES && SystemClock.elapsedRealtime() < endMs) {
                if (stimulusFailed) {
                    fail(ERROR_TRACK, myRunId);
                    return;
                }
                int read = record.read(buffer, 0, buffer.length);
                if (stimulusFailed) {
                    fail(ERROR_TRACK, myRunId);
                    return;
                }
                if (read < 0) {
                    fail(ERROR_RECORDER, myRunId);
                    return;
                }
                if (read == 0) {
                    if (++zeroReads >= MAX_ZERO_READS) {
                        fail(ERROR_RECORDER, myRunId);
                        return;
                    }
                    SystemClock.sleep(5);
                    continue;
                }
                zeroReads = 0;
                for (int i = 0; i < read; i++) {
                    if (Math.abs((int) buffer[i]) >= PCM_RAIL) clipped++;
                }
                total += read;
                for (short[] frame : framer.append(buffer, read)) {
                    if (skipped < SKIP_FRAMES) {
                        skipped++;
                        continue;
                    }
                    if (frames >= MAX_FRAMES) break;
                    spectra[frames] = MeasurementAnalyzer.powerSpectrum(frame, 0);
                    frames++;
                }
                long elapsed = SystemClock.elapsedRealtime() - startMs;
                postProgress((int) Math.min(99L, 100L * elapsed / DURATION_MS), STAGE_PLAYING, myRunId);
            }

            if (cancelled || myRunId != runId) return;
            if (stimulusFailed) {
                fail(ERROR_TRACK, myRunId);
                return;
            }
            postProgress(100, STAGE_ANALYZING, myRunId);

            float[][] captured = new float[frames][];
            System.arraycopy(spectra, 0, captured, 0, frames);
            float clippingRatio = total > 0 ? (float) ((double) clipped / (double) total) : 0f;
            MeasurementAnalyzer.Result result = MeasurementAnalyzer.analyze(
                    captured, sampleRate, EqStore.ISO_CENTERS, clippingRatio);
            if (cancelled || myRunId != runId) return;
            if (stimulusFailed) {
                fail(ERROR_TRACK, myRunId);
                return;
            }
            postResult(result, myRunId);
        } catch (SecurityException se) {
            fail(ERROR_PERMISSION, myRunId);
        } catch (Throwable t) {
            KokerLog.w("MicMeasurementSession", "measurement run failed", t);
            fail(ERROR_UNKNOWN, myRunId);
        } finally {
            playing = false;
            if (track != null) {
                // Stop/flush before joining writer so a blocked AudioTrack.write() unblocks promptly.
                try { track.pause(); } catch (Throwable ignored) {}
                try { track.flush(); } catch (Throwable ignored) {}
                try { track.stop(); } catch (Throwable ignored) {}
            }
            if (writer != null) {
                try {
                    writer.join(1500);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (record != null) {
                try { record.stop(); } catch (Throwable ignored) {}
                try { record.release(); } catch (Throwable ignored) {}
            }
            if (track != null && (writer == null || !writer.isAlive())) {
                try { track.release(); } catch (Throwable ignored) {}
            }
            if (audioManager != null && focusRequest != null) {
                try { audioManager.abandonAudioFocusRequest(focusRequest); } catch (Throwable ignored) {}
            }
            synchronized (MicMeasurementSession.this) {
                running = false;
                if (Thread.currentThread() == thread) thread = null;
            }
        }
    }

    private void writeStimulus(AudioTrack track, final int myRunId) {
        short[] pcm = new short[1024 * 2];
        MeasurementAnalyzer.PinkNoise pink = new MeasurementAnalyzer.PinkNoise();
        while (playing && !cancelled && myRunId == runId) {
            for (int i = 0; i < 1024; i++) {
                short v = (short) (pink.next() * PLAY_AMPLITUDE * 32767f);
                pcm[i * 2] = v;
                pcm[i * 2 + 1] = v;
            }
            int offset = 0;
            while (offset < pcm.length && playing && !cancelled && myRunId == runId) {
                int remaining = pcm.length - offset;
                try {
                    int written = track.write(pcm, offset, remaining);
                    if (written <= 0 || written > remaining) {
                        if (playing && !cancelled && myRunId == runId) {
                            stimulusFailed = true;
                            KokerLog.w("MicMeasurementSession",
                                    "pink-noise AudioTrack.write returned " + written + " of " + remaining);
                        }
                        return;
                    }
                    offset += written;
                } catch (Throwable t) {
                    if (playing && !cancelled && myRunId == runId) {
                        stimulusFailed = true;
                        KokerLog.w("MicMeasurementSession", "pink-noise AudioTrack.write failed", t);
                    }
                    return;
                }
            }
            if (offset < pcm.length && playing && !cancelled && myRunId == runId) {
                stimulusFailed = true;
                KokerLog.w("MicMeasurementSession", "pink-noise writer stopped before a full buffer was queued");
                return;
            }
        }
    }

    private void failFromFocusLoss(final int myRunId) {
        final Listener l;
        synchronized (this) {
            if (cancelled || myRunId != runId) return;
            l = listener;
            if (l == null) return;
            listener = null;
            cancelled = true;
            playing = false;
        }
        l.onError(ERROR_FOCUS);
    }

    private void postProgress(int percent, int stage, final int myRunId) {
        final Listener l = listener;
        if (l == null || cancelled || myRunId != runId) return;
        final int p = Math.max(0, Math.min(100, percent));
        main.post(() -> {
            if (myRunId != runId) return;
            if (!cancelled && listener == l) l.onProgress(p, stage);
        });
    }

    private void postResult(MeasurementAnalyzer.Result result, final int myRunId) {
        final Listener l;
        synchronized (this) {
            if (cancelled || myRunId != runId) return;
            l = listener;
            listener = null;
        }
        if (l == null) return;
        main.post(() -> {
            // stop() cannot retract a runnable already queued; don't apply a result the user cancelled
            // or from an earlier run after a new run has started.
            if (myRunId != runId) return;
            if (!cancelled) l.onResult(result);
        });
    }

    private void fail(int code, final int myRunId) {
        final Listener l;
        synchronized (this) {
            if (cancelled || myRunId != runId) return;
            l = listener;
            listener = null;
        }
        if (l == null) return;
        main.post(() -> {
            if (myRunId != runId) return;
            if (!cancelled) l.onError(code);
        });
    }
}
