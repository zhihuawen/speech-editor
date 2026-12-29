# Quiz Reader

Practice a quiz on your own. Paste the link of a Google Doc full of questions, press **Start**, and
Quiz Reader shows the first question and reads it aloud, then waits. When you have your answer,
press **Answer** to hear the doc's answer line. Once the answer has been read, press **Next**: it
says "Next question" and reads the next one. After the last answer it says "That was the last
question."

## The doc

The doc has to be readable by anyone with the link (Share > General access > Anyone with the link).
Quiz Reader downloads it through Google's plain-text export, so no sign-in is needed. A link to one
tab (`.../edit?tab=t.xxxx`) reads only that tab; a link without a tab reads the whole doc.

Every answer goes on its own line starting with `ANSWER:`. The question is everything between the
previous answer and that line. When there is a heading such as `TOSS-UP 2 · Short Answer` or
`BONUS 4 · Multiple Choice`, the question starts at the heading, and round titles and `Source:`
lines above it are skipped. For example:

```
Set 5 Round 9 (Math)
Source: original PDF

TOSS-UP 2 · Short Answer
How many x-intercepts are there in the parabola with the equation: y = 7x² + 4x + 12?
ANSWER: 0

TOSS-UP 13 · Multiple Choice
Minuends and subtrahends are used in which of the following mathematical operations:
W) addition
X) subtraction
Y) multiplication
Z) division
ANSWER: X) SUBTRACTION
```

## Using it

| Control | What it does |
|---|---|
| Google Doc | The doc's link. Return in this box is the same as Start. The last link is remembered |
| Start | Downloads the doc and starts at the first question. Pressed again, it starts over (and picks up edits made to the doc meanwhile) |
| Answer | Reads the answer line. Pressed while the question is still being read, it stops and reads the answer |
| Next | Says "Next question" and reads the next one. It turns on only after the answer has been read to the end |
| Voice, Speed | The ollama `phonon` voice and reading speed, the same ones Screen Speaker offers. A speed change applies right away |

The text pane shows the question being read. The answer line is added under it when you press
Answer. The pane is editable, so you can work out the problem in it. What is read aloud is the
question as it appears in the pane at the moment reading starts.

Math is read the way a quiz reader would say it: `x²` is "x squared", `√25` "the square root of
25", `log₃` "log base 3", `–10` "negative 10", `1/7` "1 over 7", `π` "pi". A `(read as: …)` hint in
the doc replaces the expression it follows. Words in capitals (`HYPOTENUSE`) are read as words, not
spelled out.

## Requirements and running

Speech comes from the shared `speech` module: [Ollama](https://ollama.com) with the `phonon`
model, as for Screen Speaker's English. If `ollama` is missing, the first question offers to
install it.

```
./gradlew :quiz-reader:run
java -jar quiz-reader/build/libs/quiz-reader.jar
```

## Code

| Class | Role |
|---|---|
| `QuizReader` | The window: link box, Start, Answer and Next, voice and speed, text pane, status line |
| `QuizSession` | The question/answer flow, kept free of Swing so the tests can drive it |
| `QuizDoc` | Builds the export URL from a link, downloads the doc, finds the questions |
| `SpokenText` | Rewrites math and capitals into words for the voice |
