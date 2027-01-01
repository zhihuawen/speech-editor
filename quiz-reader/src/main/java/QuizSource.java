import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Where the questions come from: a Google Doc link ({@link QuizDoc}), or the link or file path of an
 * NSB round PDF ({@link PdfText}, {@link NsbPdf}). A link or file that isn't a PDF is read as text
 * with the same rules as a Google Doc.
 */
final class QuizSource {

    static final String ALL = "All";
    /** The Middle School National Science Bowl subjects, offered in the Type box before anything is loaded. */
    static final List<String> NSB_TYPES =
            List.of("Math", "General Science", "Physical Science", "Life Science", "Earth and Space", "Energy");

    private QuizSource() {
    }

    static List<QuizDoc.Question> load(String link) throws IOException, InterruptedException {
        String s = link.strip();
        if (QuizDoc.isGoogleDoc(s)) return QuizDoc.parse(QuizDoc.download(s));
        byte[] data = read(s);
        if (isPdf(data)) return NsbPdf.parse(PdfText.of(data));
        String text = new String(data, StandardCharsets.UTF_8);
        return NsbPdf.looksLikeRound(text) ? NsbPdf.parse(text) : QuizDoc.parse(text);
    }

    /** The questions of {@code type}, or all of them for {@link #ALL}. */
    static List<QuizDoc.Question> filter(List<QuizDoc.Question> questions, String type) {
        if (type == null || type.isBlank() || type.equals(ALL)) return questions;
        List<QuizDoc.Question> out = new ArrayList<>();
        for (QuizDoc.Question q : questions) if (q.category().equalsIgnoreCase(type)) out.add(q);
        return out;
    }

    /** The types the questions have, in the order they first appear. */
    static Set<String> types(List<QuizDoc.Question> questions) {
        Set<String> types = new LinkedHashSet<>();
        for (QuizDoc.Question q : questions) if (!q.category().isEmpty()) types.add(q.category());
        return types;
    }

    static boolean isPdf(byte[] data) {
        return data.length >= 5 && new String(data, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-");
    }

    /** The bytes behind an http(s) link, a file: URL or a file path (~ for the home folder). */
    private static byte[] read(String link) throws IOException, InterruptedException {
        String lower = link.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return download(URI.create(link.replace(" ", "%20")));
        Path path = lower.startsWith("file:") ? Path.of(URI.create(link))
                : Path.of(link.startsWith("~/") ? System.getProperty("user.home") + link.substring(1) : link);
        if (!Files.isRegularFile(path)) {
            throw new IOException("That isn't a Google Doc link, a web link or a file on this Mac: " + link);
        }
        return Files.readAllBytes(path);
    }

    private static byte[] download(URI uri) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).GET().build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("Couldn't download " + uri + " (HTTP " + response.statusCode() + ").");
        }
        return response.body();
    }
}
