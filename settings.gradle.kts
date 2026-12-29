rootProject.name = "speech-editor"

// speech:         text to speech (ollama phonon, macOS say), chunking, playback, WAV files
// screen-speaker: the Screen Speaker app, reads text copied off the screen
// quiz-reader:    the Quiz Reader app, reads the questions in a Google Doc one at a time
include("speech", "screen-speaker", "quiz-reader")
