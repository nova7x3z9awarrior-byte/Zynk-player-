package com.nexaplay.video;

import android.content.Context;
import android.net.Uri;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.DataReader;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.text.Cue;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.extractor.DefaultExtractorInput;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.Extractor;
import androidx.media3.extractor.ExtractorInput;
import androidx.media3.extractor.ExtractorOutput;
import androidx.media3.extractor.PositionHolder;
import androidx.media3.extractor.SeekMap;
import androidx.media3.extractor.TrackOutput;
import androidx.media3.extractor.text.CueDecoder;
import androidx.media3.extractor.text.CuesWithTiming;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@UnstableApi
public final class EmbeddedSubtitleExtractor {

    public static final class ExtractedTrack {
        public final int ordinal;
        public final int containerTrackId;
        public String language = "";
        public String label = "";
        public String mimeType = "";
        public boolean isBitmap = false;
        private final ArrayList<SubtitleCueParser.Cue> cues = new ArrayList<>();

        ExtractedTrack(int ordinal, int containerTrackId) {
            this.ordinal = ordinal;
            this.containerTrackId = containerTrackId;
        }

        public synchronized void addCue(@NonNull SubtitleCueParser.Cue cue) {
            if (cue.text == null || cue.text.isEmpty() || cue.endMs <= cue.startMs) return;
            int n = cues.size();
            if (n == 0 || cue.startMs >= cues.get(n - 1).startMs) {
                cues.add(cue);
                return;
            }
            int pos = n - 1;
            while (pos > 0 && cues.get(pos - 1).startMs > cue.startMs) {
                pos--;
            }
            cues.add(pos, cue);
        }

        public synchronized int getCueCount() {
            return cues.size();
        }

        @Nullable
        public synchronized String findActiveText(long timeMs) {
            return SubtitleCueParser.findActiveText(cues, timeMs);
        }
    }

    public interface Listener {
        void onTracksDiscovered(@NonNull List<ExtractedTrack> textTracks);
        void onExtractionCompleted(@NonNull List<ExtractedTrack> textTracks);
    }

    public static final class ExtractionHandle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);
        public void cancel() {
            cancelled.set(true);
        }
        public boolean isCancelled() {
            return cancelled.get();
        }
    }

    private static final ExecutorService EXTRACTOR_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NexaSubExtractor");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private EmbeddedSubtitleExtractor() {}

    @NonNull
    public static ExtractionHandle extractAsync(
            @NonNull Context ctx,
            @NonNull String playPath,
            @NonNull Listener listener) {
        final Context appCtx = ctx.getApplicationContext();
        final ExtractionHandle handle = new ExtractionHandle();
        EXTRACTOR_EXEC.execute(() -> {
            if (handle.isCancelled()) return;
            List<ExtractedTrack> tracks = extractBlocking(appCtx, playPath, handle, listener);
            if (!handle.isCancelled()) {
                listener.onExtractionCompleted(tracks);
            }
        });
        return handle;
    }

    @NonNull
    private static List<ExtractedTrack> extractBlocking(
            @NonNull Context ctx,
            @NonNull String playPath,
            @NonNull ExtractionHandle handle,
            @NonNull Listener listener) {
        Uri uri = playPath.startsWith("content://") ? Uri.parse(playPath) : Uri.fromFile(new File(playPath));
        DataSource dataSource = new DefaultDataSource.Factory(ctx).createDataSource();
        ArrayList<ExtractedTrack> discoveredTracks = new ArrayList<>();
        try {
            long len = dataSource.open(new DataSpec(uri));
            ExtractorInput input = new DefaultExtractorInput(dataSource, 0L, len);
            DefaultExtractorsFactory factory = new DefaultExtractorsFactory();
            Extractor[] candidates = factory.createExtractors(uri, Collections.emptyMap());
            Extractor matched = null;
            for (Extractor cand : candidates) {
                if (handle.isCancelled()) return discoveredTracks;
                try {
                    if (cand.sniff(input)) {
                        matched = cand;
                        break;
                    }
                } catch (Exception ignored) {
                } finally {
                    input.resetPeekPosition();
                }
            }
            if (matched == null) {
                return discoveredTracks;
            }

            final CueDecoder cueDecoder = new CueDecoder();
            final AtomicBoolean abortNoTextTracks = new AtomicBoolean(false);
            final boolean[] notifiedDiscovery = {false};

            ExtractorOutput output = new ExtractorOutput() {
                private int textOrdinal = 0;

                @Override
                public @NonNull TrackOutput track(int id, int type) {
                    if (type != C.TRACK_TYPE_TEXT) {
                        return new DiscardTrackOutput();
                    }
                    ExtractedTrack track = new ExtractedTrack(textOrdinal++, id);
                    discoveredTracks.add(track);
                    return new SubtitleTrackCollector(track, cueDecoder);
                }

                @Override
                public void endTracks() {
                    if (!notifiedDiscovery[0]) {
                        notifiedDiscovery[0] = true;
                        boolean anyText = false;
                        for (ExtractedTrack t : discoveredTracks) {
                            if (!t.isBitmap) {
                                anyText = true;
                                break;
                            }
                        }
                        if (!anyText) {
                            abortNoTextTracks.set(true);
                        }
                        if (!handle.isCancelled()) {
                            listener.onTracksDiscovered(new ArrayList<>(discoveredTracks));
                        }
                    }
                }

                @Override
                public void seekMap(@NonNull SeekMap seekMap) {
                }
            };

            matched.init(output);
            PositionHolder posHolder = new PositionHolder();
            int readResult = Extractor.RESULT_CONTINUE;
            while (!handle.isCancelled() && !abortNoTextTracks.get() && readResult != Extractor.RESULT_END_OF_INPUT) {
                readResult = matched.read(input, posHolder);
                if (readResult == Extractor.RESULT_SEEK) {
                    dataSource.close();
                    long seekPos = posHolder.position;
                    long seekLen = dataSource.open(new DataSpec(uri, seekPos, C.LENGTH_UNSET));
                    long totalLen = seekLen == C.LENGTH_UNSET ? C.LENGTH_UNSET : (seekPos + seekLen);
                    input = new DefaultExtractorInput(dataSource, seekPos, totalLen);
                }
            }
            try {
                matched.release();
            } catch (Exception ignored) {}
        } catch (Throwable ignored) {
        } finally {
            try {
                dataSource.close();
            } catch (Exception ignored) {}
        }
        return discoveredTracks;
    }

    static boolean isBitmapSubtitleMime(@Nullable String mime) {
        if (mime == null) return false;
        String m = mime.toLowerCase(Locale.US);
        return m.contains("pgs") || m.contains("vobsub") || m.contains("dvbsubs");
    }

    private static final class DiscardTrackOutput implements TrackOutput {
        private final byte[] scratch = new byte[65536];

        @Override public void format(@NonNull Format format) {}

        @Override
        public int sampleData(@NonNull DataReader input, int length, boolean allowEndOfInput, int sampleDataPart) throws IOException {
            int toRead = Math.min(length, scratch.length);
            int read = input.read(scratch, 0, toRead);
            if (read == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT;
                throw new EOFException();
            }
            return read;
        }

        @Override
        public void sampleData(@NonNull ParsableByteArray data, int length, int sampleDataPart) {
            data.skipBytes(length);
        }

        @Override
        public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData cryptoData) {}
    }

    private static final class SubtitleTrackCollector implements TrackOutput {
        private final ExtractedTrack track;
        private final CueDecoder cueDecoder;
        private final ByteArrayOutputStream sampleBuf = new ByteArrayOutputStream(512);
        private final byte[] copyScratch = new byte[4096];
        private boolean isMedia3Cues = false;
        private String sampleMime = "";

        SubtitleTrackCollector(ExtractedTrack track, CueDecoder cueDecoder) {
            this.track = track;
            this.cueDecoder = cueDecoder;
        }

        @Override
        public void format(@NonNull Format format) {
            String mime = format.sampleMimeType != null ? format.sampleMimeType : "";
            String codecs = format.codecs != null ? format.codecs : "";
            track.mimeType = !codecs.isEmpty() ? codecs : mime;
            if (format.language != null && !C.LANGUAGE_UNDETERMINED.equals(format.language)) {
                track.language = format.language.trim();
            }
            if (format.label != null) {
                track.label = format.label.trim();
            }
            sampleMime = mime;
            isMedia3Cues = MimeTypes.APPLICATION_MEDIA3_CUES.equals(mime);
            track.isBitmap = isBitmapSubtitleMime(mime) || isBitmapSubtitleMime(codecs);
        }

        @Override
        public int sampleData(@NonNull DataReader input, int length, boolean allowEndOfInput, int sampleDataPart) throws IOException {
            int toRead = Math.min(length, copyScratch.length);
            int read = input.read(copyScratch, 0, toRead);
            if (read == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT;
                throw new EOFException();
            }
            if (read > 0 && !track.isBitmap) {
                sampleBuf.write(copyScratch, 0, read);
            }
            return read;
        }

        @Override
        public void sampleData(@NonNull ParsableByteArray data, int length, int sampleDataPart) {
            if (track.isBitmap) {
                data.skipBytes(length);
                return;
            }
            int remaining = length;
            while (remaining > 0) {
                int chunk = Math.min(remaining, copyScratch.length);
                data.readBytes(copyScratch, 0, chunk);
                sampleBuf.write(copyScratch, 0, chunk);
                remaining -= chunk;
            }
        }

        @Override
        public void sampleMetadata(long timeUs, int flags, int size, int offset, @Nullable CryptoData cryptoData) {
            if (track.isBitmap || sampleBuf.size() == 0) {
                sampleBuf.reset();
                return;
            }
            byte[] bytes = sampleBuf.toByteArray();
            sampleBuf.reset();

            if (isMedia3Cues) {
                try {
                    CuesWithTiming decoded = cueDecoder.decode(timeUs, bytes, 0, bytes.length);
                    if (decoded != null && decoded.cues != null && !decoded.cues.isEmpty()) {
                        StringBuilder sb = new StringBuilder();
                        for (Cue c : decoded.cues) {
                            if (c.text != null) {
                                String t = c.text.toString().trim();
                                if (!t.isEmpty()) {
                                    if (sb.length() > 0) sb.append('\n');
                                    sb.append(t);
                                }
                            }
                        }
                        String joined = sb.toString().trim();
                        if (!joined.isEmpty()) {
                            long startMs = Math.max(0L, (decoded.startTimeUs != C.TIME_UNSET ? decoded.startTimeUs : timeUs) / 1000L);
                            long durMs = (decoded.durationUs != C.TIME_UNSET && decoded.durationUs > 0L)
                                    ? (decoded.durationUs / 1000L)
                                    : 4000L;
                            track.addCue(new SubtitleCueParser.Cue(startMs, startMs + Math.max(250L, durMs), joined));
                        }
                    }
                } catch (Throwable ignored) {}
            } else if (sampleMime.contains("subrip") || sampleMime.contains("vtt") || sampleMime.contains("ssa") || sampleMime.contains("ass")) {
                String raw = new String(bytes, StandardCharsets.UTF_8).trim();
                if (!raw.isEmpty()) {
                    if (sampleMime.contains("ssa") || sampleMime.contains("ass")) {
                        String[] parts = raw.split(",", 9);
                        if (parts.length == 9) raw = parts[8];
                        raw = raw.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ");
                    }
                    String cleaned = raw.replaceAll("\\{[^}]*\\}", "").replaceAll("<[^>]+>", "").trim();
                    if (!cleaned.isEmpty()) {
                        long startMs = Math.max(0L, timeUs / 1000L);
                        track.addCue(new SubtitleCueParser.Cue(startMs, startMs + 3500L, cleaned));
                    }
                }
            }
        }
    }
}
