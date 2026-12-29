import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.prefs.Preferences;

/**
 * Quizzes a student from a Google Doc. Paste the link of a publicly readable doc, press Start, and
 * the first question is shown in the text pane and read aloud. Then it waits: Answer reads the
 * answer line, and once it has been read, Next says "Next question" and reads the next one. See {@link QuizSession} for the
 * flow, {@link QuizDoc} for how questions are found and {@link SpokenText} for how math is read.
 *
 * Speech comes from the speech module: ollama phonon through {@link OllamaSpeech}, fed chunk by chunk
 * through a {@link SpeechPipeline}. Run with {@code ./gradlew :quiz-reader:run} or
 * {@code java -jar quiz-reader/build/libs/quiz-reader.jar}.
 */
public class QuizReader extends JFrame {

    private static final String[] SPEEDS = {"0.75x", "1x", "1.25x", "1.5x", "1.75x", "2x"};
    private static final String HINT = "Paste the link of a Google Doc that anyone with the link can view, then press Start.";

    private final Preferences prefs = Preferences.userRoot().node("dev/zhihua/quiz-reader");
    private final JTextField link = new JTextField(prefs.get("link", ""));
    private final JComboBox<String> voice = new JComboBox<>(OllamaSpeech.DEFAULT_VOICES);
    private final JComboBox<String> speed = new JComboBox<>(SPEEDS);
    private final JButton startButton = new JButton("Start");
    private final JButton answerButton = new JButton("Answer");
    private final JButton nextButton = new JButton("Next");
    private final JTextArea text = new JTextArea();
    private final JLabel status = new JLabel(HINT);
    private final JLabel progress = new JLabel(" ");
    private final OllamaSpeech speech = new OllamaSpeech(this, message -> SwingUtilities.invokeLater(() -> progress.setText(message)));
    private final Voice speaker = new Voice();
    private QuizSession session;
    private boolean loading;

    public static void main(String[] args) {
        System.setProperty("apple.awt.application.name", "Quiz Reader");
        SwingUtilities.invokeLater(() -> new QuizReader().setVisible(true));
    }

    QuizReader() {
        super("Quiz Reader");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                speaker.stop();
            }
        });

        JPanel top = new JPanel(new BorderLayout(6, 6));
        top.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        top.add(new JLabel("Google Doc:"), BorderLayout.WEST);
        link.setToolTipText("A docs.google.com/document link; a link to one tab reads only that tab");
        link.addActionListener(e -> start());
        top.add(link, BorderLayout.CENTER);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        startButton.setToolTipText("Read the doc and start at the first question");
        startButton.addActionListener(e -> start());
        answerButton.setToolTipText("Read the answer to this question");
        answerButton.addActionListener(e -> answer());
        nextButton.setToolTipText("Go on to the next question (after the answer has been read)");
        nextButton.addActionListener(e -> next());
        controls.add(startButton);
        controls.add(answerButton);
        controls.add(nextButton);
        controls.add(new JLabel("   Voice:"));
        voice.setEditable(true);
        voice.setSelectedItem(prefs.get("voice", OllamaSpeech.DEFAULT_VOICES[0]));
        voice.addActionListener(e -> prefs.put("voice", currentVoice()));
        controls.add(voice);
        controls.add(new JLabel(" Speed:"));
        speed.setSelectedItem(prefs.get("speed", "1x"));
        speed.addActionListener(e -> applySpeed());
        controls.add(speed);
        applySpeed();

        JPanel north = new JPanel(new BorderLayout(0, 6));
        north.add(top, BorderLayout.NORTH);
        north.add(controls, BorderLayout.SOUTH);

        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 18));
        text.setMargin(new Insets(10, 10, 10, 10));
        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(8, 8, 4, 8), scroll.getBorder()));

        JPanel south = new JPanel(new BorderLayout(12, 0));
        south.setBorder(BorderFactory.createEmptyBorder(0, 10, 8, 10));
        south.add(status, BorderLayout.CENTER);
        progress.setForeground(Color.GRAY);
        south.add(progress, BorderLayout.EAST);

        add(north, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        add(south, BorderLayout.SOUTH);
        setSize(720, 480);
        setLocationRelativeTo(null);
        updateButtons();
    }

    /** "1.5x" to 1.5; anything unreadable means normal speed. */
    static double parseSpeed(String label) {
        try {
            return Double.parseDouble(label.strip().replaceFirst("[xX×]$", ""));
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }

    private void applySpeed() {
        String label = String.valueOf(speed.getSelectedItem());
        prefs.put("speed", label);
        speech.setRate(parseSpeed(label));
    }

    private String currentVoice() {
        return String.valueOf(voice.getEditor().getItem()).strip();
    }

    private void start() {
        String doc = link.getText().strip();
        if (doc.isEmpty()) {
            status.setText(HINT);
            return;
        }
        prefs.put("link", doc);
        speaker.stop();
        session = null;
        loading = true;
        updateButtons();
        status.setText("Reading the doc...");
        CompletableFuture.supplyAsync(() -> {
            try {
                return QuizDoc.parse(QuizDoc.download(doc));
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }).whenComplete((questions, error) -> SwingUtilities.invokeLater(() -> loaded(questions, error)));
    }

    private void loaded(List<QuizDoc.Question> questions, Throwable error) {
        loading = false;
        if (error != null) {
            Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            status.setText(cause.getMessage());
        } else if (questions.isEmpty()) {
            status.setText("No questions found. Each answer should be on its own line starting with \"ANSWER:\".");
        } else {
            session = new QuizSession(questions, new Screen(), speaker);
            session.start();
        }
        updateButtons();
    }

    private void answer() {
        if (session != null) session.answer();
        updateButtons();
    }

    private void next() {
        if (session != null) session.next();
        updateButtons();
    }

    private void updateButtons() {
        startButton.setEnabled(!loading);
        answerButton.setEnabled(session != null && session.canAnswer());
        nextButton.setEnabled(session != null && session.canGoNext());
    }

    private final class Screen implements QuizSession.Screen {
        public void show(String s) {
            text.setText(s);
            text.setCaretPosition(0);
        }

        public void append(String s) {
            text.append(s);
        }

        public String text() {
            return text.getText();
        }

        public void status(String message) {
            status.setText(message);
            updateButtons();
        }
    }

    /** Reads chunks with ollama phonon; a newer {@link #say} or a {@link #stop} silences the previous one. */
    private final class Voice implements QuizSession.Voice {
        private SpeechPipeline pipeline;

        public void say(List<String> chunks, Runnable onDone) {
            stop();
            String voiceName = currentVoice();
            SpeechPipeline p = new SpeechPipeline(chunk -> speech.synthesize(chunk, voiceName), speech, speech::cancel);
            pipeline = p;
            p.start(chunks, new SpeechPipeline.Listener() {
                public void status(String message) { whileCurrent(p, () -> progress.setText(message)); }
                public void done() { whileCurrent(p, () -> { progress.setText(" "); onDone.run(); }); }
                public void stopped() { }
                public void failed(Throwable t) {
                    whileCurrent(p, () -> {
                        progress.setText(" ");
                        status.setText("Speech failed: " + t.getMessage());
                        JOptionPane.showMessageDialog(QuizReader.this, "Speech failed:\n" + t.getMessage(),
                                "Quiz Reader", JOptionPane.ERROR_MESSAGE);
                    });
                }
            });
        }

        public void stop() {
            SpeechPipeline p = pipeline;
            pipeline = null;
            if (p != null) p.stop();
            progress.setText(" ");
        }

        /** Runs {@code update} on the event thread unless {@code p} has been stopped or replaced meanwhile. */
        private void whileCurrent(SpeechPipeline p, Runnable update) {
            SwingUtilities.invokeLater(() -> {
                if (pipeline == p) update.run();
            });
        }
    }
}
