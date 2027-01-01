import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizDocTest {

    /** The start of the sample doc's tab, as Google's text export writes it (BOM, CRLF). */
    static final String SAMPLE = "\uFEFFSet 5 Round 9 (Math)\r\nSource: original PDF\r\n\r\n\r\n"
            + "TOSS-UP 2 · Short Answer\r\n"
            + "How many x-intercepts are there in the parabola with the equation: y = 7x² + 4x + 12?\r\n"
            + "ANSWER: 0\r\n\r\n\r\n"
            + "BONUS 2 · Short Answer\r\n"
            + "What is the greatest integer less than or equal to log₃ (200)?\r\n"
            + "ANSWER: 4\r\n\r\n\r\n"
            + "Set 5 Round 10 (Math)\r\nSource: original PDF\r\n\r\n"
            + "TOSS-UP 13 · Multiple Choice\r\n"
            + "Minuends and subtrahends are used in which of the following mathematical operations:\r\n"
            + "W) addition\r\nX) subtraction\r\nY) multiplication\r\nZ) division\r\n"
            + "ANSWER: X) SUBTRACTION\r\n";

    @Test
    void exportUriKeepsTheTab() {
        assertEquals("https://docs.google.com/document/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/export?format=txt&tab=t.s0kpogwf3jyk",
                QuizDoc.exportUri("https://docs.google.com/document/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/edit?tab=t.s0kpogwf3jyk").toString());
    }

    @Test
    void exportUriForTheWholeDoc() {
        assertEquals("https://docs.google.com/document/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/export?format=txt",
                QuizDoc.exportUri(" https://docs.google.com/document/u/0/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/edit#heading=h.x ").toString());
        assertEquals("https://docs.google.com/document/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/export?format=txt",
                QuizDoc.exportUri("1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk").toString());
    }

    @Test
    void rejectsLinksThatAreNotDocs() {
        assertThrows(IllegalArgumentException.class, () -> QuizDoc.exportUri("https://example.com/quiz"));
    }

    @Test
    void parsesQuestionsAndLeavesOutRoundTitles() {
        List<QuizDoc.Question> questions = QuizDoc.parse(SAMPLE);
        assertEquals(3, questions.size());
        assertEquals(new QuizDoc.Question("TOSS-UP 2 · Short Answer",
                "How many x-intercepts are there in the parabola with the equation: y = 7x² + 4x + 12?", "0", "Math"), questions.get(0));
        assertEquals("4", questions.get(1).answer());
        assertEquals("TOSS-UP 13 · Multiple Choice", questions.get(2).heading());
        assertEquals("Minuends and subtrahends are used in which of the following mathematical operations:\n"
                + "W) addition\nX) subtraction\nY) multiplication\nZ) division", questions.get(2).body());
        assertEquals("X) SUBTRACTION", questions.get(2).answer());
    }

    @Test
    void roundTitlesGiveTheCategory() {
        List<QuizDoc.Question> questions = QuizDoc.parse(SAMPLE);
        assertEquals("Math", questions.get(0).category());
        assertEquals("", QuizDoc.parse("What is 2 + 2?\nANSWER: 4").get(0).category());
    }

    @Test
    void recognizesGoogleDocLinks() {
        assertTrue(QuizDoc.isGoogleDoc("https://docs.google.com/document/d/1ELyZ9nuHg-g2NeAmdptFtflPi4f-b8R6mwLz6goHlFk/edit"));
        assertTrue(!QuizDoc.isGoogleDoc("https://science.osti.gov/-/media/wdts/nsb/pdf/MS-Sample-Questions/Sample-Set-6/Round8.pdf"));
    }

    @Test
    void displayShowsHeadingThenQuestion() {
        assertEquals("BONUS 2 · Short Answer\nWhat is the greatest integer less than or equal to log₃ (200)?",
                QuizDoc.parse(SAMPLE).get(1).display());
    }

    @Test
    void questionsWithoutHeadingsAreEverythingSinceTheLastAnswer() {
        List<QuizDoc.Question> questions = QuizDoc.parse("What is 2 + 2?\nAnswer: 4\n\nName a prime.\nANSWER: 7");
        assertEquals(List.of(new QuizDoc.Question("", "What is 2 + 2?", "4"),
                new QuizDoc.Question("", "Name a prime.", "7")), questions);
        assertEquals("Name a prime.", questions.get(1).display());
    }

    @Test
    void textWithoutAnswersHasNoQuestions() {
        assertTrue(QuizDoc.parse("Just some notes.\nNothing to quiz on.").isEmpty());
    }
}
