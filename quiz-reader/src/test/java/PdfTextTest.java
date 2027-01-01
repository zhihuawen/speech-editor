import org.junit.jupiter.api.Test;

import java.awt.geom.Rectangle2D;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfTextTest {

    static String numerator(String s) {
        return PdfText.NUM_START + s + PdfText.NUM_END;
    }

    @Test
    void superscriptsUseUnicodeWhenTheyCan() {
        assertEquals("²", PdfText.superscript("2"));
        assertEquals("⁻¹", PdfText.superscript("-1"));
        assertEquals("^(1/6)", PdfText.superscript("1/6"));
    }

    @Test
    void aNumeratorAndTheDenominatorLineBecomeOneFraction() {
        assertEquals("his pocket is 1/4. How many dimes?",
                PdfText.joinFractions("his pocket is " + numerator("1") + ". How many dimes?\n4"));
        assertEquals("what is (x + 1)/(x³ + 1) [hint]",
                PdfText.joinFractions("what is " + numerator("x + 1") + " [hint]\nx³ + 1"));
    }

    @Test
    void aNumeratorWithoutADenominatorLineStaysPlain() {
        assertEquals("is 1 and more words\nnext line has words",
                PdfText.joinFractions("is " + numerator("1") + " and more words\nnext line has words"));
    }

    @Test
    void mathOnlyLines() {
        assertTrue(PdfText.isMathOnly("x² + 3x - 4"));
        assertTrue(PdfText.isMathOnly("2√20"));
        assertFalse(PdfText.isMathOnly("squared plus 3 x minus 4]"));
        assertFalse(PdfText.isMathOnly("W) 50%"));
        assertFalse(PdfText.isMathOnly(" "));
    }

    @Test
    void aMixedNumberSplitOverThreeLinesIsPutBackTogether() {
        assertEquals("Express 50/14 as a mixed number.\nANSWER:  3 4/7\n",
                PdfText.joinFractions("Express " + numerator("50") + " as a mixed number.\n14\n4\nANSWER:  3  \n7\n"));
        assertEquals("12\nANSWER: 12\nfoot", PdfText.joinFractions("12\nANSWER: 12\nfoot"));
    }

    static Rectangle2D box(double x, double top, double w, double h) {
        return new Rectangle2D.Double(x, top, w, h);
    }

    @Test
    void aDrawnCheckMarkWithABarAtItsTopRightIsASquareRoot() {
        // As in NSB Sample Set 5 Round 9: "(√25 − √16)²", each root a check mark and a bar over the number.
        Rectangle2D check1 = box(270.7, 366.8, 7.5, 10.5), bar1 = box(277.7, 367.0, 15.3, 0.7);
        Rectangle2D check2 = box(302.8, 366.8, 7.6, 10.5), bar2 = box(309.8, 367.0, 12.3, 0.7);
        assertEquals(List.of(check1, check2), PdfText.Radicals.find(List.of(check1, bar1, check2, bar2)));
    }

    @Test
    void otherShapesAreNotSquareRoots() {
        Rectangle2D underline = box(100, 380, 60, 0.7);
        Rectangle2D tableBorder = box(72, 300, 0.5, 40), topRule = box(72.5, 300, 400, 0.5);
        Rectangle2D square = box(200, 300, 10, 10); // a check box, with nothing over its top right
        Rectangle2D fractionBar = box(90, 302, 20, 0.6);
        assertEquals(List.of(), PdfText.Radicals.find(List.of(underline, tableBorder, topRule, square, fractionBar)));
    }
}
