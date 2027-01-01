# Quiz Reader

Practice a quiz on your own. Paste the link of a Google Doc full of questions, or of a National
Science Bowl question PDF, press **Start**, and
Quiz Reader shows the first question and reads it aloud, then waits. When you have your answer,
press **Answer** to hear the doc's answer line. Once the answer has been read, press **Next**: it
says "Next question" and reads the next one. After the last answer it says "That was the last
question." **Repeat** reads the question again whenever you need to hear it once more. A **Type** menu keeps only one kind of question, such as Math or Life Science.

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

The type in a round title such as `Set 5 Round 9 (Math)` becomes the type of the questions under
it. Questions with no type are kept only when Type is All.

## NSB PDFs

Quiz Reader also reads the National Science Bowl sample rounds as they are published, for example
`https://science.osti.gov/-/media/wdts/nsb/pdf/MS-Sample-Questions/Sample-Set-6/Round8.pdf`. The
Doc box takes such a link, a link to any PDF in that layout, or a file path (`~/Downloads/Round8.pdf`).
Each question's header (`8) EARTH AND SPACE SCIENCE  Short Answer`) gives its type, and the pane
shows it as `TOSS-UP 8 · Earth and Space · Short Answer`. Page headers and footers are skipped.

The PDFs set exponents as raised text and fractions as one line over another. Quiz Reader puts
these back together (`x²`, `1/4`, a mixed number as `3 4/7`). Rounds made with Word's equation
editor also leave the minus sign without a text form and draw square root signs as lines; those
come back as `−` and `√` (`(√25 − √16)²`). When a question carries a spoken hint in brackets, such as
`[the fraction with numerator x plus 1 and denominator x cubed plus 1]`, the hint is read in place
of the expression. A one-word pronunciation guide (`Arrhenius [ahr-RAY-nee-oos]`) is shown but not
read. A plain-text copy of a round in the same layout works too.

## Using it

| Control | What it does |
|---|---|
| Doc | A Google Doc link, an NSB PDF link, or a file path. Return in this box is the same as Start. The last link is remembered |
| Type | All, or one type: Math, General Science, Physical Science, Life Science, Earth and Space, Energy, plus any other type the doc has. A change applies at the next Start |
| Start | Downloads the doc and starts at the first question of the chosen type. Pressed again, it starts over (and picks up edits made to the doc meanwhile) |
| Answer | Reads the answer line. Pressed while the question is still being read, it stops and reads the answer |
| Next | Says "Next question" and reads the next one. It turns on only after the answer has been read to the end |
| Repeat | Reads the question on screen again (not its answer). It works while the question waits for Answer and after the answer, and doesn't change what comes next: Answer or Next still does the next step. It is off only while the answer is being read |
| Voice, Speed | The ollama `phonon` voice and reading speed, the same ones Screen Speaker offers. A speed change applies right away |

**Space runs the whole quiz.** The keyboard focus moves to the button for the next step: Start,
then Answer, then Next (once the answer has been read), then Answer again. So after pasting the link
you can just keep pressing Space. A Space pressed while the answer is still being read does nothing. After a click on Repeat
the focus goes back to Answer or Next, so Space carries on from there.
When you click into the text pane to work something out, the focus stays there until you click a
button.

The text pane shows the question being read. The answer line is added under it when you press
Answer. The pane is editable, so you can work out the problem in it. What is read aloud is the
question as it appears in the pane at the moment reading starts.

Math is read the way a quiz reader would say it: `x²` is "x squared", `√25` "the square root of
25", `log₃` "log base 3", `–10` "negative 10", `1/7` "1 over 7", `π` "pi". A `(read as: …)` hint in
the doc replaces the expression it follows. A line written all in capitals (`HYPOTENUSE`, as most answers are) is read as words,
not spelled out, while an abbreviation in a normal sentence (`SI`) is left alone.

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
| `QuizReader` | The window: Doc box, Type, Start, Answer, Next and Repeat, voice and speed, text pane, status line |
| `QuizSession` | The question/answer flow, kept free of Swing so the tests can drive it |
| `QuizSource` | Loads a link or file as a Google Doc, a PDF or text; lists and filters the types |
| `QuizDoc` | Builds the export URL from a link, downloads the doc, finds the questions |
| `PdfText` | Extracts a PDF's text with [PDFBox](https://pdfbox.apache.org), putting exponents and stacked fractions back on one line and recovering minus and √ signs Word left out of the text |
| `NsbPdf` | Finds the questions, types and answers in an NSB round |
| `SpokenText` | Rewrites math and capitals into words for the voice |
