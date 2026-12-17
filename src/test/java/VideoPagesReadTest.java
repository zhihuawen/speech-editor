import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs the real pages and OCR helpers (built by Gradle, paths in -Dpages.helper and -Docr.helper)
 * on three-pages.mov, made by src/test/swift/make-test-video.swift: three pages, a pointer moving
 * over the second, and a page turn abandoned after the third.
 */
class VideoPagesReadTest {

    private static Path helper(String property) {
        String p = System.getProperty(property);
        assumeTrue(p != null && !p.isBlank(), property + " not set; the helpers only build on macOS");
        Path helper = Path.of(p);
        assertTrue(Files.isExecutable(helper), "helper was not built at " + helper);
        return helper;
    }

    private static Path video() throws Exception {
        return Path.of(VideoPagesReadTest.class.getResource("/three-pages.mov").toURI());
    }

    @Test
    void readsEachPageOnceInOrder() throws Exception {
        List<String> texts = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        List<Double> progress = new ArrayList<>();
        VideoPages reader = new VideoPages(helper("pages.helper"), helper("ocr.helper"));

        int pages = reader.read(video(), new VideoPages.Listener() {
            public void page(int number, double seconds, String text) {
                numbers.add(number);
                texts.add(text.replaceAll("\\s+", " "));
            }

            public void progress(double seconds, double duration) {
                progress.add(seconds);
            }
        });

        assertEquals(3, pages);
        assertEquals(List.of(1, 2, 3), numbers);
        assertTrue(texts.get(0).startsWith("The first page starts the story of a small fox"), texts.get(0));
        assertTrue(texts.get(1).startsWith("The second page has a pointer moving over it"), texts.get(1));
        assertTrue(texts.get(2).startsWith("The third page ends the story of the small fox"), texts.get(2));
        assertTrue(!progress.isEmpty(), "progress is reported while decoding");
    }

    @Test
    void cancelStopsAfterThePageBeingRead() throws Exception {
        List<Integer> numbers = new ArrayList<>();
        VideoPages reader = new VideoPages(helper("pages.helper"), helper("ocr.helper"));

        reader.read(video(), new VideoPages.Listener() {
            public void page(int number, double seconds, String text) {
                numbers.add(number);
                reader.cancel();
            }

            public void progress(double seconds, double duration) {
            }
        });

        assertEquals(List.of(1), numbers);
        assertTrue(reader.isCancelled());
    }

    @Test
    void aFileThatIsNotAVideoFails(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path notVideo = Files.writeString(dir.resolve("notes.mov"), "not a video");
        VideoPages reader = new VideoPages(helper("pages.helper"), helper("ocr.helper"));

        Exception e = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> reader.read(notVideo, new VideoPages.Listener() {
                    public void page(int number, double seconds, String text) {
                    }

                    public void progress(double seconds, double duration) {
                    }
                }));
        assertTrue(e.getMessage().startsWith("finding the pages failed"), e.getMessage());
    }
}
