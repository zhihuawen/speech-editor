import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites quiz text the way a quiz reader would say it, so the voice doesn't trip over math:
 * x² is "x squared", √25 "the square root of 25", log₃ "log base 3", –10 "negative 10", 1/7
 * "1 over 7". A "(read as: …)" hint replaces the expression it follows, and so does a hint in square
 * brackets as NSB papers write them ("85² [85 squared]"); a bracketed pronunciation guide
 * ("Arrhenius [ahr-RAY-nee-oos]") is left out, and a single bracketed word ("[yields]") is read where
 * it stands. A line written in capitals (most answers: "ANSWER: HYPOTENUSE") is lowered so its words
 * are said, not spelled out, while acronyms in ordinary sentences (DNA, SI) are kept. Every line ends
 * in a stop so multiple-choice options get a pause between them.
 */
final class SpokenText {

    /**
     * A reading hint: "(read as: …)", "(read as …)", and the looser "Read as: …" with a bracket missing
     * or none at all, in which case it runs to the end of the line.
     */
    private static final Pattern READ_AS =
            Pattern.compile("\\s*(?:\\(\\s*read as:?|\\bread as:)\\s*([^)]*)\\)?", Pattern.CASE_INSENSITIVE);
    /**
     * A hint in square brackets: words, numbers and simple punctuation only, so that math in brackets
     * ("[8 + (2 – 10)]", "[–10, 5]") is not taken for one.
     */
    private static final Pattern BRACKET_HINT = Pattern.compile("\\s*\\[([A-Za-z0-9 ,.'’-]*[A-Za-z]{2,}[A-Za-z0-9 ,.'’-]*)\\]");
    /** A multiple-choice option label at the start of a line or of the answer: "W) ", "Answer: X) ". */
    private static final Pattern OPTION = Pattern.compile("^((?i:answer\\s*:\\s*)?)([A-Z])\\)\\s+");
    private static final Pattern FUNCTION_NAMES = Pattern.compile("(?i)log|ln|sin|cos|tan|sec|csc|cot");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{2,}");
    private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[?.,:;!]+$");

    private static final String SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁽⁾ˣⁿ";
    private static final String SUPERSCRIPT_PLAIN = "0123456789+-()xn";
    /** A run of superscript characters, which may have spaces between them ("2⁽ˣ ⁺ ¹⁾"). */
    private static final Pattern SUPERSCRIPT_RUN =
            Pattern.compile("\\s?([" + SUPERSCRIPTS + "](?:\\s*[" + SUPERSCRIPTS + "])*)");
    private static final String SUBSCRIPTS = "₀₁₂₃₄₅₆₇₈₉₊₋ₓₙᵣ";
    private static final String SUBSCRIPT_PLAIN = "0123456789+-xnr";
    private static final Pattern SUBSCRIPT_RUN = Pattern.compile("([" + SUBSCRIPTS + "]+)");
    private static final Pattern CARET_POWER = Pattern.compile("\\^\\s*(\\(?[^\\s)]+\\)?)");
    /** A dash used as a minus sign right before a number, letter or bracket: "–10", "(−x". */
    private static final Pattern NEGATIVE = Pattern.compile("(^|[\\s(\\[=,])[–−-](?=[\\dA-Za-z(√π.])");
    private static final Pattern MINUS = Pattern.compile("\\s*−\\s*|\\s+-\\s+"
            + "|(?:(?<=[\\d)\\]])|(?<=\\b[A-Za-z]))\\s*–\\s*|\\s*–\\s*(?=[\\d(√π]|[A-Za-z]\\b)");
    /** An en dash left between words is punctuation, not a minus sign. */
    private static final Pattern DASH = Pattern.compile("\\s*–\\s*");
    /** A whole number and a fraction, 3 4/7: "3 and 4 over 7". */
    private static final Pattern MIXED_NUMBER = Pattern.compile("(?<![\\d.,/])(\\d+) (\\d+/\\d+)(?![\\d/])");
    private static final Pattern FRACTION = Pattern.compile("(?<=[\\dπ)])\\s*/\\s*(?=[\\dπ(])");
    private static final Pattern DEGREES = Pattern.compile("(?<=\\d)\\s*[º°]");
    private static final Pattern ROUND_WORDS = Pattern.compile("\\b(TOSS-?UP|BONUS)\\b");
    /** A root right after a number: 5√3 is "5 root 3". */
    private static final Pattern NUMBER_ROOT = Pattern.compile("(?<=[\\d)])\\s*√");
    private static final Pattern ENDS_IN_STOP = Pattern.compile(".*[.?!:;,]$");

    private static final String[][] SYMBOLS = {
            {"√", " the square root of "}, {"∛", " the cube root of "}, {"π", " pi "},
            {"×", " times "}, {"⋅", " times "}, {"÷", " divided by "}, {"\u00B7", ", "}, {"\u0387", ", "}, {"•", ", "},
            {"≥", " greater than or equal to "}, {"≤", " less than or equal to "}, {"≠", " does not equal "},
            {"=", " equals "}, {"+", " plus "}, {"<", " less than "}, {">", " greater than "},
            {"½", " one half "}, {"⅓", " one third "}, {"¼", " one quarter "}, {"¾", " three quarters "},
            {"º", " degrees "}, {"°", " degrees "}, {"θ", " theta "}, {"∞", " infinity "}, {"∪", " union "},
    };

    private SpokenText() {
    }

    /** {@code text} as it should be spoken, line by line. */
    static String of(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            String spoken = line(line);
            if (!spoken.isEmpty()) lines.add(spoken);
        }
        return String.join("\n", lines);
    }

    private static String line(String line) {
        // Soft hyphens and the Unicode hyphen (some docs have "a -\u00AD\u2010 2") are a plain hyphen.
        String s = plainLetters(line.replace("\u00AD", "").replace("-\u2010", "-").replace('\u2010', '-')).strip();
        String label = "";
        Matcher option = OPTION.matcher(s);
        if (option.find()) {
            label = option.group(1) + option.group(2) + ", ";
            s = s.substring(option.end());
        }
        s = readAs(s);
        s = bracketHints(s);
        s = NUMBER_ROOT.matcher(s).replaceAll(" root ");
        s = superscripts(s);
        s = subscripts(s);
        s = CARET_POWER.matcher(s).replaceAll(m -> Matcher.quoteReplacement(" to the power of " + m.group(1)));
        s = DEGREES.matcher(s).replaceAll(" degrees");
        s = MIXED_NUMBER.matcher(s).replaceAll("$1 and $2");
        s = FRACTION.matcher(s).replaceAll(" over ");
        s = NEGATIVE.matcher(s).replaceAll("$1negative ");
        s = MINUS.matcher(s).replaceAll(" minus ");
        s = DASH.matcher(s).replaceAll(", ");
        for (String[] symbol : SYMBOLS) s = s.replace(symbol[0], symbol[1]);
        s = ROUND_WORDS.matcher(s).replaceAll(m -> m.group(1).startsWith("B") ? "bonus" : "toss-up");
        if (mostlyCapitals(s)) s = s.toLowerCase(Locale.ROOT);
        s = (label + s).replaceAll("\\s+", " ").replaceAll(" ([,.;:?!])", "$1").replaceAll(",+", ",").strip();
        if (s.isEmpty()) return s;
        return ENDS_IN_STOP.matcher(s).matches() ? s : s + ".";
    }

    /**
     * Puts each "(read as: …)" hint in place of the expression before it. The expression is the run of
     * words just before the hint that have no real word in them ("12 + (√25 − √16)²", "log₁₀ 10²⁰?");
     * words the hint itself starts with ("if a ≤ 0 (read as: if a is …)") are dropped too.
     */
    static String readAs(String s) {
        Matcher m = READ_AS.matcher(s);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String before = s.substring(last, m.start());
            String spoken = m.group(1).strip().replaceAll("\\s+-\\s+", ", "); // "open parenthesis - k - closed"
            int start = expressionStart(before);
            String expression = before.substring(start);
            Matcher punctuation = TRAILING_PUNCTUATION.matcher(expression.strip());
            String keep = punctuation.find() ? punctuation.group() : "";
            String lead = start == before.length() ? before : dropRepeatedWords(before.substring(0, start), spoken);
            out.append(lead);
            if (start < before.length()) {
                if (!lead.isEmpty() && !lead.endsWith(" ")) out.append(' ');
                out.append(spoken).append(keep);
            }
            last = m.end();
        }
        return out.append(s.substring(last)).toString();
    }

    /** At least four letters, and seven in ten of them capitals. */
    private static boolean mostlyCapitals(String s) {
        int letters = 0, capitals = 0;
        for (char c : s.toCharArray()) {
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) capitals++;
            }
        }
        return letters >= 4 && capitals * 10 >= letters * 7;
    }

    /** Handles each [bracket] hint: see the class comment. */
    static String bracketHints(String s) {
        Matcher m = BRACKET_HINT.matcher(s);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (m.find()) {
            String before = s.substring(last, m.start());
            String hint = m.group(1).strip();
            if (!hint.contains(" ")) {
                boolean pronunciation = hint.contains("-") || hint.equals(hint.toUpperCase(Locale.ROOT));
                out.append(before).append(pronunciation ? "" : " " + hint);
            } else {
                out.append(readAs(before + " (read as: " + hint + ")"));
            }
            last = m.end();
        }
        return out.append(s.substring(last)).toString();
    }

    /** Mathematical italic and bold letters (𝑥, 𝐀), which PDFs use for variables, as plain ones. */
    private static String plainLetters(String s) {
        StringBuilder out = new StringBuilder();
        s.codePoints().forEach(c -> {
            if (c >= 0x1D400 && c <= 0x1D7FF) out.append(java.text.Normalizer.normalize(new String(Character.toChars(c)), java.text.Normalizer.Form.NFKC));
            else out.appendCodePoint(c);
        });
        return out.toString();
    }

    private static int expressionStart(String before) {
        int start = before.length();
        int i = before.length();
        while (i > 0) {
            int end = i;
            while (end > 0 && Character.isWhitespace(before.charAt(end - 1))) end--;
            int begin = end;
            while (begin > 0 && !Character.isWhitespace(before.charAt(begin - 1))) begin--;
            if (begin == end) break;
            String token = TRAILING_PUNCTUATION.matcher(before.substring(begin, end)).replaceAll("");
            if (WORD.matcher(FUNCTION_NAMES.matcher(token).replaceAll("")).find()) break;
            start = begin;
            i = begin;
        }
        return start;
    }

    /** "Evaluate if" + "if a is less…" gives "Evaluate ": the hint already says those words. */
    private static String dropRepeatedWords(String lead, String spoken) {
        String[] leadWords = lead.strip().split("\\s+");
        String[] spokenWords = spoken.split("\\s+");
        for (int n = Math.min(3, Math.min(leadWords.length, spokenWords.length)); n > 0; n--) {
            boolean same = true;
            for (int k = 0; k < n && same; k++) {
                same = leadWords[leadWords.length - n + k].equalsIgnoreCase(spokenWords[k]);
            }
            if (same) {
                String trimmed = lead.stripTrailing();
                for (int k = 0; k < n; k++) {
                    trimmed = trimmed.substring(0, trimmed.length() - leadWords[leadWords.length - 1 - k].length()).stripTrailing();
                }
                return trimmed.isEmpty() ? "" : trimmed + " ";
            }
        }
        return lead;
    }

    private static String superscripts(String s) {
        return SUPERSCRIPT_RUN.matcher(s).replaceAll(m -> {
            String power = plain(m.group(1).replaceAll("\\s+", ""), SUPERSCRIPTS, SUPERSCRIPT_PLAIN);
            String words = switch (power) {
                case "2" -> " squared";
                case "3" -> " cubed";
                default -> " to the power of " + (power.startsWith("-") ? "negative " + power.substring(1) : power)
                        .replaceAll("(?<=.)-", " minus ").replace("+", " plus ");
            };
            return Matcher.quoteReplacement(words + " ");
        });
    }

    private static String subscripts(String s) {
        Matcher m = SUBSCRIPT_RUN.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String index = plain(m.group(1), SUBSCRIPTS, SUBSCRIPT_PLAIN);
            boolean log = s.substring(0, m.start()).toLowerCase(Locale.ROOT).endsWith("log");
            m.appendReplacement(out, Matcher.quoteReplacement((log ? " base " : " sub ") + index + " "));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String plain(String s, String from, String to) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            int i = from.indexOf(c);
            out.append(i < 0 ? c : to.charAt(i));
        }
        return out.toString();
    }
}
