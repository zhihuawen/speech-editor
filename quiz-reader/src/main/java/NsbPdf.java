import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The questions in the text of a National Science Bowl round PDF (see {@link PdfText}). Each one is
 * a {@code TOSS-UP} or {@code BONUS} line, then a line like
 * {@code 1) GENERAL SCIENCE  Multiple Choice  Which of the following …} that may wrap onto more lines,
 * the W) X) Y) Z) choices for multiple choice, and an {@code ANSWER:} line that may wrap too. Page
 * headers and footers ({@code ROUND 8}, {@code Round 8   Page 1}) are skipped.
 *
 * The question's lines are joined into sentences again, with each choice on its own line. Leftover
 * denominator lines of stacked fractions are dropped where the PDF spells the fraction out in a
 * {@code [bracket]} hint anyway.
 */
final class NsbPdf {

    private static final Pattern KIND = Pattern.compile("^(TOSS-?UP|BONUS)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADER = Pattern.compile(
            "^(\\d+)\\)\\s*([A-Z][A-Z ,&/-]*[A-Z])\\s+(Multiple Choice|Short Answer)\\s*(.*)$");
    private static final Pattern ANSWER = Pattern.compile("^ANSWER\\s*:\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_LINE = Pattern.compile("^(ROUND \\d+|.*\\bPage \\d+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHOICE = Pattern.compile("^[WXYZ]\\)\\s.*");

    private NsbPdf() {
    }

    /** Whether {@code text} looks like an NSB round: it has numbered category headers. */
    static boolean looksLikeRound(String text) {
        int headers = 0;
        for (String line : text.split("\\r?\\n")) if (HEADER.matcher(line.strip()).matches() && ++headers >= 2) return true;
        return false;
    }

    static List<QuizDoc.Question> parse(String text) {
        List<QuizDoc.Question> questions = new ArrayList<>();
        String kind = "";
        Builder current = null;
        boolean inAnswer = false;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.strip().replaceAll("\\s+", " ");
            if (PAGE_LINE.matcher(line).matches()) continue;
            if (line.isEmpty()) {
                inAnswer = false; // an answer ends at the blank line after it
                continue;
            }
            Matcher k = KIND.matcher(line);
            Matcher h = HEADER.matcher(line);
            Matcher a = ANSWER.matcher(line);
            if (k.matches()) {
                kind = k.group(1).toUpperCase(Locale.ROOT).replace("TOSSUP", "TOSS-UP");
                inAnswer = false;
            } else if (h.matches()) {
                if (current != null) current.addTo(questions);
                current = new Builder(kind, h.group(1), category(h.group(2)), h.group(3));
                current.addLine(h.group(4));
                inAnswer = false;
            } else if (current == null) {
                continue; // anything before the first question
            } else if (a.matches()) {
                current.answer.append(a.group(1));
                inAnswer = true;
            } else if (inAnswer) {
                current.answer.append(' ').append(line);
            } else if (current.answer.length() == 0) {
                current.addLine(line);
            }
        }
        if (current != null) current.addTo(questions);
        return questions;
    }

    /** "EARTH AND SPACE SCIENCE" to "Earth and Space": one name per subject, in title case. */
    static String category(String upper) {
        String name = upper.strip().replaceAll("\\s+", " ");
        if (name.equals("EARTH AND SPACE SCIENCE")) name = "EARTH AND SPACE";
        StringBuilder out = new StringBuilder();
        for (String word : name.toLowerCase(Locale.ROOT).split(" ")) {
            if (out.length() > 0) out.append(' ');
            out.append(word.equals("and") || word.equals("of") ? word
                    : Character.toUpperCase(word.charAt(0)) + word.substring(1));
        }
        return out.toString();
    }

    private static final class Builder {
        final String heading;
        final String category;
        final List<String> lines = new ArrayList<>();
        final StringBuilder answer = new StringBuilder();

        Builder(String kind, String number, String category, String type) {
            this.heading = (kind.isEmpty() ? "" : kind + " ") + number + " · " + category + " · " + type;
            this.category = category;
        }

        /** Joins wrapped lines back into one, keeping each W) X) Y) Z) choice on a line of its own. */
        void addLine(String line) {
            if (line.isEmpty()) return;
            String last = lines.isEmpty() ? "" : lines.get(lines.size() - 1);
            if (PdfText.isMathOnly(line) && (last.endsWith("]") || last.lastIndexOf('[') > last.lastIndexOf(']'))) {
                return; // a fraction's denominator next to (or inside) the [hint] that spells the fraction out
            }
            if (lines.isEmpty() || CHOICE.matcher(line).matches()) {
                lines.add(line);
            } else {
                lines.set(lines.size() - 1, last + " " + line);
            }
        }

        void addTo(List<QuizDoc.Question> questions) {
            if (lines.isEmpty() && answer.length() == 0) return;
            questions.add(new QuizDoc.Question(heading, String.join("\n", lines), answer.toString().strip(), category));
        }
    }
}
