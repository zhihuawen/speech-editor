import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The questions in a Google Doc. A question is everything since the previous answer up to a line
 * starting with {@code ANSWER:}; when that stretch has a heading like {@code TOSS-UP 2 · Short Answer}
 * or {@code BONUS 4 · Multiple Choice}, the question starts at the heading, so round titles and
 * "Source:" lines above it are left out. A round title like {@code Set 5 Round 9 (Math)} gives the
 * questions after it their category.
 *
 * The doc is read through Google's plain-text export, which needs no sign-in when the doc is shared
 * as "Anyone with the link can view". A link to one tab ({@code ?tab=t.xxx}) reads only that tab.
 */
final class QuizDoc {

    /** {@code category} is the subject, like "Math" or "Life Science", or "" when the source doesn't say. */
    record Question(String heading, String body, String answer, String category) {
        Question(String heading, String body, String answer) {
            this(heading, body, answer, "");
        }

        /** What the text pane shows while the question is read: the heading, then the question. */
        String display() {
            return heading.isEmpty() ? body : heading + "\n" + body;
        }
    }

    private static final Pattern DOC_ID = Pattern.compile("/document/(?:u/\\d+/)?d/([A-Za-z0-9_-]{10,})");
    private static final Pattern BARE_ID = Pattern.compile("[A-Za-z0-9_-]{25,}");
    private static final Pattern TAB = Pattern.compile("[?&#]tab=([A-Za-z0-9._-]+)");
    private static final Pattern ANSWER = Pattern.compile("^ANSWER\\s*:\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    /** "Set 5 Round 9 (Math)": the category is in the brackets. */
    private static final Pattern ROUND_TITLE = Pattern.compile("^Set \\d+ Round \\d+ \\(([^)]+)\\)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEADING =
            Pattern.compile("^(TOSS[- ]?UP|BONUS|QUESTION)\\b.*", Pattern.CASE_INSENSITIVE);

    private QuizDoc() {
    }

    /** Whether {@code link} is a Google Doc link or a bare document ID. */
    static boolean isGoogleDoc(String link) {
        String s = link.strip();
        return (s.contains("docs.google.com") && DOC_ID.matcher(s).find()) || BARE_ID.matcher(s).matches();
    }

    /** The plain-text export URL for a Google Doc link (or a bare document ID). */
    static URI exportUri(String link) {
        String s = link.strip();
        Matcher id = DOC_ID.matcher(s);
        String docId;
        if (id.find()) {
            docId = id.group(1);
        } else if (BARE_ID.matcher(s).matches()) {
            docId = s;
        } else {
            throw new IllegalArgumentException("That doesn't look like a Google Doc link: " + s);
        }
        Matcher tab = TAB.matcher(s);
        String query = "format=txt" + (tab.find() ? "&tab=" + tab.group(1) : "");
        return URI.create("https://docs.google.com/document/d/" + docId + "/export?" + query);
    }

    /** Downloads the doc behind {@code link} as plain text. */
    static String download(String link) throws IOException, InterruptedException {
        URI uri = exportUri(link);
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).GET().build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        String type = response.headers().firstValue("Content-Type").orElse("");
        // A doc that isn't public sends us to the Google sign-in page (HTML) instead of the text.
        if (response.statusCode() != 200 || !type.startsWith("text/plain")) {
            throw new IOException("Couldn't read the doc (HTTP " + response.statusCode() + "). Make sure it is shared as "
                    + "\"Anyone with the link can view\" and, for one tab, that the tab still exists.");
        }
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    /** The questions in the doc's text, in order. Text without any ANSWER line has none. */
    static List<Question> parse(String text) {
        List<Question> questions = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        String category = "";
        for (String raw : text.replace("\uFEFF", "").split("\\r?\\n|\\r")) {
            String line = raw.strip();
            Matcher answer = ANSWER.matcher(line);
            Matcher title = ROUND_TITLE.matcher(line);
            if (title.matches()) {
                category = NsbPdf.category(title.group(1).toUpperCase(java.util.Locale.ROOT));
                pending.add(line);
            } else if (answer.matches()) {
                Question q = question(pending, answer.group(1).strip(), category);
                if (q != null) questions.add(q);
                pending.clear();
            } else if (!line.isEmpty()) {
                pending.add(line);
            }
        }
        return questions;
    }

    private static Question question(List<String> lines, String answer, String category) {
        int heading = -1;
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (HEADING.matcher(lines.get(i)).matches()) {
                heading = i;
                break;
            }
        }
        List<String> body = heading < 0 ? lines : lines.subList(heading + 1, lines.size());
        if (body.isEmpty() && heading < 0) return null;
        return new Question(heading < 0 ? "" : lines.get(heading), String.join("\n", body), answer, category);
    }
}
