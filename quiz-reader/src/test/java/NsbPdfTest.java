import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NsbPdfTest {

    /** The start of Sample Set 6 Round 8 and a page of Round 15 as PdfText extracts them. */
    static final String ROUND = """
            ROUND 8\s
            \s
            TOSS-UP\s
            \s
            1) GENERAL SCIENCE  Multiple Choice  Which of the following leaf traits would be most useful\s
            in identifying the plants from which the leaves originated?\s
            \s
            W) Presence or absence of veins\s
            X) Arrangement of leaves on the stem\s
            Y) Function of the leaves\s
            Z) Color of the leaves\s
            \s
            ANSWER: X) ARRANGEMENT OF LEAVES ON THE STEM\s
            \s
            BONUS\s
            \s
            1) GENERAL SCIENCE  Short Answer  What are the three broad categories of galaxy shapes?\s
            \s
            ANSWER: SPIRAL, ELLIPTICAL, IRREGULAR\s
            \s
               \s
            Round 8   Page 1\s
            \s
            TOSS-UP\s
            \s
            2) MATH  Short Answer  Find the value of c that completes the square of r² + 32r + c.\s
            \s
            ANSWER: 256\s
            \s
            BONUS\s
            \s
            5) LIFE SCIENCE  Multiple Choice  Which of the following accurately matches the part of the\s
            flower and its description?\s
            \s
            W) Top part of the stamen that produces and bears pollen – sepal\s
            \s
            ANSWER: Y) STICKY PART OF THE FLOWER’S CARPEL THAT TRAPS POLLEN GRAINS –\s
            STIGMA\s
            \s
            TOSS-UP\s
            \s
            8) EARTH AND SPACE SCIENCE  Short Answer  Which process allows water to move from plants?\s
            \s
            ANSWER: TRANSPIRATION\s
            \s
            BONUS\s
            \s
            19) MATH  Multiple Choice  Which of the following real-number functions is continuous at \s
            x = -1?\s
            \s
            W)  x + 1  [the fraction with numerator x plus 1 and denominator x cubed plus 1]\s
            x³ + 1
            X) 15
            x  [the fraction with numerator 15 and denominator x plus 1]\s
            + 1
            Y)  x
            2 + 3x + 5  [the fraction with numerator x squared plus 3 x plus 5 and denominator x\s
            x² + 3x - 4
            squared plus 3 x minus 4]\s
            \s
            ANSWER: Y)  x2 + 3x + 5
            """;

    @Test
    void readsEveryQuestionWithItsTypeAndKind() {
        List<QuizDoc.Question> qs = NsbPdf.parse(ROUND);
        assertEquals(6, qs.size());
        QuizDoc.Question first = qs.get(0);
        assertEquals("TOSS-UP 1 · General Science · Multiple Choice", first.heading());
        assertEquals("General Science", first.category());
        assertEquals("Which of the following leaf traits would be most useful in identifying the plants from which the leaves originated?\n"
                + "W) Presence or absence of veins\nX) Arrangement of leaves on the stem\nY) Function of the leaves\nZ) Color of the leaves",
                first.body());
        assertEquals("X) ARRANGEMENT OF LEAVES ON THE STEM", first.answer());
        assertEquals("BONUS 1 · General Science · Short Answer", qs.get(1).heading());
        assertEquals("SPIRAL, ELLIPTICAL, IRREGULAR", qs.get(1).answer());
    }

    @Test
    void skipsPageFootersAndJoinsWrappedAnswers() {
        List<QuizDoc.Question> qs = NsbPdf.parse(ROUND);
        assertEquals("TOSS-UP 2 · Math · Short Answer", qs.get(2).heading());
        assertEquals("Find the value of c that completes the square of r² + 32r + c.", qs.get(2).body());
        assertEquals("Y) STICKY PART OF THE FLOWER’S CARPEL THAT TRAPS POLLEN GRAINS – STIGMA", qs.get(3).answer());
    }

    @Test
    void earthAndSpaceScienceIsEarthAndSpace() {
        assertEquals("Earth and Space", NsbPdf.parse(ROUND).get(4).category());
        assertEquals("Life Science", NsbPdf.category("LIFE SCIENCE"));
    }

    @Test
    void dropsLeftoverDenominatorsNextToFractionHints() {
        assertEquals("Which of the following real-number functions is continuous at x = -1?\n"
                + "W) x + 1 [the fraction with numerator x plus 1 and denominator x cubed plus 1]\n"
                + "X) 15 x [the fraction with numerator 15 and denominator x plus 1]\n"
                + "Y) x 2 + 3x + 5 [the fraction with numerator x squared plus 3 x plus 5 and denominator x squared plus 3 x minus 4]",
                NsbPdf.parse(ROUND).get(5).body());
    }

    @Test
    void recognizesARound() {
        assertTrue(NsbPdf.looksLikeRound(ROUND));
        assertFalse(NsbPdf.looksLikeRound(QuizDocTest.SAMPLE));
    }
}
