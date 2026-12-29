# speech-editor

Small macOS apps that read text aloud, built with Gradle as one multi-module project.

| Module | What it is |
|---|---|
| [`screen-speaker`](screen-speaker/README.md) | Screen Speaker: copies text off the screen (or out of a screen recording of an ebook) and reads it, English with ollama `phonon`, Chinese with macOS `say` |
| [`quiz-reader`](quiz-reader/README.md) | Quiz Reader: reads the questions in a Google Doc one at a time and waits for Answer before reading the answer and moving on |
| `speech` | The text-to-speech code both apps share: `OllamaSpeech`, `SaySpeech`, `SpeechPipeline` (synthesizes the next chunk while the current one plays), `TextChunker`, `TimeStretch`, `WavFile` |

## Build

```
./gradlew build                  # builds every module and runs all the tests
./gradlew :screen-speaker:run    # Screen Speaker from sources
./gradlew :quiz-reader:run       # Quiz Reader from sources
```

Each app builds into one self-contained jar: `screen-speaker/build/libs/screen-speaker.jar` and
`quiz-reader/build/libs/quiz-reader.jar`, both runnable with `java -jar`.

Settings the modules share (Java 21 toolchain compiling for Java 17, JUnit 5) are in the top-level
`build.gradle.kts`; each module's own `build.gradle.kts` adds what is particular to it.
