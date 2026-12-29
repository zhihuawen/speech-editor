import java.util.ArrayList;
import java.util.List;

/**
 * Goes through the questions one at a time. {@link #start()} shows and reads the first question,
 * then waits. {@link #answer()} reads the answer line and waits again. Once the answer has been read,
 * {@link #next()} says "Next question" and reads the next one. After the last answer it says that was
 * the last question.
 *
 * Answer pressed while a question is still being read cuts it short and reads the answer. Next is
 * only possible after the answer has been read to the end.
 *
 * All calls, including the {@link Voice}'s done callbacks, happen on one thread (the Swing event
 * thread in the app).
 */
final class QuizSession {

    /** The text pane and status line. */
    interface Screen {
        void show(String text);
        void append(String text);
        /** What the pane holds now, as the user may have edited it. */
        String text();
        void status(String message);
    }

    interface Voice {
        /** Reads the chunks one after another, then calls {@code onDone}, unless stopped first. */
        void say(List<String> chunks, Runnable onDone);
        void stop();
    }

    /**
     * QUESTION: the question is being read or waits for Answer. ANSWER: the answer is being read.
     * ANSWERED: the answer has been read and Next can go on. FINISHED: the last answer has been read.
     */
    enum Phase { QUESTION, ANSWER, ANSWERED, FINISHED }

    static final String NEXT_QUESTION = "Next question.";
    static final String LAST_QUESTION = "That was the last question.";
    /** Characters per synthesis request; a short first chunk gets the first words out sooner. */
    static final int CHUNK_CHARS = 280;

    private final List<QuizDoc.Question> questions;
    private final Screen screen;
    private final Voice voice;
    private int index = -1;
    private Phase phase = Phase.FINISHED;

    QuizSession(List<QuizDoc.Question> questions, Screen screen, Voice voice) {
        if (questions.isEmpty()) throw new IllegalArgumentException("no questions");
        this.questions = List.copyOf(questions);
        this.screen = screen;
        this.voice = voice;
    }

    void start() {
        voice.stop();
        ask(0, false);
    }

    /** Reads the answer to the question on screen; does nothing unless a question is waiting for it. */
    void answer() {
        if (phase != Phase.QUESTION) return;
        voice.stop();
        phase = Phase.ANSWER;
        QuizDoc.Question q = questions.get(index);
        screen.append("\n\nANSWER: " + q.answer());
        boolean last = index == questions.size() - 1;
        List<String> chunks = chunks("Answer: " + q.answer());
        if (last) chunks.add(LAST_QUESTION);
        screen.status("Question " + (index + 1) + " of " + questions.size() + ": the answer");
        voice.say(chunks, this::answerRead);
    }

    /** Announces and reads the next question; does nothing until the current answer has been read. */
    void next() {
        if (phase != Phase.ANSWERED) return;
        voice.stop();
        ask(index + 1, true);
    }

    boolean canAnswer() {
        return phase == Phase.QUESTION;
    }

    boolean canGoNext() {
        return phase == Phase.ANSWERED;
    }

    Phase phase() {
        return phase;
    }

    /** 0-based index of the question on screen. */
    int index() {
        return index;
    }

    int size() {
        return questions.size();
    }

    private void answerRead() {
        if (index + 1 < questions.size()) {
            phase = Phase.ANSWERED;
            screen.status("Question " + (index + 1) + " of " + questions.size() + " done. Press Next for the next question.");
        } else {
            phase = Phase.FINISHED;
            screen.status("All " + questions.size() + " questions done. Press Start to go again.");
        }
    }

    private void ask(int i, boolean announce) {
        index = i;
        phase = Phase.QUESTION;
        screen.show(questions.get(i).display());
        List<String> chunks = new ArrayList<>();
        if (announce) chunks.add(NEXT_QUESTION);
        chunks.addAll(chunks(screen.text()));
        screen.status("Question " + (i + 1) + " of " + questions.size() + ". Press Answer when you're ready.");
        voice.say(chunks, () -> { });
    }

    private static List<String> chunks(String text) {
        return new ArrayList<>(TextChunker.chunks(SpokenText.of(text), CHUNK_CHARS));
    }
}
