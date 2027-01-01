import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizSourceTest {

    static final List<QuizDoc.Question> MIXED = NsbPdf.parse(NsbPdfTest.ROUND);

    @Test
    void allKeepsEveryQuestion() {
        assertEquals(MIXED, QuizSource.filter(MIXED, QuizSource.ALL));
    }

    @Test
    void aTypeKeepsOnlyItsQuestionsInOrder() {
        List<QuizDoc.Question> math = QuizSource.filter(MIXED, "Math");
        assertEquals(2, math.size());
        assertTrue(math.get(0).heading().startsWith("TOSS-UP 2"));
        assertTrue(math.get(1).heading().startsWith("BONUS 19"));
        assertEquals(2, QuizSource.filter(MIXED, "general science").size());
    }

    @Test
    void questionsWithoutATypeOnlyShowUnderAll() {
        List<QuizDoc.Question> untyped = QuizDoc.parse("What is 2 + 2?\nANSWER: 4");
        assertTrue(QuizSource.filter(untyped, "Math").isEmpty());
        assertEquals(1, QuizSource.filter(untyped, QuizSource.ALL).size());
        assertTrue(QuizSource.types(untyped).isEmpty());
    }

    @Test
    void typesInOrderOfAppearance() {
        assertEquals(List.of("General Science", "Math", "Life Science", "Earth and Space"), List.copyOf(QuizSource.types(MIXED)));
    }

    @Test
    void readsATextFileOfQuestions() throws Exception {
        Path file = Files.createTempFile("quiz", ".txt");
        try {
            Files.writeString(file, NsbPdfTest.ROUND, StandardCharsets.UTF_8);
            assertEquals(6, QuizSource.load(file.toString()).size());
            Files.writeString(file, QuizDocTest.SAMPLE, StandardCharsets.UTF_8);
            assertEquals(3, QuizSource.load(file.toUri().toString()).size());
        } finally {
            Files.delete(file);
        }
    }

    @Test
    void recognizesPdfBytes() {
        assertTrue(QuizSource.isPdf("%PDF-1.5 ...".getBytes(StandardCharsets.US_ASCII)));
        assertFalse(QuizSource.isPdf("TOSS-UP".getBytes(StandardCharsets.US_ASCII)));
    }
}
