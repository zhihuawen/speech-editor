import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The pages helper's output, and how pages are joined into one text. */
class VideoPagesTest {

    @Test
    void parsesPageLines() {
        assertEquals(new VideoPages.Page(12.5, Path.of("/tmp/x y/page-0003.png")),
                VideoPages.parse("page 12.50 /tmp/x y/page-0003.png"));
    }

    @Test
    void parsesProgressLines() {
        assertEquals(new VideoPages.Progress(3.0, 87.19), VideoPages.parse("progress 3.00 87.19"));
    }

    @Test
    void ignoresAnythingElse() {
        assertNull(VideoPages.parse(""));
        assertNull(VideoPages.parse("page later"));
        assertNull(VideoPages.parse("page x /tmp/p.png"));
    }

    @Test
    void aPageEndingMidSentenceContinuesOnTheNextLine() {
        assertEquals("\n", VideoPages.separator("As I raise my"));
        assertEquals("\n", VideoPages.separator("lab supplies rain,"));
    }

    @Test
    void aPageEndingASentenceIsFollowedByABlankLine() {
        assertEquals("\n\n", VideoPages.separator("Thank God. I can talk. Sort of."));
        assertEquals("\n\n", VideoPages.separator("\"What body is anomalous?\""));
        assertEquals("\n\n", VideoPages.separator("I couldn't wait to talk about this with the kids tomorrow—"));
        assertEquals("\n\n", VideoPages.separator("我是老师。"));
    }

    @Test
    void aHyphenAtTheEndOfAPageKeepsTheWordWhole() {
        assertEquals("", VideoPages.separator("a bunch of soft-"));
    }

    @Test
    void nothingGoesBeforeTheFirstPage() {
        assertEquals("", VideoPages.separator(""));
    }

    @Test
    void clockShowsMinutesAndSeconds() {
        assertEquals("0:07", VideoPages.clock(7.4));
        assertEquals("1:27", VideoPages.clock(87.19));
    }
}
