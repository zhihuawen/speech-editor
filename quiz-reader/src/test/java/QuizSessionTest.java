import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizSessionTest {

    /** Records what was shown and said; {@link #finish()} plays the part of speech reaching its end. */
    static final class Fake implements QuizSession.Screen, QuizSession.Voice {
        String text = "";
        String status = "";
        final List<List<String>> said = new ArrayList<>();
        Runnable onDone;
        int stops;

        public void show(String s) { text = s; }
        public void append(String s) { text += s; }
        public String text() { return text; }
        public void status(String message) { status = message; }
        public void say(List<String> chunks, Runnable done) { said.add(chunks); onDone = done; }
        public void stop() { stops++; onDone = null; }

        void finish() {
            Runnable r = onDone;
            onDone = null;
            r.run();
        }

        List<String> lastSaid() { return said.get(said.size() - 1); }
    }

    static final List<QuizDoc.Question> QUESTIONS = List.of(
            new QuizDoc.Question("TOSS-UP 2 · Short Answer", "How many x-intercepts does y = 7x² + 4x + 12 have?", "0"),
            new QuizDoc.Question("BONUS 2 · Short Answer", "What is 2 + 2?", "4"));

    @Test
    void startShowsAndReadsTheFirstQuestionThenWaits() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        assertEquals("TOSS-UP 2 · Short Answer\nHow many x-intercepts does y = 7x² + 4x + 12 have?", f.text);
        assertEquals(List.of("toss-up 2, Short Answer. How many x-intercepts does y equals 7x squared plus 4x plus 12 have?"), f.lastSaid());
        assertEquals(QuizSession.Phase.QUESTION, s.phase());
        assertTrue(f.status.startsWith("Question 1 of 2"));
        f.finish(); // the question has been read: nothing more is said until Answer
        assertEquals(1, f.said.size());
        assertEquals(QuizSession.Phase.QUESTION, s.phase());
    }

    @Test
    void answerReadsTheAnswerAndWaitsForNext() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        assertFalse(s.canGoNext()); // the question is being read
        f.finish();
        assertFalse(s.canGoNext()); // the question has been read, the answer not yet
        assertTrue(s.canAnswer());
        s.answer();
        assertTrue(f.text.endsWith("have?\n\nANSWER: 0"), f.text);
        assertEquals(List.of("Answer: 0."), f.lastSaid());
        assertEquals(QuizSession.Phase.ANSWER, s.phase());
        assertFalse(s.canGoNext()); // the answer is still being read
        assertFalse(s.canAnswer());
        s.next(); // too early: ignored
        assertEquals(0, s.index());
        f.finish();
        assertEquals(QuizSession.Phase.ANSWERED, s.phase());
        assertTrue(s.canGoNext());
        assertTrue(f.status.contains("Press Next"), f.status);
        assertEquals(2, f.said.size()); // nothing more is said until Next
    }

    @Test
    void nextAnnouncesAndReadsTheNextQuestion() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        s.answer();
        f.finish();
        s.next();
        assertEquals("BONUS 2 · Short Answer\nWhat is 2 + 2?", f.text);
        assertEquals(List.of(QuizSession.NEXT_QUESTION, "bonus 2, Short Answer. What is 2 plus 2?"), f.lastSaid());
        assertEquals(1, s.index());
        assertEquals(QuizSession.Phase.QUESTION, s.phase());
        assertFalse(s.canGoNext());
        s.answer(); // answer again, on the new question
        assertEquals(List.of("Answer: 4.", QuizSession.LAST_QUESTION), f.lastSaid());
    }

    @Test
    void theLastAnswerSaysSoAndFinishes() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        s.answer();
        f.finish();
        s.next();
        s.answer();
        assertEquals(List.of("Answer: 4.", QuizSession.LAST_QUESTION), f.lastSaid());
        f.finish();
        assertEquals(QuizSession.Phase.FINISHED, s.phase());
        assertFalse(s.canGoNext());
        assertFalse(s.canAnswer());
        assertTrue(f.status.startsWith("All 2 questions done"));
        int said = f.said.size();
        s.answer(); // nothing left
        s.next();
        assertEquals(said, f.said.size());
    }

    @Test
    void answerDuringTheQuestionCutsItShort() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        int stops = f.stops;
        s.answer(); // the question is still being read
        assertEquals(stops + 1, f.stops);
        assertEquals(List.of("Answer: 0."), f.lastSaid());
    }

    @Test
    void answerPressedAgainDoesNotRepeatOrSkip() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        s.answer();
        s.answer(); // the answer is still being read
        assertEquals(2, f.said.size());
        assertEquals(0, s.index());
        assertEquals(QuizSession.Phase.ANSWER, s.phase());
    }

    @Test
    void startAgainGoesBackToTheFirstQuestion() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        s.answer();
        f.finish();
        s.next();
        s.start();
        assertEquals(0, s.index());
        assertEquals(QuizSession.Phase.QUESTION, s.phase());
        assertTrue(f.text.startsWith("TOSS-UP 2"));
    }

    @Test
    void repeatReadsTheQuestionAgainAndStillWaitsForAnswer() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        assertFalse(s.canRepeat()); // nothing asked yet
        s.start();
        List<String> question = f.lastSaid();
        assertTrue(s.canRepeat()); // even while the question is still being read
        int stops = f.stops;
        s.repeat();
        assertEquals(stops + 1, f.stops);
        assertEquals(question, f.lastSaid()); // no "Next question" this time
        assertEquals(QuizSession.Phase.QUESTION, s.phase());
        f.finish();
        assertTrue(s.canAnswer());
        s.answer();
        assertEquals(List.of("Answer: 0."), f.lastSaid());
    }

    @Test
    void repeatReadsThePaneAsEdited() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        f.text = "What is 3 + 3?";
        s.repeat();
        assertEquals(List.of("What is 3 plus 3?"), f.lastSaid());
    }

    @Test
    void afterTheAnswerRepeatReadsOnlyTheQuestionAndNextStaysOn() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        List<String> question = f.lastSaid();
        s.answer();
        assertFalse(s.canRepeat()); // the answer is being read
        int said = f.said.size();
        s.repeat();
        assertEquals(said, f.said.size());
        f.finish();
        assertTrue(s.canRepeat());
        s.repeat();
        assertEquals(question, f.lastSaid());
        assertEquals(QuizSession.Phase.ANSWERED, s.phase());
        assertTrue(s.canGoNext());
        s.next(); // cuts the repeat short
        assertEquals(1, s.index());
        assertEquals(QuizSession.NEXT_QUESTION, f.lastSaid().get(0));
    }

    @Test
    void theLastQuestionCanBeRepeatedAfterTheEnd() {
        Fake f = new Fake();
        QuizSession s = new QuizSession(QUESTIONS, f, f);
        s.start();
        s.answer();
        f.finish();
        s.next();
        s.answer();
        f.finish();
        assertEquals(QuizSession.Phase.FINISHED, s.phase());
        s.repeat();
        assertEquals(List.of("bonus 2, Short Answer. What is 2 plus 2?"), f.lastSaid());
        assertEquals(QuizSession.Phase.FINISHED, s.phase());
    }
}
