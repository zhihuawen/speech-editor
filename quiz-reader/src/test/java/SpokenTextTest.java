import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpokenTextTest {

    @Test
    void headingIsReadAsWords() {
        assertEquals("toss-up 2, Short Answer.", SpokenText.of("TOSS-UP 2 · Short Answer"));
    }

    @Test
    void powersAndEquations() {
        assertEquals("How many x-intercepts are there in the parabola with the equation: y equals 7x squared plus 4x plus 12?",
                SpokenText.of("How many x-intercepts are there in the parabola with the equation: y = 7x² + 4x + 12?"));
        assertEquals("What is 10 to the power of 20?", SpokenText.of("What is 10²⁰?"));
        assertEquals("Find a cubed times a to the power of negative 2.", SpokenText.of("Find a³ × a⁻²"));
        assertEquals("Solve 256 equals 2 to the power of (x plus 1).", SpokenText.of("Solve 256 = 2⁽ˣ ⁺ ¹⁾"));
    }

    @Test
    void logsAndSubscripts() {
        assertEquals("What is the greatest integer less than or equal to log base 3 (200)?",
                SpokenText.of("What is the greatest integer less than or equal to log₃ (200)?"));
        assertEquals("a sub 6 equals 6.", SpokenText.of("a₆ = 6"));
    }

    @Test
    void rootsPiAndFractions() {
        assertEquals("the square root of 25 minus the square root of 16.", SpokenText.of("√25 − √16"));
        assertEquals("W, 1 over 7.", SpokenText.of("W) 1/7"));
        assertEquals("Its area is 4 pi.", SpokenText.of("Its area is 4π."));
        assertEquals("0.143 is closest to which fraction:", SpokenText.of("0.143 is closest to which fraction:"));
    }

    @Test
    void dashesAreMinusOrNegativeOnlyAroundNumbers() {
        assertEquals("all numbers from negative 10 to 5.", SpokenText.of("all numbers from –10 to 5"));
        assertEquals("Evaluate 2 minus 10.", SpokenText.of("Evaluate 2 – 10"));
        assertEquals("The answer, in degrees, is small.", SpokenText.of("The answer – in degrees – is small."));
    }

    @Test
    void readAsHintReplacesTheExpression() {
        assertEquals("Simplify 12 plus open parenthesis the square root of 25 minus the square root of 16 close parenthesis squared.",
                SpokenText.of("Simplify 12 + (√25 − √16)² (read as: 12 plus open parenthesis the square root of 25 "
                        + "minus the square root of 16 close parenthesis squared)."));
        assertEquals("What is the exact value of the log base 10, of 10 to the 20th power?",
                SpokenText.of("What is the exact value of the log₁₀ 10²⁰? (read as: log base 10, of 10 to the 20th power)"));
        assertEquals("X, if a is less than or equal to 0, then the absolute value of a equals a.",
                SpokenText.of("X) if a ≤ 0 (read as: if a is less than or equal to 0), then the absolute value of a equals a"));
        assertEquals("W, open parenthesis, negative 10, comma, 5, close bracket.",
                SpokenText.of("W) (–10, 5] (read as: open parenthesis, negative 10, comma, 5, close bracket)"));
        assertEquals("Simplify y squared times y to the power of negative 3.",
                SpokenText.of("Simplify y² y ⁻³ (read as y squared times y to the power of negative 3)."));
    }

    @Test
    void looserReadAsHints() {
        assertEquals("W, negative, open parenthesis, negative k, closed parenthesis, to the third power.",
                SpokenText.of("W) −(−k)³ Read as: negative - open parenthesis - negative k - closed parenthesis - to the third power"));
        assertEquals("Find an asymptote of the hyperbola the quantity x minus 3 squared over 25 equals 1?",
                SpokenText.of("Find an asymptote of the hyperbola ((x -\u00AD\u2010 3)2)/25 = 1 read as: the quantity x minus 3 squared over 25 equals 1)?"));
        assertEquals("Which points lie on the curve y equals 2 x cubed minus the absolute value of 5 x plus 3?",
                SpokenText.of("Which points lie on the curve y = 2x³ − |5x| + 3 (read as: y equals 2 x cubed minus the absolute value of 5 x plus 3?"));
    }

    @Test
    void softHyphensAreDropped() {
        assertEquals("Solve a minus 2 equals 0.", SpokenText.of("Solve a -\u00AD\u2010 2 = 0"));
    }

    @Test
    void capitalsAreLoweredInLinesWrittenInCapitalsOnly() {
        assertEquals("hypotenuse.", SpokenText.of("HYPOTENUSE"));
        assertEquals("X, subtraction.", SpokenText.of("X) SUBTRACTION"));
        assertEquals("water and a salt (accept: solvated ions).", SpokenText.of("WATER AND A SALT (ACCEPT: SOLVATED IONS)"));
        assertEquals("What is the SI unit of energy?", SpokenText.of("What is the SI unit of energy?"));
        assertEquals("Which is NOT true:\nW, an apple.\nX, a pear.", SpokenText.of("Which is NOT true:\nW) an apple\nX) a pear"));
        assertEquals("30 degrees.", SpokenText.of("30º"));
    }

    @Test
    void nsbBracketHints() {
        assertEquals("What is the numerical value of 85 squared?", SpokenText.of("What is the numerical value of 85² [85 squared]?"));
        assertEquals("Simplify one million to the power of one sixth.",
                SpokenText.of("Simplify 1,000,000^(1/6) [one million to the power of one sixth]."));
        assertEquals("Evaluate f of x equals negative x cubed plus 6 x plus 7 at x equals 6.",
                SpokenText.of("Evaluate f(x) = -x³ + 6x + 7 [f of x equals negative x cubed plus 6 x plus 7] at x = 6."));
        assertEquals("of y equals 5 plus the square root of the quantity x minus 2?",
                SpokenText.of("of y = 5 + √\uD835\uDC65 − 2 [y equals 5 plus the square root of the quantity x minus 2]?"));
    }

    @Test
    void pronunciationGuidesAreLeftOutAndSingleWordsReadInPlace() {
        assertEquals("When an Arrhenius acid is added to a base, what are the products?",
                SpokenText.of("When an Arrhenius [ahr-RAY-nee-oos] acid is added to a base, what are the products?"));
        assertEquals("a different niche from the parent group.", SpokenText.of("a different niche [NICH] from the parent group."));
        assertEquals("Given H2 plus Cl2 yields 2HCl plus heat.", SpokenText.of("Given H2 + Cl2 [yields] 2HCl + heat."));
        assertEquals("Evaluate 10 plus [8 plus (2 minus 10)].", SpokenText.of("Evaluate 10 + [8 + (2 – 10)]"));
    }

    @Test
    void aRootAfterANumber() {
        assertEquals("What is negative 5 root 3 minus 3 root 3?", SpokenText.of("What is −5√3 − 3√3?"));
    }

    @Test
    void mixedNumbers() {
        assertEquals("Answer: 3 and 4 over 7.", SpokenText.of("Answer: 3 4/7"));
        assertEquals("Express 50 over 14 as a mixed number.", SpokenText.of("Express 50/14 as a mixed number."));
        assertEquals("Between 1,000 3 over 4.", SpokenText.of("Between 1,000 3/4"));
    }
}
