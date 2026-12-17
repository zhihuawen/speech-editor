import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads the text out of a screen recording of an ebook. The bundled pages helper (a small Swift
 * program built by Gradle from src/main/swift/pages.swift) finds every page that stayed on screen
 * for a moment and saves it as a PNG; the OCR helper reads each one. Pages are handed over in order
 * as soon as each is read, while the helper is still looking for the next, so a long recording
 * fills the pane bit by bit.
 */
final class VideoPages {

    /** Classpath location of the helper binary that Gradle bundles into the jar. */
    static final String RESOURCE = "/bin/pages";

    /** What a reading reports, on the thread that called {@link #read}. */
    interface Listener {
        /** Page {@code number} (from 1), first still {@code seconds} into the video, reads {@code text}. */
        void page(int number, double seconds, String text);

        /** The helper has decoded {@code seconds} of the {@code duration}-second video. */
        void progress(double seconds, double duration);
    }

    /** One line of the helper's output. */
    sealed interface Event permits Page, Progress {
    }

    record Page(double seconds, Path png) implements Event {
    }

    record Progress(double seconds, double duration) implements Event {
    }

    /** A sentence is over at . ! ? … — or their Chinese forms, possibly followed by closing quotes or brackets. */
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?。！？…—][\"'”’)\\]）】」』》]*$");
    /** A word broken (or a compound word wrapped) at a hyphen at the end of the page. */
    private static final Pattern HYPHENATED = Pattern.compile("\\p{L}-$");

    private final Path pagesHelper;
    private final Path ocrHelper;
    private volatile Process process;
    private volatile boolean cancelled;

    VideoPages(Path pagesHelper, Path ocrHelper) {
        this.pagesHelper = pagesHelper;
        this.ocrHelper = ocrHelper;
    }

    /** The bundled helper, unpacked into the user's cache next to the OCR helper. */
    static Path locate() throws IOException {
        return locate(OcrHelper.cacheDir());
    }

    static Path locate(Path cacheDir) throws IOException {
        return OcrHelper.unpack(RESOURCE, cacheDir);
    }

    /**
     * Finds the pages of {@code video} and reads each one, reporting to {@code listener} as it
     * goes. Blocks until the whole video is done or {@link #cancel} is called; returns the number of
     * pages found. A page without any text (a picture, a blank page) is counted but not reported.
     */
    int read(Path video, Listener listener) throws IOException, InterruptedException {
        Path dir = Files.createTempDirectory("screen-speaker-pages-");
        try {
            Process p = new ProcessBuilder(pagesHelper.toString(), video.toString(), dir.toString())
                    .redirectInput(ProcessBuilder.Redirect.from(new File("/dev/null")))
                    .start();
            process = p;
            if (cancelled) p.destroy(); // cancelled before the helper was up
            CompletableFuture<String> errors = CompletableFuture.supplyAsync(() -> {
                try {
                    return new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                } catch (IOException e) {
                    return "";
                }
            });
            int pages = 0;
            try (BufferedReader out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (!cancelled && (line = out.readLine()) != null) {
                    Event event = parse(line);
                    if (event instanceof Progress progress) {
                        listener.progress(progress.seconds(), progress.duration());
                    } else if (event instanceof Page page) {
                        pages++;
                        String text = OcrHelper.recognize(ocrHelper, page.png()).strip();
                        Files.deleteIfExists(page.png());
                        if (!text.isEmpty() && !cancelled) listener.page(pages, page.seconds(), text);
                    }
                }
            } finally {
                if (cancelled) p.destroy();
            }
            if (!p.waitFor(1, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IOException("finding the pages did not finish");
            }
            if (!cancelled && p.exitValue() != 0) {
                String err = errors.join();
                throw new IOException("finding the pages failed (exit " + p.exitValue() + ")"
                        + (err.isEmpty() ? "" : ": " + err));
            }
            return pages;
        } finally {
            process = null;
            deleteTree(dir);
        }
    }

    /** Stops a reading in progress: the page being read is the last one reported. Any thread. */
    void cancel() {
        cancelled = true;
        Process p = process;
        if (p != null) p.destroy();
    }

    boolean isCancelled() {
        return cancelled;
    }

    /** A line of the helper's output; null for anything else. */
    static Event parse(String line) {
        String[] parts = line.strip().split(" ", 3);
        try {
            if (parts.length == 3 && parts[0].equals("page")) {
                return new Page(Double.parseDouble(parts[1]), Path.of(parts[2]));
            }
            if (parts.length == 3 && parts[0].equals("progress")) {
                return new Progress(Double.parseDouble(parts[1]), Double.parseDouble(parts[2]));
            }
        } catch (NumberFormatException e) {
            // not a line from the helper
        }
        return null;
    }

    /**
     * What goes between {@code before} (the text so far, trailing whitespace removed) and the next
     * page. Ebook pages break wherever the page is full, often mid-sentence: then the page goes on
     * on the next line, as if it were the next line of the same page, and the sentence is read in
     * one breath. A hyphen at the end of the page keeps the word whole. A page that ends a sentence
     * is followed by a blank line.
     */
    static String separator(String before) {
        if (before.isEmpty()) return "";
        if (HYPHENATED.matcher(before).find()) return "";
        return SENTENCE_END.matcher(before).find() ? "\n\n" : "\n";
    }

    /** "1:05" for 65 seconds. */
    static String clock(double seconds) {
        long s = Math.round(seconds);
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private static void deleteTree(Path dir) {
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        } catch (IOException ignored) {
            // a leftover temp dir is harmless
        }
    }
}
