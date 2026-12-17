import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.Document;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.prefs.Preferences;

/**
 * Collects text off the screen and reads it on request. Copy Screen hides this window, lets the
 * user drag over any part of the screen with the macOS crosshair (Space switches to picking a whole
 * window), recognizes the text in the screenshot with Apple's Vision framework and adds it to the
 * end of the text pane as a new paragraph. Nothing is spoken until the user presses Speak, which
 * reads the pane (or the selection in it): English with {@link OllamaSpeech}, Chinese with the
 * macOS say command through {@link SaySpeech}, as chosen in the Language box. Several captures can
 * be collected and then read in one go. The same capture is one key away in any app: the system-wide
 * shortcut (⇧⌘2 unless the Speech menu or {@code -Dscreen.hotkey} says otherwise, registered through
 * {@link GlobalHotkey}) starts it without switching to this window, and the app the key was pressed
 * in stays in front. The menu's choice is remembered in the user's preferences.
 * Open Video reads an ebook out of a screen recording of its pages: {@link VideoPages} finds every
 * page that stayed on screen and recognizes its text, and the pages are added to the pane one by
 * one as they are read.
 * Pause holds playback where it is, even mid-sentence, and the same button, now reading Resume,
 * continues from there; Stop ends it. The speed box changes the reading speed at once without
 * changing the pitch. Save WAV runs the same synthesis but writes the speech to a file instead of
 * playing it.
 *
 * macOS only: needs {@code screencapture}, {@code say} and the bundled Vision helper. Run with
 * {@code ./gradlew run} or {@code java -jar build/libs/screen-speaker.jar}.
 */
public class ScreenSpeaker extends JFrame {

    private static final String HINT = "Press Copy Screen and drag over some text, then press Speak to hear it.";
    /** The hint once the system-wide shortcut is live, with its label in place of {@code %s}. */
    private static final String HINT_WITH_HOTKEY = "Press Copy Screen (or %s in any app) and drag over some text, then press Speak to hear it.";
    private static final String COPY_SCREEN_TIP = "Take a screenshot of a region or window and add its text to the end of the pane";
    private static final String[] SPEEDS = {"0.75x", "1x", "1.25x", "1.5x", "1.75x", "2x", "2.5x", "3x"};
    static final String ENGLISH = "English";
    static final String CHINESE = "Chinese";

    private final JTextArea text = new JTextArea();
    private final JLabel status = new JLabel(HINT);
    private final JComboBox<String> language = new JComboBox<>(new String[]{ENGLISH, CHINESE});
    private final JComboBox<String> voice = new JComboBox<>(OllamaSpeech.DEFAULT_VOICES);
    private final JComboBox<String> speed = new JComboBox<>(SPEEDS);
    private final JButton copyScreenButton = new JButton("Copy Screen");
    /** Speech > Copy Screen Shortcut: the presets, the key in force if it is not one of them, Other…, None. */
    private final JMenu shortcutMenu = new JMenu("Copy Screen Shortcut");
    private final Preferences prefs = Preferences.userRoot().node("dev/zhihua/screen-speaker");
    /** Starts and stops the shortcut helper off the EDT, one change at a time. */
    private final ExecutorService hotkeyWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "hotkey");
        t.setDaemon(true);
        return t;
    });
    /** Open Video, or Stop Reading while a video is being read: shared by the toolbar button and the menu item. */
    private final Action videoAction = new AbstractAction("Open Video…") {
        @Override
        public void actionPerformed(java.awt.event.ActionEvent e) {
            VideoPages reading = videoReader;
            if (reading != null) reading.cancel(); else openVideo();
        }
    };
    private final JButton speakButton = new JButton("Speak");
    /** One action for the toolbar button and the menu item, so both flip between Pause and Resume. */
    private final Action pauseAction = new AbstractAction("Pause") {
        @Override
        public void actionPerformed(java.awt.event.ActionEvent e) {
            togglePause();
        }
    };
    private final JButton pauseButton = new JButton(pauseAction);
    private final JButton stopButton = new JButton("Stop");
    /** Shared by the toolbar button and the menu item, so both are enabled and disabled together. */
    private final Action saveAction = new AbstractAction("Save WAV…") {
        @Override
        public void actionPerformed(java.awt.event.ActionEvent e) {
            saveWav();
        }
    };
    private final OllamaSpeech speech = new OllamaSpeech(this, this::setStatus);
    private final SaySpeech say = new SaySpeech();
    /** {@code say -v ?} takes about a second, so the Chinese voices are listed in the background from the start. */
    private final CompletableFuture<List<String>> chineseVoices =
            CompletableFuture.supplyAsync(SaySpeech::installedChineseVoices);
    /** The voice last chosen for each language, restored when switching back to it. */
    private final Map<String, String> voiceByLanguage = new HashMap<>();

    private volatile SpeechPipeline pipeline;
    /** The system-wide Copy Screen shortcut, once registered; null before that, when it failed, and when it is off. */
    private volatile GlobalHotkey hotkey;
    /** The shortcut spec in force, as the menu shows it (EDT only). */
    private String hotkeySpec = "none";
    /** The screen recording being read, if any. */
    private volatile VideoPages videoReader;
    private volatile boolean capturing;
    private volatile boolean speaking;
    private volatile boolean saving;
    private volatile boolean paused;

    public static void main(String[] args) {
        System.setProperty("apple.laf.useScreenMenuBar", "true");
        System.setProperty("apple.awt.application.name", "Screen Speaker");
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            // The .app bundle carries the icon in its Info.plist; this covers `./gradlew run`.
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
                Taskbar.getTaskbar().setIconImage(AppIcon.render(512));
            }
            new ScreenSpeaker().setVisible(true);
        });
    }

    public ScreenSpeaker() {
        super("Screen Speaker");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                quit();
            }
        });
        setAlwaysOnTop(true);
        setIconImage(AppIcon.render(128)); // window icon on platforms that show one

        text.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setMargin(new Insets(8, 8, 8, 8));

        setJMenuBar(buildMenuBar());
        Box bars = Box.createVerticalBox(); // settings above, actions below: one row would be 850 px wide
        bars.add(buildSettingsBar());
        bars.add(buildActionBar());
        add(bars, BorderLayout.NORTH);
        add(new JScrollPane(text), BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        add(status, BorderLayout.SOUTH);

        // When the listing arrives after the user has already switched to Chinese, refresh the box.
        chineseVoices.thenAccept(v -> SwingUtilities.invokeLater(() -> {
            if (chinese()) {
                voiceByLanguage.put(CHINESE, currentVoice());
                showVoices(CHINESE);
            }
        }));

        updateButtons();
        setSize(600, 400); // the action row is about 560 px wide
        placeBottomRight();
        applyShortcut(GlobalHotkey.currentSpec(prefs), false);
    }

    /** Parks the window in the lower right corner so it covers as little of the screen as possible. */
    private void placeBottomRight() {
        GraphicsConfiguration gc = getGraphicsConfiguration();
        Rectangle screen = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int margin = 24;
        setLocation(screen.x + screen.width - insets.right - getWidth() - margin,
                screen.y + screen.height - insets.bottom - getHeight() - margin);
    }

    // ---------------------------------------------------------------- UI

    private JMenuBar buildMenuBar() {
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("File");
        videoAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_O, menuMask));
        file.add(new JMenuItem(videoAction));
        saveAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_S, menuMask | KeyEvent.SHIFT_DOWN_MASK));
        file.add(new JMenuItem(saveAction));
        file.addSeparator();
        file.add(item("Quit", KeyEvent.VK_Q, menuMask, e -> quit()));
        bar.add(file);

        JMenu edit = new JMenu("Edit");
        edit.add(action(new DefaultEditorKit.CutAction(), "Cut", KeyEvent.VK_X, menuMask));
        edit.add(action(new DefaultEditorKit.CopyAction(), "Copy", KeyEvent.VK_C, menuMask));
        edit.add(action(new DefaultEditorKit.PasteAction(), "Paste", KeyEvent.VK_V, menuMask));
        edit.addSeparator();
        edit.add(item("Select All", KeyEvent.VK_A, menuMask, e -> text.selectAll()));
        bar.add(edit);

        JMenu speechMenu = new JMenu("Speech");
        speechMenu.add(item("Copy Screen", KeyEvent.VK_R, menuMask, e -> copyScreen()));
        speechMenu.add(shortcutMenu);
        speechMenu.add(item("Speak Text", KeyEvent.VK_R, menuMask | KeyEvent.SHIFT_DOWN_MASK, e -> speak()));
        pauseAction.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_P, menuMask));
        speechMenu.add(new JMenuItem(pauseAction));
        speechMenu.add(item("Stop", KeyEvent.VK_PERIOD, menuMask, e -> stopSpeech()));
        bar.add(speechMenu);
        return bar;
    }

    /** Language, voice and speed: what Speak and Save WAV produce. */
    private JToolBar buildSettingsBar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.add(new JLabel(" Language: "));
        language.setMaximumSize(new Dimension(110, 30));
        language.setToolTipText("English is read by ollama " + OllamaSpeech.MODEL + ", Chinese by the macOS say command");
        language.addItemListener(ev -> {
            String lang = String.valueOf(ev.getItem());
            if (ev.getStateChange() == ItemEvent.DESELECTED) voiceByLanguage.put(lang, currentVoice());
            else showVoices(lang);
        });
        tb.add(language);
        tb.add(new JLabel(" Voice: "));
        voice.setEditable(true);
        voice.setMaximumSize(new Dimension(200, 30));
        tb.add(voice);
        tb.add(new JLabel(" Speed: "));
        speed.setSelectedItem("1x");
        speed.setMaximumSize(new Dimension(90, 30));
        speed.setToolTipText("Reading speed; a change applies right away and keeps the pitch");
        speed.addActionListener(e -> speech.setRate(parseSpeed(String.valueOf(speed.getSelectedItem()))));
        tb.add(speed);
        return tb;
    }

    /** Copy Screen, Open Video, Speak, Pause, Stop, and Save WAV. */
    private JToolBar buildActionBar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        copyScreenButton.setToolTipText(COPY_SCREEN_TIP);
        copyScreenButton.addActionListener(e -> copyScreen());
        tb.add(copyScreenButton);
        JButton videoButton = new JButton(videoAction);
        videoButton.setToolTipText("Open a screen recording of an ebook and add the text of each page to the end of the pane");
        tb.add(videoButton);
        speakButton.setToolTipText("Read the text below (or the selected part of it)");
        speakButton.addActionListener(e -> speak());
        tb.add(speakButton);
        pauseButton.setToolTipText("Hold playback where it is; press again to continue from that point");
        tb.add(pauseButton);
        stopButton.addActionListener(e -> stopSpeech());
        tb.add(stopButton);
        tb.addSeparator();
        JButton saveButton = new JButton(saveAction);
        saveButton.setToolTipText("Write the speech of the text below (or the selected part) to a WAV file instead of playing it");
        tb.add(saveButton);
        return tb;
    }

    private JMenuItem item(String name, int key, int mask, java.awt.event.ActionListener l) {
        JMenuItem mi = new JMenuItem(name);
        mi.setAccelerator(KeyStroke.getKeyStroke(key, mask));
        mi.addActionListener(l);
        return mi;
    }

    private JMenuItem action(Action a, String name, int key, int mask) {
        a.putValue(Action.NAME, name);
        a.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(key, mask));
        return new JMenuItem(a);
    }

    /** "1.5x" to 1.5; anything unreadable means normal speed. */
    static double parseSpeed(String label) {
        try {
            return Double.parseDouble(label.strip().replaceFirst("[xX×]$", ""));
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }

    private boolean chinese() {
        return CHINESE.equals(language.getSelectedItem());
    }

    private String currentVoice() {
        return String.valueOf(voice.getEditor().getItem()).strip();
    }

    /** Fills the voice box with the voices of {@code lang} and selects the one last used for it. */
    private void showVoices(String lang) {
        List<String> voices = CHINESE.equals(lang)
                ? chineseVoices.getNow(List.of(SaySpeech.DEFAULT_VOICE))
                : Arrays.asList(OllamaSpeech.DEFAULT_VOICES);
        voice.setModel(new DefaultComboBoxModel<>(voices.toArray(new String[0])));
        voice.setSelectedItem(voiceByLanguage.getOrDefault(lang, voices.get(0)));
    }

    private void setStatus(String s) {
        SwingUtilities.invokeLater(() -> status.setText(s));
    }

    private void error(String msg) {
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, msg, "Error", JOptionPane.ERROR_MESSAGE));
    }

    /**
     * Copy Screen is available between captures; Speak and Save WAV only while nothing is being
     * synthesized; Pause only while something plays; Stop while something plays or is saved. The
     * pause button reads Resume while playback is held, the video button Stop Reading while a
     * video is read.
     */
    private void updateButtons() {
        SwingUtilities.invokeLater(() -> {
            boolean idle = !capturing && !speaking && !saving;
            copyScreenButton.setEnabled(!capturing);
            speakButton.setEnabled(idle);
            saveAction.setEnabled(idle);
            pauseAction.setEnabled(speaking);
            pauseAction.putValue(Action.NAME, paused ? "Resume" : "Pause");
            stopButton.setEnabled(speaking || saving);
            videoAction.putValue(Action.NAME, videoReader != null ? "Stop Reading" : "Open Video…");
        });
    }

    private void quit() {
        stopSpeech();
        VideoPages reading = videoReader;
        if (reading != null) reading.cancel();
        GlobalHotkey h = hotkey;
        if (h != null) h.close();
        dispose();
        System.exit(0);
    }

    // ---------------------------------------------------------------- system-wide shortcut

    /**
     * Puts {@code spec} in force: the previous helper is stopped and, unless the spec means none, a
     * new one started, off the EDT and one change at a time. The menu, the tooltip and the status
     * bar follow; {@code announce} says so in the status bar (a menu pick) rather than only
     * updating the start-up hint.
     */
    private void applyShortcut(String spec, boolean announce) {
        hotkeySpec = spec;
        showShortcutMenu();
        GlobalHotkey.Key key = null;
        if (!GlobalHotkey.isOff(spec)) {
            try {
                key = GlobalHotkey.parse(spec);
            } catch (IllegalArgumentException e) {
                setStatus("No system-wide shortcut: " + e.getMessage());
            }
        }
        GlobalHotkey.Key chosen = key;
        hotkeyWorker.execute(() -> {
            GlobalHotkey old = hotkey;
            hotkey = null;
            if (old != null) old.close();
            if (chosen == null) {
                SwingUtilities.invokeLater(() -> showShortcut(null, announce));
                return;
            }
            try {
                hotkey = GlobalHotkey.start(GlobalHotkey.locate(), chosen,
                        () -> SwingUtilities.invokeLater(this::copyScreen),
                        reason -> setStatus("The " + chosen.label() + " shortcut stopped working: " + reason));
            } catch (IOException e) {
                setStatus("No system-wide shortcut (" + chosen.label() + "): " + e.getMessage());
                SwingUtilities.invokeLater(() -> showShortcut(null, false));
                return;
            }
            SwingUtilities.invokeLater(() -> showShortcut(chosen.label(), announce));
        });
    }

    /** Tooltip and status for the shortcut in force; {@code label} is null when there is none. */
    private void showShortcut(String label, boolean announce) {
        copyScreenButton.setToolTipText(label == null ? COPY_SCREEN_TIP : COPY_SCREEN_TIP + ". " + label + " does the same from any app");
        if (announce) {
            status.setText(label == null ? "Copy Screen has no system-wide shortcut now."
                    : "Copy Screen shortcut is now " + label + "; it works in any app.");
        } else if (status.getText().startsWith("Press Copy Screen")) { // still the start-up hint
            status.setText(label == null ? HINT : String.format(HINT_WITH_HOTKEY, label));
        }
    }

    /** Rebuilds the shortcut submenu around {@link #hotkeySpec}. */
    private void showShortcutMenu() {
        shortcutMenu.removeAll();
        ButtonGroup group = new ButtonGroup();
        boolean off = GlobalHotkey.isOff(hotkeySpec);
        List<String> choices = new ArrayList<>(GlobalHotkey.PRESETS);
        if (!off && !choices.contains(hotkeySpec)) choices.add(hotkeySpec);
        for (String choice : choices) {
            String label;
            try {
                label = GlobalHotkey.parse(choice).label();
            } catch (IllegalArgumentException e) {
                label = choice; // unparseable, from -Dscreen.hotkey: shown as typed, the status bar has the complaint
            }
            if (choice.equals(GlobalHotkey.DEFAULT_SPEC)) label += " (default)";
            JRadioButtonMenuItem mi = new JRadioButtonMenuItem(label, choice.equals(hotkeySpec));
            mi.addActionListener(e -> chooseShortcut(choice));
            group.add(mi);
            shortcutMenu.add(mi);
        }
        shortcutMenu.addSeparator();
        JMenuItem other = new JMenuItem("Other…");
        other.addActionListener(e -> askForShortcut());
        shortcutMenu.add(other);
        JRadioButtonMenuItem none = new JRadioButtonMenuItem("None", off);
        none.addActionListener(e -> chooseShortcut("none"));
        group.add(none);
        shortcutMenu.add(none);
    }

    /** A menu pick: remembered for next time and applied now. */
    private void chooseShortcut(String spec) {
        GlobalHotkey.remember(prefs, spec);
        applyShortcut(spec, true);
    }

    /** Other…: any combination the -Dscreen.hotkey flag would accept, checked before it is applied. */
    private void askForShortcut() {
        String suggestion = GlobalHotkey.isOff(hotkeySpec) ? GlobalHotkey.DEFAULT_SPEC : hotkeySpec;
        Object answer = JOptionPane.showInputDialog(this,
                "Keys for Copy Screen in any app, for example alt+cmd+r or ⌃⌥⌘R.\n"
                        + "Modifiers: cmd, shift, alt, ctrl. Key: a letter, a digit, space, or f1 to f12.",
                "Copy Screen Shortcut", JOptionPane.PLAIN_MESSAGE, null, null, suggestion);
        if (answer == null) return; // cancelled
        String spec = String.valueOf(answer).strip();
        if (!GlobalHotkey.isOff(spec)) {
            try {
                GlobalHotkey.parse(spec);
            } catch (IllegalArgumentException e) {
                error("That is not a shortcut Screen Speaker can use:\n" + e.getMessage());
                return;
            }
        }
        chooseShortcut(spec);
    }

    // ---------------------------------------------------------------- copy screen

    /**
     * Screenshots a region, recognizes its text and appends it to the pane. Playback keeps going.
     * Started by the system-wide shortcut from another app, it leaves that app in front afterwards.
     */
    private void copyScreen() {
        if (capturing) return;
        capturing = true;
        boolean wasActive = isActive(); // false when the shortcut was pressed in another app
        updateButtons();
        setStatus("Drag over the text to copy. Space picks a whole window, Esc cancels.");
        setVisible(false); // get out of the way of the screenshot

        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                Optional<Path> shot = ScreenCapture.captureInteractively();
                if (shot.isEmpty()) return null;
                try {
                    return OcrHelper.recognize(OcrHelper.locate(), shot.get());
                } finally {
                    Files.deleteIfExists(shot.get());
                }
            }

            @Override
            protected void done() {
                capturing = false;
                reappear(wasActive);
                updateButtons();
                try {
                    String recognized = get();
                    if (recognized == null) {
                        setStatus("Capture cancelled");
                        return;
                    }
                    String cleaned = recognized.strip();
                    if (cleaned.isEmpty()) {
                        setStatus("No text found. If the screenshot came out blank, allow Screen Recording for "
                                + "this app in System Settings > Privacy & Security.");
                        return;
                    }
                    String merged = appendParagraph(text.getText(), cleaned);
                    text.setText(merged);
                    text.setCaretPosition(merged.length());
                    setStatus("Copied " + cleaned.length() + " characters from the screen. Press Speak to hear the text.");
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    setStatus("Copy Screen failed: " + c.getMessage());
                    error("Copy Screen failed:\n" + c.getMessage());
                }
            }
        }.execute();
    }

    /**
     * Shows the window again after a capture. It takes the keyboard back only if it had it before:
     * shown with auto-request-focus off, a window on macOS comes back without becoming the key
     * window, so the app the shortcut was pressed in keeps the focus.
     */
    private void reappear(boolean takeFocus) {
        setAutoRequestFocus(takeFocus);
        setVisible(true);
        setAutoRequestFocus(true);
        if (takeFocus) toFront();
    }

    /**
     * The pane's text with {@code addition} added as a new paragraph at the end: a blank line
     * separates it from what is already there, and an empty pane becomes just the addition.
     */
    static String appendParagraph(String existing, String addition) {
        String kept = existing.stripTrailing();
        return kept.isEmpty() ? addition : kept + "\n\n" + addition;
    }

    // ---------------------------------------------------------------- open video

    /**
     * Asks for a screen recording of an ebook and reads it in the background: each page's text is
     * added to the end of the pane as soon as it is recognized, the first as a new paragraph and
     * the rest joined to the page before (see {@link VideoPages#separator}). Speak can start on
     * the first pages while later ones are still being read.
     */
    private void openVideo() {
        FileDialog dialog = new FileDialog(this, "Open Screen Recording", FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().matches(".*\\.(mov|mp4|m4v)"));
        dialog.setVisible(true);
        if (dialog.getFile() == null) return; // cancelled
        Path video = Path.of(dialog.getDirectory(), dialog.getFile());
        String name = video.getFileName().toString();

        VideoPages reading;
        try {
            reading = new VideoPages(VideoPages.locate(), OcrHelper.locate());
        } catch (IOException e) {
            setStatus("Open Video failed: " + e.getMessage());
            error("Open Video failed:\n" + e.getMessage());
            return;
        }
        videoReader = reading;
        updateButtons();
        setStatus("Looking for pages in " + name + "...");

        new SwingWorker<Integer, Void>() {
            private int lastPage;
            private String where = "";

            @Override
            protected Integer doInBackground() throws Exception {
                return reading.read(video, new VideoPages.Listener() {
                    public void page(int number, double seconds, String text) {
                        SwingUtilities.invokeLater(() -> {
                            appendPage(text, lastPage == 0);
                            lastPage = number;
                            setStatus("Reading " + name + ": page " + number + where + ". Press Speak any time.");
                        });
                    }

                    public void progress(double seconds, double duration) {
                        SwingUtilities.invokeLater(() -> where = " (" + VideoPages.clock(seconds)
                                + " of " + VideoPages.clock(duration) + ")");
                    }
                });
            }

            @Override
            protected void done() {
                videoReader = null;
                updateButtons();
                try {
                    int pages = get();
                    if (reading.isCancelled()) {
                        setStatus("Stopped reading " + name + " after page " + lastPage + ".");
                    } else if (pages == 0) {
                        setStatus("No pages found in " + name + ". A page has to stay still for a moment to be read.");
                    } else {
                        setStatus("Read " + pages + (pages == 1 ? " page" : " pages") + " from " + name
                                + ". Press Speak to hear them.");
                    }
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    setStatus("Open Video failed: " + c.getMessage());
                    error("Open Video failed:\n" + c.getMessage());
                }
            }
        }.execute();
    }

    /**
     * Adds a page's text at the end of the pane without touching the rest, so a selection or the
     * place being read stays put. The first page of a video starts a new paragraph.
     */
    private void appendPage(String page, boolean firstPage) {
        Document doc = text.getDocument();
        String existing = text.getText();
        String kept = existing.stripTrailing();
        String separator = kept.isEmpty() ? "" : firstPage ? "\n\n" : VideoPages.separator(kept);
        try {
            doc.remove(kept.length(), existing.length() - kept.length());
            doc.insertString(kept.length(), separator + page, null);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e); // positions come from the text itself
        }
    }

    // ---------------------------------------------------------------- speech

    /** The selected part of the pane, or all of it when nothing is selected. */
    private String textToRead() {
        String selected = text.getSelectedText();
        return (selected == null || selected.isBlank()) ? text.getText() : selected;
    }

    /** Chunks sized for the engine: Chinese characters carry more speech each than English ones. */
    private List<String> chunksOf(String toRead) {
        return TextChunker.chunks(toRead, chinese() ? SaySpeech.CHUNK_CHARS : OllamaSpeech.CHUNK_CHARS);
    }

    private void speak() {
        start(textToRead(), null);
    }

    /** Asks where to put the file, then synthesizes the text into it instead of playing it. */
    private void saveWav() {
        String toRead = textToRead();
        if (chunksOf(toRead).isEmpty()) {
            setStatus("Nothing to save. Press Copy Screen to grab some text first.");
            return;
        }
        FileDialog dialog = new FileDialog(this, "Save Speech as WAV", FileDialog.SAVE);
        dialog.setFile(WavFile.suggestedName(toRead) + ".wav");
        dialog.setVisible(true);
        if (dialog.getFile() == null) return; // cancelled
        Path file = WavFile.withWavExtension(Path.of(dialog.getDirectory(), dialog.getFile()));
        boolean renamed = !file.getFileName().toString().equals(dialog.getFile());
        if (renamed && Files.exists(file) && JOptionPane.showConfirmDialog(this,
                file.getFileName() + " already exists. Replace it?", "Save WAV",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        start(toRead, file);
    }

    /** Reads {@code toRead} aloud, or, when {@code saveTo} is given, writes the speech there instead. */
    private void start(String toRead, Path saveTo) {
        List<String> chunks = chunksOf(toRead);
        if (chunks.isEmpty()) {
            setStatus("Nothing to read. Press Copy Screen to grab some text first.");
            return;
        }
        stopSpeech();
        boolean chinese = chinese();
        String voiceName = currentVoice();
        WavFile file = saveTo == null ? null : new WavFile();
        speaking = file == null;
        saving = file != null;
        paused = false;
        updateButtons();
        String engine = chinese ? "say " + (voiceName.isEmpty() ? SaySpeech.DEFAULT_VOICE : voiceName)
                : "ollama " + OllamaSpeech.MODEL;
        setStatus((saving ? "Saving speech from " : "Generating speech with ") + engine + " ("
                + toRead.strip().length() + " chars in " + chunks.size() + " parts)...");

        SpeechPipeline.Synth synth = chinese
                ? chunk -> say.synthesize(chunk, voiceName)
                : chunk -> speech.synthesize(chunk, voiceName);
        Runnable cancel = () -> { say.cancel(); speech.cancel(); }; // whichever is running
        SpeechPipeline p = new SpeechPipeline(synth, saving ? file : speech, cancel, saving ? "Writing" : "Playing");
        pipeline = p;
        p.start(chunks, new SpeechPipeline.Listener() {
            public void status(String message) { whileCurrent(p, () -> setStatus(message)); }
            public void done() {
                if (file == null) {
                    whileCurrent(p, () -> { setStatus("Done"); resetButtons(); });
                    return;
                }
                try {
                    file.write(saveTo, speech.rate()); // here, off the EDT: stretching a long text takes a moment
                    String length = String.format("%.1f", file.seconds() / speech.rate());
                    whileCurrent(p, () -> { setStatus("Saved " + saveTo + " (" + length + " s)"); resetButtons(); });
                } catch (Exception e) {
                    failed(e);
                }
            }
            public void stopped() { whileCurrent(p, () -> { setStatus("Stopped"); resetButtons(); }); }
            public void failed(Throwable t) {
                String what = file == null ? "Speech failed: " : "Save failed: ";
                whileCurrent(p, () -> {
                    setStatus(what + t.getMessage());
                    error(what + "\n" + t.getMessage());
                    resetButtons();
                });
            }
        });
    }

    /** Runs {@code update} on the EDT unless a newer pipeline has replaced {@code p} meanwhile. */
    private void whileCurrent(SpeechPipeline p, Runnable update) {
        SwingUtilities.invokeLater(() -> {
            if (pipeline == p) update.run();
        });
    }

    /** Pause holds playback where it is; pressed again (now Resume) it continues from that point. */
    private void togglePause() {
        SpeechPipeline p = pipeline;
        if (p == null || !speaking) return;
        if (p.isPaused()) p.resume(); else p.pause();
        paused = p.isPaused();
        updateButtons();
    }

    private void stopSpeech() {
        SpeechPipeline p = pipeline;
        pipeline = null;
        if (p != null) p.stop(); else speech.cancel();
        resetButtons();
    }

    private void resetButtons() {
        speaking = false;
        saving = false;
        paused = false;
        updateButtons();
    }
}
