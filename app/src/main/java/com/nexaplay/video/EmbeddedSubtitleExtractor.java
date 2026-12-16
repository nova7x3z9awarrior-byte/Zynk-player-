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
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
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

        public ExtractedTrack(int ordinal, int containerTrackId) {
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

        public synchronized void addSequentialRawCue(long startMs, long fallbackDurMs, @NonNull String text) {
            if (text.isEmpty() || fallbackDurMs <= 0L) return;
            int n = cues.size();
            if (n > 0) {
                SubtitleCueParser.Cue prev = cues.get(n - 1);
                if (prev.startMs < startMs && prev.endMs > startMs) {
                    long clampedEnd = Math.max(prev.startMs + 250L, startMs);
                    cues.set(n - 1, new SubtitleCueParser.Cue(prev.startMs, clampedEnd, prev.text));
                }
            }
            addCue(new SubtitleCueParser.Cue(startMs, startMs + fallbackDurMs, text));
        }

        public synchronized int getCueCount() {
            return cues.size();
        }

        public synchronized List<SubtitleCueParser.Cue> getCuesSnapshot() {
            return new ArrayList<>(cues);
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

    private static final String SUB_CACHE_DIR = "sub_cache";
    private static final long MAX_CACHE_BYTES = 24L * 1024L * 1024L;
    private static final int CACHE_FORMAT_VERSION = 1;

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
        final boolean isVault = playPath.startsWith(VaultCipherDataSource.SCHEME + "://");
        EXTRACTOR_EXEC.execute(() -> {
            if (handle.isCancelled()) return;
            File cacheDir = isVault ? null : new File(appCtx.getCacheDir(), SUB_CACHE_DIR);
            File cacheFile = isVault ? null : resolveCacheFile(cacheDir, playPath);
            if (cacheFile != null && cacheFile.isFile()) {
                List<ExtractedTrack> cached = readCacheFile(cacheFile);
                if (cached != null) {
                    if (!handle.isCancelled()) {
                        listener.onTracksDiscovered(new ArrayList<>(cached));
                        listener.onExtractionCompleted(new ArrayList<>(cached));
                    }
                    return;
                }
            }
            List<ExtractedTrack> tracks = extractBlocking(appCtx, playPath, handle, listener);
            if (!handle.isCancelled()) {
                if (cacheFile != null) {
                    writeCacheFile(cacheFile, tracks);
                    trimCacheIfNeeded(cacheDir, MAX_CACHE_BYTES);
                }
                listener.onExtractionCompleted(tracks);
            }
        });
        return handle;
    }

    @Nullable
    static File resolveCacheFile(@Nullable File cacheDir, @Nullable String playPath) {
        if (cacheDir == null || playPath == null || playPath.isEmpty()) return null;
        long size = 0L;
        long mtime = 0L;
        if (!playPath.startsWith("content://")) {
            File f = new File(playPath);
            if (f.isFile()) {
                size = f.length();
                mtime = f.lastModified();
            }
        }
        return cacheFileForKey(cacheDir, buildCacheKey(playPath, size, mtime));
    }

    static String buildCacheKey(@NonNull String playPath, long size, long lastModified) {
        String raw = playPath + "|" + size + "|" + lastModified;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    static File cacheFileForKey(@NonNull File cacheDir, @NonNull String key) {
        if (!cacheDir.exists()) cacheDir.mkdirs();
        return new File(cacheDir, key + ".subcache");
    }

    @Nullable
    static List<ExtractedTrack> readCacheFile(@NonNull File cacheFile) {
        if (!cacheFile.isFile()) return null;
        try (FileInputStream fis = new FileInputStream(cacheFile)) {
            byte[] buf = new byte[(int) Math.min(cacheFile.length(), 8 * 1024 * 1024L)];
            int read = 0;
            while (read < buf.length) {
                int n = fis.read(buf, read, buf.length - read);
                if (n < 0) break;
                read += n;
            }
            String jsonStr = new String(buf, 0, read, StandardCharsets.UTF_8);
            JSONObject root = new JSONObject(jsonStr);
            if (root.optInt("v", 0) != CACHE_FORMAT_VERSION) return null;
            if (root.optBoolean("none", false)) {
                return new ArrayList<>();
            }
            JSONArray tracksArr = root.optJSONArray("tracks");
            if (tracksArr == null) return null;
            ArrayList<ExtractedTrack> out = new ArrayList<>(tracksArr.length());
            for (int i = 0; i < tracksArr.length(); i++) {
                JSONObject tj = tracksArr.getJSONObject(i);
                ExtractedTrack t = new ExtractedTrack(
                        tj.optInt("ord", i),
                        tj.optInt("cid", -1));
                t.language = tj.optString("lang", "");
                t.label = tj.optString("label", "");
                t.mimeType = tj.optString("mime", "");
                t.isBitmap = tj.optBoolean("bitmap", false);
                JSONArray cuesArr = tj.optJSONArray("cues");
                if (cuesArr != null) {
                    for (int c = 0; c < cuesArr.length(); c++) {
                        JSONObject cj = cuesArr.getJSONObject(c);
                        t.addCue(new SubtitleCueParser.Cue(
                                cj.optLong("s", 0L),
                                cj.optLong("e", 0L),
                                cj.optString("t", "")));
                    }
                }
                out.add(t);
            }
            cacheFile.setLastModified(System.currentTimeMillis());
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    static boolean writeCacheFile(@NonNull File cacheFile, @NonNull List<ExtractedTrack> tracks) {
        try {
            File parent = cacheFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            JSONObject root = new JSONObject();
            root.put("v", CACHE_FORMAT_VERSION);
            boolean anyTextTrack = false;
            for (ExtractedTrack t : tracks) {
                if (!t.isBitmap) {
                    anyTextTrack = true;
                    break;
                }
            }
            root.put("none", !anyTextTrack);
            JSONArray tracksArr = new JSONArray();
            for (ExtractedTrack t : tracks) {
                JSONObject tj = new JSONObject();
                tj.put("ord", t.ordinal);
                tj.put("cid", t.containerTrackId);
                tj.put("lang", t.language);
                tj.put("label", t.label);
                tj.put("mime", t.mimeType);
                tj.put("bitmap", t.isBitmap);
                JSONArray cuesArr = new JSONArray();
                for (SubtitleCueParser.Cue cue : t.getCuesSnapshot()) {
                    JSONObject cj = new JSONObject();
                    cj.put("s", cue.startMs);
                    cj.put("e", cue.endMs);
                    cj.put("t", cue.text);
                    cuesArr.put(cj);
                }
                tj.put("cues", cuesArr);
                tracksArr.put(tj);
            }
            root.put("tracks", tracksArr);
            byte[] bytes = root.toString().getBytes(StandardCharsets.UTF_8);
            File tmp = new File(cacheFile.getParentFile(), cacheFile.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
            }
            if (cacheFile.exists()) cacheFile.delete();
            return tmp.renameTo(cacheFile);
        } catch (Exception ignored) {
            return false;
        }
    }

    static void trimCacheIfNeeded(@Nullable File cacheDir, long maxBytes) {
        if (cacheDir == null || !cacheDir.isDirectory()) return;
        File[] files = cacheDir.listFiles((d, name) -> name.endsWith(".subcache"));
        if (files == null || files.length == 0) return;
        long total = 0L;
        for (File f : files) total += f.length();
        if (total <= maxBytes) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= maxBytes) break;
            long len = f.length();
            if (f.delete()) total -= len;
        }
    }

    @NonNull
    private static List<ExtractedTrack> extractBlocking(
            @NonNull Context ctx,
            @NonNull String playPath,
            @NonNull ExtractionHandle handle,
            @NonNull Listener listener) {
        boolean isVault = playPath.startsWith(VaultCipherDataSource.SCHEME + "://");
        Uri uri = (isVault || playPath.startsWith("content://")) ? Uri.parse(playPath) : Uri.fromFile(new File(playPath));
        DataSource dataSource = isVault
                ? new VaultCipherDataSource(new VaultManager(ctx))
                : new DefaultDataSource.Factory(ctx).createDataSource();
        ArrayList<ExtractedTrack> discoveredTracks = new ArrayList<>();
        try {
            long len = dataSource.open(new DataSpec(uri));
            ExtractorInput input = new DefaultExtractorInput(dataSource, 0L, len);
            DefaultExtractorsFactory factory = new DefaultExtractorsFactory()
                    .setTextTrackTranscodingEnabled(true);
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
                        track.addSequentialRawCue(startMs, 3500L, cleaned);
                    }
                }
            }
        }
    }
}
