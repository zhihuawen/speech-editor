import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of a PDF, line by line, with superscripts kept: plain text extraction turns r² into "r2",
 * which would be read "r two". Characters noticeably smaller than the rest of their line and raised
 * above its baseline, right after another character, are a superscript; it is written with the
 * Unicode superscript characters when they exist (r²) and as {@code ^(…)} otherwise
 * (1,000,000^(1/6)). Raised letters alone are an ordinal ending and stay plain (20th). Subscripts
 * (H₂) stay plain too, which reads fine ("H 2").
 *
 * A raised group after a space is the numerator of a stacked fraction; when the next line holds
 * nothing but the denominator, the two become one {@code (numerator)/(denominator)}.
 *
 * Some rounds are made with Word's equation editor, which leaves two things out of the text. A minus
 * sign set in its Symbol font has no Unicode mapping and comes out as a NUL character; it is put back
 * as "−". A square root sign is not text at all but a drawn check mark with a bar over the radicand;
 * {@link Radicals} finds those shapes and a "√" goes in front of the first character after each.
 * Sizes are compared by glyph height rather than font size, because those rounds scale their text
 * through the page transform, which the reported font size leaves out.
 */
final class PdfText {

    private static final String PLAIN = "0123456789+-=()nix";
    private static final String SUPERSCRIPT = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿⁱˣ";
    /** Around a numerator in the lines {@link #render} writes, until {@link #joinFractions} places it. */
    static final char NUM_START = '\uE000';
    static final char NUM_END = '\uE001';
    private static final Pattern NUMERATOR = Pattern.compile(NUM_START + "([^" + NUM_END + "]*)" + NUM_END);
    private static final Pattern BARE_NUMBER = Pattern.compile("\\s*\\d{1,4}\\s*");
    private static final Pattern ENDS_IN_NUMBER = Pattern.compile(".*\\D\\d{1,6}\\s*");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{2,}");
    private static final Pattern FUNCTION_NAMES = Pattern.compile("(?i)log|ln|sin|cos|tan");

    private PdfText() {
    }

    static String of(byte[] pdf) throws IOException {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            Stripper stripper = new Stripper();
            stripper.setSortByPosition(true);
            String text = stripper.getText(doc);
            // Any NUL left (in a word kept as plain text) is an unmapped glyph too.
            return joinFractions(text + stripper.flush()).replace("\0", "");
        }
    }

    /** Collects each line's characters with their positions and writes the line out once complete. */
    private static final class Stripper extends PDFTextStripper {
        /** The line so far: TextPositions, and " " for the gaps between words. */
        private final List<Object> line = new ArrayList<>();
        /** The square root signs drawn on the current page that haven't been placed yet. */
        private List<Rectangle2D> radicals = new ArrayList<>();

        Stripper() throws IOException {
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            // A word whose text and characters don't line up (ligatures, normalization) is kept as text.
            int chars = positions.stream().mapToInt(p -> p.getUnicode().length()).sum();
            if (chars == text.length()) line.addAll(positions); else line.add(text);
        }

        @Override
        protected void writeWordSeparator() {
            line.add(" ");
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            output.write(flush());
            super.writeLineSeparator();
        }

        @Override
        protected void writeParagraphEnd() throws IOException {
            output.write(flush());
            super.writeParagraphEnd();
        }

        @Override
        protected void startPage(PDPage page) throws IOException {
            radicals = Radicals.on(page);
            super.startPage(page);
        }

        @Override
        protected void endPage(PDPage page) throws IOException {
            output.write(flush());
            super.endPage(page);
        }

        String flush() {
            String s = render(line, radicals);
            line.clear();
            return s;
        }
    }

    /**
     * The line as text, with raised small characters turned into superscripts and a "√" in front of
     * the character each of the page's {@code radicals} that sit on this line covers. The radicals
     * placed are taken out of the list.
     */
    static String render(List<Object> line, List<Rectangle2D> radicals) {
        List<TextPosition> glyphs = new ArrayList<>();
        for (Object o : line) if (o instanceof TextPosition p && !p.getUnicode().isBlank()) glyphs.add(p);
        float size = commonSize(glyphs);
        float points = commonPoints(glyphs);
        float baseline = baseline(glyphs, size);
        StringBuilder out = new StringBuilder();
        StringBuilder raised = new StringBuilder();
        boolean attached = false; // whether the raised group sits right on a character
        TextPosition previous = null; // the last character on the baseline, spaces left out
        for (Object o : line) {
            if (o instanceof TextPosition p && !p.getUnicode().isBlank() && takeRadicalBefore(p, radicals)) {
                if (raised.length() > 0) {
                    out.append(raisedText(raised.toString(), attached));
                    raised.setLength(0);
                }
                out.append('√');
            }
            boolean up = o instanceof TextPosition p && size > 0 && !p.getUnicode().isBlank() && isRaised(p, size, points, baseline);
            if (up) {
                TextPosition p = (TextPosition) o;
                if (raised.length() == 0) {
                    // Right after a character, or after a gap narrower than a space, which PDFBox can
                    // still take for one: (√25 − √16)² is set with a gap between ")" and "2". Only a
                    // character on the baseline carries a superscript; the pieces of a numerator split
                    // by its spaces don't attach to each other.
                    attached = out.length() > 0 && (!Character.isWhitespace(out.charAt(out.length() - 1))
                            || previous != null && p.getXDirAdj() - (previous.getXDirAdj() + previous.getWidthDirAdj()) < size / 3);
                    while (attached && Character.isWhitespace(out.charAt(out.length() - 1))) out.setLength(out.length() - 1);
                }
                raised.append(text(p));
                previous = null;
                continue;
            }
            if (o instanceof TextPosition p && !p.getUnicode().isBlank()) previous = p;
            if (raised.length() > 0) {
                out.append(raisedText(raised.toString(), attached));
                raised.setLength(0);
            }
            out.append(o instanceof TextPosition p ? text(p) : (String) o);
        }
        if (raised.length() > 0) out.append(raisedText(raised.toString(), attached));
        return out.toString();
    }

    /**
     * The character's text. A glyph without a Unicode mapping comes out of PDFBox as its character
     * code, NUL for code 0; in a Symbol font that is Word's minus sign, anywhere else it is dropped.
     */
    static String text(TextPosition p) {
        String u = p.getUnicode();
        if (!u.equals("\0")) return u;
        return p.getFont() != null && p.getFont().getName() != null && p.getFont().getName().contains("Symbol") ? "−" : "";
    }

    /**
     * Whether a radical ends right where {@code p} starts, on p's line: its check mark spans the
     * baseline and its right edge is within a third of a glyph height of p's left edge. That radical
     * is removed from the list.
     */
    private static boolean takeRadicalBefore(TextPosition p, List<Rectangle2D> radicals) {
        float h = p.getHeightDir();
        for (int i = 0; i < radicals.size(); i++) {
            Rectangle2D r = radicals.get(i);
            boolean onLine = r.getMinY() < p.getYDirAdj() - h / 2 && r.getMaxY() > p.getYDirAdj() - h / 4;
            if (onLine && Math.abs(r.getMaxX() - p.getXDirAdj()) < h / 3) {
                radicals.remove(i);
                return true;
            }
        }
        return false;
    }

    private static String raisedText(String s, boolean attached) {
        if (!attached) return NUM_START + s.strip() + NUM_END;
        if (s.matches("[A-Za-z]{2,}")) return s; // 20th, 1st
        return superscript(s);
    }

    /**
     * Puts each stacked fraction together: a line with one numerator followed by a line holding only
     * the denominator becomes one line with {@code (numerator)/(denominator)}. Numerators without a
     * denominator line are left as plain text.
     *
     * The fraction of a mixed number comes out as three lines, its numerator alone above the line with
     * the whole number and its denominator alone below ("4", "ANSWER: 3", "7"); they become
     * "ANSWER: 3 4/7".
     */
    static String joinFractions(String text) {
        String[] lines = text.split("\\r?\\n", -1);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (i + 2 < lines.length && BARE_NUMBER.matcher(line).matches() && ENDS_IN_NUMBER.matcher(lines[i + 1]).matches()
                    && BARE_NUMBER.matcher(lines[i + 2]).matches()) {
                out.add(lines[i + 1].stripTrailing() + " " + line.strip() + "/" + lines[i + 2].strip());
                i += 2;
                continue;
            }
            Matcher m = NUMERATOR.matcher(line);
            if (m.find() && !m.find() && i + 1 < lines.length && isMathOnly(lines[i + 1])) {
                m.reset();
                m.find();
                String fraction = group(m.group(1)) + "/" + group(lines[i + 1].strip());
                line = line.substring(0, m.start()) + fraction + line.substring(m.end());
                i++;
            }
            out.add(line.replace(String.valueOf(NUM_START), "").replace(String.valueOf(NUM_END), ""));
        }
        return String.join("\n", out);
    }

    /** A short line of numbers and symbols without a word in it, like the denominator of a fraction. */
    static boolean isMathOnly(String line) {
        String s = line.strip();
        return !s.isEmpty() && s.length() <= 30 && !WORD.matcher(FUNCTION_NAMES.matcher(s).replaceAll("")).find()
                && !s.matches("^[A-Z]\\).*");
    }

    /** "4" stays "4"; "x + 1" becomes "(x + 1)". */
    private static String group(String s) {
        return s.matches("[\\w.√π²³]+") ? s : "(" + s + ")";
    }

    /**
     * Smaller than the line's usual characters and above its baseline. Smaller by glyph height or by
     * font size: one misses what the other catches. Rounds that scale text through the page transform
     * report font sizes unrelated to the glyphs, while an equation font's superscript digits are drawn
     * almost full height.
     */
    private static boolean isRaised(TextPosition p, float size, float points, float baseline) {
        boolean small = p.getHeightDir() < 0.8f * size || p.getFontSizeInPt() < 0.8f * points;
        // 0.3 glyph heights is about 0.2 font sizes, the rise of a superscript but not of a numerator
        // sitting beside a line of larger text.
        return small && baseline - p.getYDirAdj() > 0.3f * size;
    }

    /** The font size most of the line's characters have. */
    private static float commonPoints(List<TextPosition> glyphs) {
        Map<Float, Integer> counts = new HashMap<>();
        for (TextPosition p : glyphs) counts.merge(Math.round(p.getFontSizeInPt() * 2) / 2f, 1, Integer::sum);
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(0f);
    }

    /** The glyph height most of the line's characters have, in page units. */
    private static float commonSize(List<TextPosition> glyphs) {
        Map<Float, Integer> counts = new HashMap<>();
        for (TextPosition p : glyphs) counts.merge(Math.round(p.getHeightDir() * 4) / 4f, 1, Integer::sum);
        return counts.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(0f);
    }

    /** The median baseline of the characters at the common size. */
    private static float baseline(List<TextPosition> glyphs, float size) {
        List<Float> ys = new ArrayList<>();
        for (TextPosition p : glyphs) if (Math.abs(p.getHeightDir() - size) <= 0.25f) ys.add(p.getYDirAdj());
        Collections.sort(ys);
        return ys.isEmpty() ? 0 : ys.get(ys.size() / 2);
    }

    /** "2" as "²"; text without superscript characters for all of it as "^(1/6)". */
    static String superscript(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            int i = PLAIN.indexOf(c);
            if (i < 0) return "^(" + s + ")";
            out.append(SUPERSCRIPT.charAt(i));
        }
        return out.toString();
    }

    /**
     * Finds the square root signs drawn on a page: a check mark, about as wide as it is tall, with a
     * thin bar starting at its top right corner. Returns each check mark's box, with y measured from
     * the top of the page like {@link TextPosition#getYDirAdj()}.
     */
    static final class Radicals extends PDFGraphicsStreamEngine {
        private final GeneralPath path = new GeneralPath();
        private final List<Rectangle2D> shapes = new ArrayList<>();
        private final float pageHeight;

        private Radicals(PDPage page) {
            super(page);
            pageHeight = page.getCropBox().getHeight();
        }

        static List<Rectangle2D> on(PDPage page) {
            Radicals r = new Radicals(page);
            try {
                r.processPage(page);
            } catch (IOException | RuntimeException e) {
                return new ArrayList<>(); // without the drawings the text is still worth having
            }
            return find(r.shapes);
        }

        /** The check marks among the shapes, each followed by its bar. */
        static List<Rectangle2D> find(List<Rectangle2D> shapes) {
            List<Rectangle2D> found = new ArrayList<>();
            for (Rectangle2D c : shapes) {
                double h = c.getHeight();
                if (h <= 0 || c.getWidth() < 0.3 * h || c.getWidth() > 1.2 * h) continue;
                for (Rectangle2D bar : shapes) {
                    if (bar != c && bar.getHeight() < 0.2 * h && bar.getWidth() > 0.3 * c.getWidth()
                            && Math.abs(bar.getMinX() - c.getMaxX()) < 0.25 * h && Math.abs(bar.getMinY() - c.getMinY()) < 0.25 * h) {
                        found.add(c);
                        break;
                    }
                }
            }
            return found;
        }

        private void paint() {
            Rectangle2D b = path.getBounds2D();
            path.reset();
            if (b.getWidth() == 0 && b.getHeight() == 0) return; // nothing drawn
            shapes.add(new Rectangle2D.Double(b.getMinX(), pageHeight - b.getMaxY(), b.getWidth(), b.getHeight()));
        }

        @Override public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            path.moveTo(p0.getX(), p0.getY());
            path.lineTo(p1.getX(), p1.getY());
            path.lineTo(p2.getX(), p2.getY());
            path.lineTo(p3.getX(), p3.getY());
            path.closePath();
        }
        @Override public void moveTo(float x, float y) { path.moveTo(x, y); }
        @Override public void lineTo(float x, float y) { path.lineTo(x, y); }
        @Override public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) { path.curveTo(x1, y1, x2, y2, x3, y3); }
        @Override public Point2D getCurrentPoint() { return path.getCurrentPoint(); }
        @Override public void closePath() { path.closePath(); }
        @Override public void endPath() { path.reset(); }
        @Override public void strokePath() { paint(); }
        @Override public void fillPath(int windingRule) { paint(); }
        @Override public void fillAndStrokePath(int windingRule) { paint(); }
        @Override public void clip(int windingRule) { }
        @Override public void drawImage(PDImage image) { }
        @Override public void shadingFill(COSName shadingName) { }
    }
}
