import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.URL;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.regex.*;
import java.util.stream.*;
import java.util.jar.JarFile;

public final class ReasonPvmLauncher {
    private static final String API = "https://api.github.com/repos/projectexp/ReasonPVM-Downloads/releases/latest";
    private static final String COMMITS_API = "https://api.github.com/repos/projectexp/Panda-Scripts/commits?sha=panda-scripts-testing&per_page=20";
    private static final Path HOME = Paths.get(System.getProperty("user.home"), ".reason");
    private static final Path PLUGIN_HOME = Paths.get(System.getProperty("user.home"), ".reason-local", ".runelite");
    private static final Path JAVA = HOME.resolve("jre/bin/javaw.exe");
    private static final Path CLIENT = HOME.resolve("repository2/client.jar");
    private static final Path PLUGINS = PLUGIN_HOME.resolve("sideloaded-plugins");
    private static final Path SETTINGS_DIR = Paths.get(System.getenv("APPDATA") == null ? System.getProperty("user.home") : System.getenv("APPDATA"), "PandaScripts");
    private static final Path SETTINGS_FILE = SETTINGS_DIR.resolve("launcher.properties");
    private static final Color BACKGROUND = new Color(30,34,38);
    private static final Color SURFACE = new Color(39,43,47);
    private static final Color MUTED = new Color(164,170,176);
    private static final Color ACCENT = new Color(112,120,128);

    private static final String[][] CLIENTS = {
        {"Reason", "reasonps.com", "https://reasonps.com/", "RuneScape private server and Panda Scripts plugins."},
        {"Ferox", "ferox.is", "https://ferox.is/download", "Explore the official Ferox client download."},
        {"Near Reality", "play.near-reality.com", "https://play.near-reality.com/", "Open the official Near Reality game page."},
        {"Orion", "orion.ps", "https://orion.ps/", "Explore the official Orion client and game."},
        {"Roat Pkz", "roatpkz.com", "https://roatpkz.com/download/", "Open the official Roat Pkz download page."},
        {"Amascut", "amascut.com", "https://amascut.com/play", "Open the official Amascut play page."}
    };

    private final Properties settings = new Properties();
    private final JFrame frame = new JFrame("Panda Scripts");
    private final JLabel status = new JLabel("READY TO PLAY");
    private final JLabel clientState = new JLabel("CHECKING CLIENT...");
    private final JLabel selectedName = new JLabel("Reason");
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);
    private final JButton updatePlay = button("UPDATE & PLAY", ACCENT, Color.BLACK);
    private final JButton play = button("PLAY CLIENT", new Color(65,70,75), Color.WHITE);
    private final Map<String,JButton> selectionButtons = new LinkedHashMap<>();
    private final Map<String,JLabel> iconLabels = new LinkedHashMap<>();
    private final Map<String,JPanel> pagePanels = new LinkedHashMap<>();
    private JTextArea updateNotes;
    private JList<String> replaySessions;
    private JLabel replayPreview;
    private JLabel replayInfo;
    private JTextArea replayEvents;
    private JSlider replaySlider;
    private final Map<Long,List<String>> replayTickDetails = new LinkedHashMap<>();
    private javax.swing.Timer replayTimer;
    private final java.util.List<ReplayFrame> replayFrames = new ArrayList<>();
    private Path activeReplayFolder;
    private boolean clientUpdateAvailable;
    private JButton replayNav;
    private boolean eventViewerUnlocked;
    private Process reasonClientProcess;
    private JLabel liveClientPreview;
    private JLabel liveClientPreviewStatus;
    private BufferedImage liveClientPreviewCapture;
    private javax.swing.Timer liveClientPreviewTimer;
    private javax.swing.Timer whatsNewRefreshTimer;
    private boolean livePreviewCaptureRunning;
    private final Robot screenRobot;
    private static final class ReplayFrame {
        final Path file; final long elapsedMs; final long tick;
        ReplayFrame(Path file,long elapsedMs,long tick){this.file=file;this.elapsedMs=elapsedMs;this.tick=tick;}
    }
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private String selectedClient = "Reason";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ReasonPvmLauncher().show());
    }

    private ReasonPvmLauncher() {
        Robot robot;
        try { robot = new Robot(); } catch (AWTException ex) { robot = null; }
        screenRobot = robot;
        loadSettings();
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setUndecorated(true);
        loadWindowIconAsync();
        frame.setMinimumSize(new Dimension(980, 700));
        frame.setSize(1120, 780);
        frame.setLocationRelativeTo(null);
        frame.getContentPane().setBackground(BACKGROUND);
        buildUi();
        new javax.swing.Timer(2000, e -> refreshClientStatus()).start();
        refreshClientStatus();
        loadClientIconsAsync();
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowOpened(java.awt.event.WindowEvent e) {
                checkLauncherUpdateAsync();
                loadUpdateNotesAsync();
                whatsNewRefreshTimer = new javax.swing.Timer(300000, event -> loadUpdateNotesAsync());
                whatsNewRefreshTimer.start();
            }
        });
    }

    private void show() { frame.setVisible(true); }

    private void checkLauncherUpdateAsync() {
        new SwingWorker<Void, String>() {
            protected Void doInBackground() throws Exception {
                Path runningJar;
                try {
                    runningJar = Paths.get(ReasonPvmLauncher.class.getProtectionDomain()
                        .getCodeSource().getLocation().toURI()).toAbsolutePath();
                } catch (Exception ex) {
                    return null;
                }
                if (!Files.isRegularFile(runningJar) || !runningJar.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    return null;

                publish("CHECKING FOR PANDA SCRIPTS LAUNCHER UPDATES...");
                HttpRequest request = HttpRequest.newBuilder(URI.create(API))
                    .header("User-Agent", "PandaScripts-JAR/1.0")
                    .timeout(Duration.ofSeconds(30)).GET().build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) throw new IOException("GitHub returned HTTP " + response.statusCode());
                String json = response.body();
                String tag = match(json, "\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
                Matcher asset = Pattern.compile("\"name\"\\s*:\\s*\"PandaLauncher\\.jar\".*?\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"", Pattern.DOTALL).matcher(json);
                if (!asset.find()) return null;

                Path versionFile = SETTINGS_DIR.resolve("launcher-version.txt");
                if (Files.exists(versionFile) && Files.readString(versionFile).trim().equals(tag)) {
                    publish("LAUNCHER UP TO DATE");
                    return null;
                }

                final int[] choice = {JOptionPane.NO_OPTION};
                SwingUtilities.invokeAndWait(() -> choice[0] = JOptionPane.showConfirmDialog(frame,
                    "A new launcher update is available.\nInstall and restart now?",
                    "Launcher update available", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE));
                if (choice[0] != JOptionPane.YES_OPTION) {
                    publish("LAUNCHER UPDATE AVAILABLE  •  SKIPPED");
                    return null;
                }

                publish("DOWNLOADING PANDA SCRIPTS LAUNCHER UPDATE...");
                HttpRequest download = HttpRequest.newBuilder(URI.create(asset.group(1)))
                    .header("User-Agent", "PandaScripts-JAR/1.0")
                    .timeout(Duration.ofMinutes(2)).GET().build();
                HttpResponse<byte[]> jarResponse = http.send(download, HttpResponse.BodyHandlers.ofByteArray());
                if (jarResponse.statusCode() != 200 || jarResponse.body().length < 5000)
                    throw new IOException("Launcher download was incomplete.");
                Path staged = SETTINGS_DIR.resolve("PandaLauncher.jar.download");
                Files.createDirectories(SETTINGS_DIR);
                Files.write(staged, jarResponse.body());
                try (JarFile jar = new JarFile(staged.toFile())) {
                    if (jar.getEntry("ReasonPvmLauncher.class") == null)
                        throw new IOException("Downloaded file is not a valid Panda Scripts launcher JAR.");
                }

                Path javaExe = Paths.get(System.getProperty("java.home"), "bin", "javaw.exe");
                if (!Files.isRegularFile(javaExe)) javaExe = Paths.get(System.getProperty("java.home"), "bin", "java.exe");
                if (!Files.isRegularFile(javaExe)) throw new IOException("Could not find Java to restart the launcher.");

                Path script = SETTINGS_DIR.resolve("update-panda-launcher.ps1");
                Path updaterLog = SETTINGS_DIR.resolve("launcher-update.log");
                String ps = String.join("\n",
                    "param([long]$WaitPid,[string]$Downloaded,[string]$Target,[string]$VersionFile,[string]$Version,[string]$JavaExe,[string]$LogFile)",
                    "try {",
                    "  while (Get-Process -Id $WaitPid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 400 }",
                    "  $New = $Target + '.new'; $Backup = $Target + '.backup'",
                    "  Copy-Item -LiteralPath $Downloaded -Destination $New -Force",
                    "  if (Test-Path -LiteralPath $Target) { Move-Item -LiteralPath $Target -Destination $Backup -Force }",
                    "  try {",
                    "    Move-Item -LiteralPath $New -Destination $Target -Force",
                    "    Set-Content -LiteralPath $VersionFile -Value $Version",
                    "    Start-Process -FilePath $JavaExe -ArgumentList ('-jar \"' + $Target + '\"')",
                    "    Add-Content -LiteralPath $LogFile -Value ('Updated and restarted: ' + $Version)",
                    "    Remove-Item -LiteralPath $Backup -Force -ErrorAction SilentlyContinue",
                    "    Remove-Item -LiteralPath $Downloaded -Force -ErrorAction SilentlyContinue",
                    "  } catch { if (Test-Path -LiteralPath $Backup) { Move-Item -LiteralPath $Backup -Destination $Target -Force }; throw }",
                    "} catch { Add-Content -LiteralPath $LogFile -Value ('UPDATE FAILED: ' + $_.Exception.ToString()); exit 1 }"
                );
                Files.writeString(script, ps);
                String powershell = Paths.get(System.getenv("WINDIR") == null ? "C:\\Windows" : System.getenv("WINDIR"),
                    "System32", "WindowsPowerShell", "v1.0", "powershell.exe").toString();
                new ProcessBuilder(powershell, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.toString(),
                    "-WaitPid", Long.toString(ProcessHandle.current().pid()),
                    "-Downloaded", staged.toString(), "-Target", runningJar.toString(),
                    "-VersionFile", versionFile.toString(), "-Version", tag, "-JavaExe", javaExe.toString(), "-LogFile", updaterLog.toString()).start();
                publish("INSTALLING LAUNCHER UPDATE  •  RESTARTING...");
                SwingUtilities.invokeLater(() -> {
                    frame.setEnabled(false);
                    frame.dispose();
                    System.exit(0);
                });
                return null;
            }
            protected void process(List<String> messages) {
                if (!messages.isEmpty()) status.setText(messages.get(messages.size() - 1));
            }
            protected void done() {
                try { get(); }
                catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
                    String detail = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                    status.setText("UPDATE CHECK FAILED  •  " + detail);
                    System.err.println("Panda Scripts launcher update failed: " + cause);
                    JOptionPane.showMessageDialog(frame, "The launcher update could not be installed. Your current launcher is still available.\n\n" + detail, "Panda Scripts update", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    private JLabel selectedClientFooterIcon;
    private JLabel selectedClientFooterText;

    private JPanel buildWindowBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(new Color(57,62,67));
        bar.setPreferredSize(new Dimension(0, 32));
        bar.setBorder(new EmptyBorder(0, 10, 0, 4));
        JLabel title = new JLabel("PANDA SCRIPTS");
        title.setForeground(new Color(225,228,231));
        title.setFont(new Font("Segoe UI", Font.BOLD, 11));
        bar.add(title, BorderLayout.WEST);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        controls.setOpaque(false);
        JButton minimize = windowControl("minimize"), maximize = windowControl("maximize"), close = windowControl("close");
        minimize.addActionListener(e -> frame.setState(Frame.ICONIFIED));
        maximize.addActionListener(e -> frame.setExtendedState(frame.getExtendedState() == Frame.MAXIMIZED_BOTH ? Frame.NORMAL : Frame.MAXIMIZED_BOTH));
        close.addActionListener(e -> frame.dispose());
        controls.add(minimize); controls.add(maximize); controls.add(close);
        bar.add(controls, BorderLayout.EAST);
        final Point[] drag = {null};
        bar.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mousePressed(java.awt.event.MouseEvent e) { drag[0] = e.getPoint(); }
            public void mouseReleased(java.awt.event.MouseEvent e) { drag[0] = null; }
            public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) maximize.doClick(); }
        });
        bar.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            public void mouseDragged(java.awt.event.MouseEvent e) {
                if (drag[0] != null && frame.getExtendedState() != Frame.MAXIMIZED_BOTH) {
                    Point p = frame.getLocation();
                    frame.setLocation(p.x + e.getX() - drag[0].x, p.y + e.getY() - drag[0].y);
                }
            }
        });
        return bar;
    }

    private JButton windowControl(String control) {
        JButton button = new JButton() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color hoverBackground = control.equals("close") ? new Color(190,45,45) : new Color(72,77,82);
                g2.setColor(getModel().isRollover() ? hoverBackground : new Color(57,62,67));
                g2.fillRect(0,0,getWidth(),getHeight());
                g2.setColor(new Color(225,228,231));
                int cx = getWidth()/2, cy = getHeight()/2;
                g2.setStroke(new BasicStroke(1.8f));
                if (control.equals("minimize")) g2.drawLine(cx-5,cy+3,cx+5,cy+3);
                else if (control.equals("maximize")) g2.drawRect(cx-6,cy-6,12,12);
                else { g2.drawLine(cx-5,cy-5,cx+5,cy+5); g2.drawLine(cx+5,cy-5,cx-5,cy+5); }
                g2.dispose();
            }
        };
        button.setPreferredSize(new Dimension(42,32));
        button.setBackground(new Color(57,62,67));
        button.setBorderPainted(false); button.setFocusPainted(false); button.setContentAreaFilled(false);
        button.setRolloverEnabled(true);
        button.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent e) { button.repaint(); }
            public void mouseExited(java.awt.event.MouseEvent e) { button.repaint(); }
        });
        return button;
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(BACKGROUND);
        root.add(buildWindowBar(), BorderLayout.NORTH);
        JPanel side = new JPanel();
        side.setBackground(BACKGROUND);
        side.setPreferredSize(new Dimension(220,0));
        side.setBorder(new EmptyBorder(18,18,16,12));
        side.setLayout(new BoxLayout(side,BoxLayout.Y_AXIS));
        JPanel brandRow = new JPanel(new FlowLayout(FlowLayout.LEFT,0,0));
        brandRow.setOpaque(false);
        brandRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel brandArtwork = new JLabel();
        brandArtwork.setPreferredSize(new Dimension(188,88));
        brandArtwork.setHorizontalAlignment(SwingConstants.LEFT);
        brandRow.add(brandArtwork);
        side.add(brandRow);
        // Load the full combined artwork once, preserving its aspect ratio so neither the panda nor wordmark is clipped.
        loadArtworkAsync("https://i.ibb.co/r2x2D0j4/Neon-Purple-Panda-Gaming-Logo.png", brandArtwork, 188, 88);
        side.add(Box.createVerticalStrut(22));
        side.add(nav("⌂   Home","overview"));
        side.add(nav("🎮   My Clients","clients"));
        side.add(nav("🤖   What's New","updates"));
        replayNav = nav("▶   Event Viewer","replay");
        side.add(replayNav);
        replayNav.setVisible(false);
        side.add(nav("⚙   Settings","settings"));
        side.add(Box.createVerticalGlue());
        // Clean sidebar footer: keep the navigation area uncluttered.

        pagePanels.put("overview", overviewPage());
        pagePanels.put("clients", clientsPage());
        pagePanels.put("updates", updatesPage());
        pagePanels.put("replay", replayPage());
        pagePanels.put("settings", settingsPage());
        for(Map.Entry<String,JPanel> entry:pagePanels.entrySet()) pages.add(entry.getValue(),entry.getKey());
        root.add(side,BorderLayout.WEST);
        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(BACKGROUND);
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(BACKGROUND);
        header.setPreferredSize(new Dimension(0,74));
        header.setBorder(new EmptyBorder(12,36,12,36));
        // Sidebar brand carries the Panda Scripts logo and wordmark; avoid duplicating it in the page header.
        JLabel headerTitle = new JLabel("");
        header.add(headerTitle,BorderLayout.WEST);
        main.add(header,BorderLayout.NORTH);
        main.add(pages,BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        footer.setBackground(BACKGROUND); footer.setPreferredSize(new Dimension(0, 48));
        selectedClientFooterIcon = new JLabel(); selectedClientFooterIcon.setPreferredSize(new Dimension(36, 36));
        selectedClientFooterText = new JLabel("Reason");
        selectedClientFooterText.setForeground(Color.WHITE); selectedClientFooterText.setFont(new Font("Segoe UI", Font.BOLD, 13));
        footer.add(selectedClientFooterIcon); footer.add(selectedClientFooterText);
        main.add(footer,BorderLayout.SOUTH);
        root.add(main,BorderLayout.CENTER);
        frame.setContentPane(root);
    }

    private JPanel updatesPage() {
        JPanel p = page("WHAT'S NEW");
        JLabel intro = new JLabel("Recent launcher and plugin changes.");
        intro.setForeground(MUTED);
        intro.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(intro);
        p.add(Box.createVerticalStrut(12));
        updateNotes = new JTextArea("Loading recent changes…");
        updateNotes.setEditable(false);
        updateNotes.setLineWrap(true);
        updateNotes.setWrapStyleWord(true);
        updateNotes.setBackground(BACKGROUND);
        updateNotes.setForeground(new Color(225,228,231));
        updateNotes.setFont(new Font("Segoe UI",Font.PLAIN,13));
        updateNotes.setBorder(new EmptyBorder(12,12,12,12));
        JScrollPane scroll = new JScrollPane(updateNotes);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        scroll.setPreferredSize(new Dimension(700,430));
        p.add(scroll);
        p.add(Box.createVerticalGlue());
        loadUpdateNotesAsync();
        new javax.swing.Timer(300000, e -> loadUpdateNotesAsync()).start();
        return p;
    }

    private JPanel replayPage() {
        JPanel p = page("EVENT VIEWER");
        JLabel intro = new JLabel("Open recordings made by the Reason client.");
        intro.setForeground(MUTED);
        intro.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(intro);
        p.add(Box.createVerticalStrut(14));
        JPanel body = new JPanel(new BorderLayout(14,0));
        body.setOpaque(false);
        replaySessions = new JList<>();
        replaySessions.setBackground(SURFACE);
        replaySessions.setForeground(Color.WHITE);
        replaySessions.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        replaySessions.setVisibleRowCount(14);
        replaySessions.setFixedCellHeight(34);
        replaySessions.setFont(new Font("Segoe UI",Font.PLAIN,12));
        replaySessions.setCellRenderer((list,value,index,isSelected,cellHasFocus) -> {
            JLabel item = new JLabel(value);
            item.setOpaque(true);
            item.setFont(new Font("Segoe UI",Font.PLAIN,12));
            item.setBorder(new EmptyBorder(7,10,7,8));
            item.setForeground(isSelected ? Color.WHITE : new Color(205,210,215));
            item.setBackground(isSelected ? new Color(74,61,88) : SURFACE);
            return item;
        });
        replaySessions.addListSelectionListener(e -> { if(!e.getValueIsAdjusting()) loadSelectedReplay(); });
        JScrollPane sessionsScroll = new JScrollPane(replaySessions);
        styleRuneLiteScrollPane(sessionsScroll);
        sessionsScroll.setPreferredSize(new Dimension(220,460));
        body.add(sessionsScroll,BorderLayout.WEST);
        JPanel viewer = new JPanel();
        viewer.setOpaque(false);
        viewer.setLayout(new BoxLayout(viewer,BoxLayout.Y_AXIS));
        replayPreview = new JLabel("Select a recording",SwingConstants.CENTER);
        replayPreview.setOpaque(true);
        replayPreview.setBackground(new Color(30,34,38));
        replayPreview.setForeground(MUTED);
        replayPreview.setBorder(BorderFactory.createLineBorder(new Color(57,62,67)));
        replayPreview.setPreferredSize(new Dimension(540,340));
        replayPreview.setMaximumSize(new Dimension(Integer.MAX_VALUE,340));
        replayPreview.setAlignmentX(Component.LEFT_ALIGNMENT);
        viewer.add(replayPreview);
        replayInfo = new JLabel("No recording selected");
        replayInfo.setForeground(MUTED);
        replayInfo.setBorder(new EmptyBorder(4,0,4,0));
        replayInfo.setPreferredSize(new Dimension(540,24));
        viewer.add(replayInfo);
        replaySlider = new JSlider(0,0,0);
        replaySlider.setEnabled(false);
        replaySlider.setPreferredSize(new Dimension(548,42));
        replaySlider.addChangeListener(e -> { if(!replaySlider.getValueIsAdjusting()) showReplayFrame(); });
        replaySlider.setAlignmentX(Component.LEFT_ALIGNMENT);
        viewer.add(replaySlider);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT,8,4));
        controls.setOpaque(false);
        JButton playReplay = button("PLAY / PAUSE",new Color(65,70,75),Color.WHITE);
        playReplay.addActionListener(e -> toggleReplay());
        JButton refresh = button("REFRESH RECORDINGS",new Color(65,70,75),Color.WHITE);
        refresh.addActionListener(e -> loadReplaySessions());
        JButton openVideo = button("OPEN MP4",new Color(65,70,75),Color.WHITE);
        openVideo.addActionListener(e -> openReplayVideo());
        controls.add(playReplay); controls.add(refresh); controls.add(openVideo);
        viewer.add(controls);
        replayEvents = new JTextArea("Select a recording to inspect tick events.");
        replayEvents.setEditable(false);
        replayEvents.setLineWrap(true);
        replayEvents.setWrapStyleWord(true);
        replayEvents.setBackground(SURFACE);
        replayEvents.setForeground(new Color(225,228,231));
        replayEvents.setFont(new Font("Consolas",Font.PLAIN,12));
        replayEvents.setBorder(new EmptyBorder(12,12,12,12));
        JScrollPane eventsScroll = new JScrollPane(replayEvents);
        eventsScroll.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(new Color(57,62,67)), "TICK EVENTS",
            javax.swing.border.TitledBorder.LEFT, javax.swing.border.TitledBorder.TOP,
            new Font("Segoe UI",Font.BOLD,11), new Color(145,151,157)));
        styleRuneLiteScrollPane(eventsScroll);
        eventsScroll.setPreferredSize(new Dimension(540,100));
        viewer.add(eventsScroll);
        body.add(viewer,BorderLayout.CENTER);
        p.add(body);
        p.add(Box.createVerticalGlue());
        loadReplaySessions();
        return p;
    }

    private JButton nav(String label,String page) {
        JButton b = new JButton(label);
        b.setAlignmentX(Component.LEFT_ALIGNMENT);
        b.setMaximumSize(new Dimension(190,44));
        b.setPreferredSize(new Dimension(190,44));
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 13));
        b.setForeground(Color.WHITE);
        b.setBackground(BACKGROUND);
        b.setBorder(new EmptyBorder(8,12,8,8));
        b.setOpaque(false); b.setContentAreaFilled(false); b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.addActionListener(e -> cards.show(pages,page));
        return b;
    }

    private JPanel page(String title) {
        JPanel p = new JPanel();
        p.setBackground(BACKGROUND);
        p.setBorder(new EmptyBorder(26,36,24,36));
        p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));
        JLabel heading = new JLabel(title);
        heading.setForeground(Color.WHITE);
        heading.setFont(new Font("Segoe UI",Font.BOLD,15));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(heading);
        p.add(Box.createVerticalStrut(20));
        return p;
    }

    private JPanel overviewPage() {
        JPanel p = new JPanel();
        p.setBackground(BACKGROUND);
        p.setBorder(new EmptyBorder(26,36,24,36));
        p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));
        JPanel hero = panel();
        hero.setBackground(BACKGROUND);
        hero.setBorder(new EmptyBorder(8,0,8,0));
        hero.setLayout(new BoxLayout(hero,BoxLayout.Y_AXIS));
        selectedName.setForeground(Color.WHITE);
        selectedName.setFont(new Font("Segoe UI",Font.BOLD,30));
        JPanel heroHeader = new JPanel(new BorderLayout(12,0));
        heroHeader.setOpaque(false);
        heroHeader.add(selectedName,BorderLayout.WEST);
        JLabel reasonLogo = new JLabel();
        reasonLogo.setPreferredSize(new Dimension(170,92));
        reasonLogo.setHorizontalAlignment(SwingConstants.RIGHT);
        heroHeader.add(reasonLogo,BorderLayout.EAST);
        loadArtworkAsync("https://reasonps.com/static/img/logo.png",reasonLogo,160,88);
        JLabel desc = new JLabel("Manage your plugins or launch the selected client.");
        desc.setForeground(new Color(190,195,200));
        hero.add(heroHeader);
        hero.add(Box.createVerticalStrut(8));
        hero.add(desc);
        hero.add(Box.createVerticalStrut(22));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT,10,0));
        actions.setOpaque(false);
        actions.add(updatePlay);
        actions.add(play);
        hero.add(actions);
        p.add(hero);
        p.add(Box.createVerticalStrut(18));

        JPanel featureHeading = new JPanel(new BorderLayout());
        featureHeading.setOpaque(false);
        JLabel featuresTitle = new JLabel("FEATURES");
        featuresTitle.setForeground(Color.WHITE);
        featuresTitle.setFont(new Font("Segoe UI",Font.BOLD,14));
        featureHeading.add(featuresTitle,BorderLayout.WEST);
        p.add(featureHeading);
        p.add(Box.createVerticalStrut(6));
        JLabel featureIntro = new JLabel("Included with the launcher");
        featureIntro.setForeground(MUTED);
        featureIntro.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(featureIntro);
        p.add(Box.createVerticalStrut(10));

        JPanel featureGrid = new JPanel(new GridLayout(1,4,10,0));
        featureGrid.setOpaque(false);
        String[][] features = {
            {"PVM PLUGINS","Helper and automation options for supported bosses.","AVAILABLE"},
            {"LIVE DEBUGGING","Record and review client activity.","AVAILABLE"},
            {"[P] SKILLING","Planned","COMING SOON"},
            {"[P] ONE CLICK","Planned","COMING SOON"}
        };
        for (String[] feature : features) {
            JPanel tile = new JPanel();
            tile.setOpaque(false);
            tile.setBackground(BACKGROUND);
            tile.setBorder(new EmptyBorder(12,4,12,4));
            tile.setLayout(new BoxLayout(tile,BoxLayout.Y_AXIS));
            JLabel symbol = new JLabel("◆");
            symbol.setForeground(ACCENT);
            symbol.setFont(new Font("Segoe UI Symbol",Font.BOLD,13));
            symbol.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel title = new JLabel(feature[0]);
            title.setForeground(Color.WHITE);
            title.setFont(new Font("Segoe UI",Font.BOLD,10));
            title.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel description = new JLabel("<html><div style='width:145px;color:#aebbd0'>" + feature[1] + "</div></html>");
            description.setFont(new Font("Segoe UI",Font.PLAIN,10));
            description.setAlignmentX(Component.LEFT_ALIGNMENT);
            JLabel availability = new JLabel(feature[2]);
            availability.setForeground(ACCENT);
            availability.setFont(new Font("Segoe UI",Font.BOLD,9));
            availability.setAlignmentX(Component.LEFT_ALIGNMENT);
            tile.add(symbol);
            tile.add(Box.createVerticalStrut(8));
            tile.add(title);
            tile.add(Box.createVerticalStrut(8));
            tile.add(description);
            tile.add(Box.createVerticalGlue());
            tile.add(availability);
            featureGrid.add(tile);
        }
        featureGrid.setPreferredSize(new Dimension(760,150));
        featureGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE,150));
        featureGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(featureGrid);
        p.add(Box.createVerticalStrut(12));

        status.setForeground(ACCENT);
        status.setFont(new Font("Segoe UI",Font.BOLD,11));
        p.add(status);

        updatePlay.addActionListener(e -> updateAndLaunch());
        play.addActionListener(e -> launchSelectedClient());
        return p;
    }

    private JPanel clientsPage() {
        JPanel p = page("CLIENT LIBRARY");
        JLabel intro = new JLabel("Choose which client to launch.");
        intro.setForeground(MUTED);
        intro.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(intro);
        p.add(Box.createVerticalStrut(12));

        // Keep the preview and its information column inside the available page width.
        // The old fixed 520px preview + 330px details column exceeded the card's 780px width.
        JPanel previewPanel = new JPanel(new BorderLayout(16,0));
        previewPanel.setBackground(SURFACE);
        previewPanel.setBorder(new EmptyBorder(12,12,12,12));
        previewPanel.setPreferredSize(new Dimension(780,316));
        previewPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE,316));
        liveClientPreview = new JLabel("Client View Feed",SwingConstants.CENTER);
        liveClientPreview.setForeground(MUTED);
        liveClientPreview.setOpaque(true);
        liveClientPreview.setBackground(new Color(30,34,38));
        liveClientPreview.setPreferredSize(new Dimension(500,281));
        liveClientPreview.setMinimumSize(new Dimension(240,135));
        previewPanel.add(liveClientPreview,BorderLayout.CENTER);
        JPanel previewDetails = new JPanel();
        previewDetails.setOpaque(false);
        previewDetails.setPreferredSize(new Dimension(190,0));
        previewDetails.setLayout(new BoxLayout(previewDetails,BoxLayout.Y_AXIS));
        liveClientPreviewStatus = new JLabel("CLIENT VIEW FEED");
        liveClientPreviewStatus.setForeground(Color.WHITE);
        liveClientPreviewStatus.setFont(new Font("Segoe UI",Font.BOLD,14));
        liveClientPreviewStatus.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel previewDescription = new JLabel("<html><div style='width:180px;color:#aebbd0'>Live view of the game window. Keep the client open for the clearest preview.</div></html>");
        previewDescription.setAlignmentX(Component.LEFT_ALIGNMENT);
        previewDetails.add(Box.createVerticalStrut(12));
        previewDetails.add(liveClientPreviewStatus);
        previewDetails.add(Box.createVerticalStrut(10));
        previewDetails.add(previewDescription);
        previewPanel.add(previewDetails,BorderLayout.EAST);
        p.add(previewPanel);
        p.add(Box.createVerticalStrut(16));

        JPanel grid = new JPanel(new GridLayout(2,3,14,14));
        grid.setOpaque(false);
        for (String[] item : CLIENTS) grid.add(createClientCard(item));
        p.add(grid);
        p.add(Box.createVerticalStrut(16));

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT,10,0));
        actions.setOpaque(false);
        JButton launch = button("LAUNCH SELECTED CLIENT",ACCENT,Color.BLACK);
        launch.addActionListener(e -> launchSelectedClient());
        actions.add(launch);
        p.add(actions);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private JPanel createClientCard(String[] item) {
        String name = item[0];
        JPanel card = new JPanel(new BorderLayout(8,8));
        card.setBackground(SURFACE);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(new Color(39,43,47),1),
            new EmptyBorder(14,14,12,14)));
        card.setPreferredSize(new Dimension(240,190));

        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT,10,0));
        top.setOpaque(false);
        JLabel icon = new JLabel("●");
        icon.setForeground(ACCENT);
        icon.setFont(new Font("Segoe UI Emoji",Font.BOLD,26));
        icon.setPreferredSize(new Dimension(42,42));
        iconLabels.put(name,icon);
        JLabel title = new JLabel(name);
        title.setForeground(Color.WHITE);
        title.setFont(new Font("Segoe UI",Font.BOLD,16));
        top.add(icon);
        top.add(title);
        card.add(top,BorderLayout.NORTH);

        JLabel description = new JLabel("<html><div style='width:190px;color:#aebbd0'>" + item[3] + "</div></html>");
        description.setFont(new Font("Segoe UI",Font.PLAIN,11));
        card.add(description,BorderLayout.CENTER);

        JButton select = button(name.equals(selectedClient) ? "SELECTED" : "SELECT CLIENT",
            name.equals(selectedClient) ? new Color(39,43,47) : new Color(39,43,47),
            name.equals(selectedClient) ? new Color(145,151,157) : Color.WHITE);
        select.setPreferredSize(new Dimension(190,34));
        select.setBorder(new EmptyBorder(8,10,8,10));
        select.addActionListener(e -> selectClient(name));
        selectionButtons.put(name,select);
        card.add(select,BorderLayout.SOUTH);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        card.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent e) { selectClient(name); }
        });
        return card;
    }

    private void selectClient(String name) {
        selectedClient = name;
        selectedName.setText(name);
        if (selectedClientFooterText != null) selectedClientFooterText.setText(name);
        if (selectedClientFooterIcon != null) {
            JLabel selectedIcon = iconLabels.get(name);
            selectedClientFooterIcon.setIcon(selectedIcon == null ? null : selectedIcon.getIcon());
            selectedClientFooterIcon.setText(selectedIcon != null && selectedIcon.getIcon() == null ? selectedIcon.getText() : "");
            selectedClientFooterIcon.setForeground(new Color(145,151,157));
        }
        play.setText(name.equals("Reason") ? "PLAY CLIENT" : "OPEN DOWNLOAD PAGE");
        updatePlay.setEnabled(name.equals("Reason"));
        updatePlay.setToolTipText(name.equals("Reason") ? null : "Plugin updates are for Reason only.");
        for (Map.Entry<String,JButton> entry : selectionButtons.entrySet()) {
            boolean selected = entry.getKey().equals(name);
            entry.getValue().setText(selected ? "SELECTED" : "SELECT CLIENT");
            entry.getValue().setBackground(selected ? new Color(39,43,47) : new Color(39,43,47));
            entry.getValue().setForeground(selected ? new Color(145,151,157) : Color.WHITE);
        }
        status.setText(name.equals("Reason") ? "Reason selected — ready to play" :
            name.toUpperCase(Locale.ROOT) + " SELECTED  •  OFFICIAL CLIENT PAGE");
    }

    private JPanel settingsPage() {
        JPanel p = page("SETTINGS");
        JCheckBox confirm = new JCheckBox("Confirm before installing plugin updates",setting("confirmUpdates",true));
        styleCheck(confirm);
        confirm.addActionListener(e -> saveSetting("confirmUpdates",confirm.isSelected()));
        p.add(confirm);
        p.add(Box.createVerticalStrut(25));
        JLabel devLabel = new JLabel("Developer tools");
        devLabel.setForeground(Color.WHITE);
        devLabel.setFont(new Font("Segoe UI",Font.BOLD,15));
        devLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(devLabel);
        p.add(Box.createVerticalStrut(8));
        JCheckBox devMode = new JCheckBox("Dev Mode");
        styleCheck(devMode);
        devMode.addActionListener(e -> {
            if (devMode.isSelected()) {
                JPasswordField key = new JPasswordField(18);
                int result = JOptionPane.showConfirmDialog(frame,key,"Unlock developer tools",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
                if (result != JOptionPane.OK_OPTION || !"REASONPVM-7264".equals(new String(key.getPassword()))) {
                    devMode.setSelected(false);
                    JOptionPane.showMessageDialog(frame,"The access key was incorrect.","Dev Mode",JOptionPane.WARNING_MESSAGE);
                    return;
                }
                eventViewerUnlocked = true;
                replayNav.setVisible(true);
                status.setText("DEV MODE ENABLED");
            } else {
                eventViewerUnlocked = false;
                replayNav.setVisible(false);
                cards.show(pages,"settings");
                status.setText("DEV MODE DISABLED • EVENT VIEWER LOCKED");
            }
        });
        devMode.setSelected(eventViewerUnlocked);
        p.add(devMode);
        p.add(Box.createVerticalStrut(20));
        JButton save = button("SAVE SETTINGS",ACCENT,Color.BLACK);
        save.addActionListener(e -> { saveSettings(); status.setText("Settings saved."); });
        p.add(save);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private static void styleRuneLiteScrollPane(JScrollPane pane) {
        pane.setBorder(BorderFactory.createLineBorder(new Color(57,62,67)));
        pane.getViewport().setBackground(SURFACE);
        pane.getVerticalScrollBar().setUI(new RuneLiteScrollBarUI());
        pane.getHorizontalScrollBar().setUI(new RuneLiteScrollBarUI());
        pane.getVerticalScrollBar().setUnitIncrement(18);
        pane.getHorizontalScrollBar().setUnitIncrement(18);
        pane.getVerticalScrollBar().setPreferredSize(new Dimension(10,0));
        pane.getHorizontalScrollBar().setPreferredSize(new Dimension(0,10));
        pane.getVerticalScrollBar().setBackground(BACKGROUND);
        pane.getHorizontalScrollBar().setBackground(BACKGROUND);
    }

    private static final class RuneLiteScrollBarUI extends BasicScrollBarUI {
        @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
        @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
        private JButton zeroButton() {
            JButton button = new JButton();
            button.setPreferredSize(new Dimension(0,0));
            button.setMinimumSize(new Dimension(0,0));
            button.setMaximumSize(new Dimension(0,0));
            button.setFocusable(false);
            button.setBorder(BorderFactory.createEmptyBorder());
            return button;
        }
        @Override protected void paintTrack(Graphics graphics, JComponent component, Rectangle bounds) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(BACKGROUND);
            g.fillRect(bounds.x,bounds.y,bounds.width,bounds.height);
            g.dispose();
        }
        @Override protected void paintThumb(Graphics graphics, JComponent component, Rectangle bounds) {
            if (bounds.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(isDragging ? new Color(151,112,190) : isThumbRollover() ? new Color(130,137,145) : new Color(91,98,106));
            g.fillRoundRect(bounds.x+2,bounds.y+2,Math.max(1,bounds.width-4),Math.max(1,bounds.height-4),8,8);
            g.dispose();
        }
    }

    private void styleCheck(JCheckBox c) {
        c.setOpaque(false);
        c.setForeground(Color.WHITE);
        c.setFont(new Font("Segoe UI",Font.PLAIN,14));
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    private JPanel panel() {
        JPanel p = new JPanel();
        p.setBackground(SURFACE);
        p.setBorder(new EmptyBorder(22,22,22,22));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private static JButton button(String text,Color bg,Color fg) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.setForeground(fg);
        b.setBackground(bg);
        b.setFont(new Font("Segoe UI",Font.BOLD,11));
        b.setBorder(new EmptyBorder(12,16,12,16));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private void loadWindowIconAsync() {
        new SwingWorker<Image,Void>() {
            protected Image doInBackground() throws Exception {
                return ImageIO.read(URI.create("https://i.ibb.co/rfQvw0TJ/Neon-Hooded-Panda-Esports-Mascot.png").toURL());
            }
            protected void done() {
                try { Image image=get(); if(image!=null) frame.setIconImage(image.getScaledInstance(64,64,Image.SCALE_SMOOTH)); }
                catch(Exception ignored) { }
            }
        }.execute();
    }

    private void loadArtworkAsync(String url, JLabel target, int width, int height) {
        new SwingWorker<ImageIcon,Void>() {
            protected ImageIcon doInBackground() throws Exception {
                Image image=ImageIO.read(URI.create(url).toURL());
                if(image==null) throw new IOException("Image could not be decoded.");
                return new ImageIcon(fitImage(image,width,height));
            }
            protected void done() {
                try { target.setIcon(get()); target.setText(""); }
                catch(Exception ignored) { target.setText("PANDA SCRIPTS"); }
            }
        }.execute();
    }

    private static BufferedImage toRuneLiteGrey(Image source) {
        int width=source.getWidth(null), height=source.getHeight(null);
        BufferedImage result=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=result.createGraphics(); g.drawImage(source,0,0,null); g.dispose();
        for(int y=0;y<height;y++) for(int x=0;x<width;x++) {
            int pixel=result.getRGB(x,y), alpha=(pixel>>>24)&0xff;
            int red=(pixel>>>16)&0xff, green=(pixel>>>8)&0xff, blue=pixel&0xff;
            int grey=(int)Math.round(red*0.2126+green*0.7152+blue*0.0722);
            result.setRGB(x,y,(alpha<<24)|(grey<<16)|(grey<<8)|grey);
        }
        return result;
    }

    private static Image fitImage(Image source,int maxWidth,int maxHeight) {
        double scale=Math.min((double)maxWidth/source.getWidth(null),(double)maxHeight/source.getHeight(null));
        int w=Math.max(1,(int)Math.round(source.getWidth(null)*scale));
        int h=Math.max(1,(int)Math.round(source.getHeight(null)*scale));
        Image scaled=source.getScaledInstance(w,h,Image.SCALE_SMOOTH);
        return scaled;
    }

    private void loadClientIconsAsync() {
        new SwingWorker<Map<String,ImageIcon>,Void>() {
            protected Map<String,ImageIcon> doInBackground() throws Exception {
                Map<String,ImageIcon> result = new LinkedHashMap<>();
                for (String[] item : CLIENTS) {
                    String name = item[0];
                    String domain = name.equals("Near Reality") ? "near-reality.com" : item[1];
                    Image image = fetchClientIcon("https://www.google.com/s2/favicons?domain=" + domain + "&sz=128");
                    if (image == null) image = fetchClientIcon("https://icons.duckduckgo.com/ip3/" + domain + ".ico");
                    if (image == null) image = fetchClientIcon("https://" + domain + "/favicon.ico");
                    if (image != null) {
                        result.put(name,new ImageIcon(fitImage(image,42,42)));
                    } else {
                        System.err.println("[Panda Scripts] Could not load client logo for " + name + " (" + domain + ")");
                    }
                }
                return result;
            }
            protected void done() {
                try {
                    Map<String,ImageIcon> loaded = get();
                    for (String[] item : CLIENTS) {
                        JLabel label = iconLabels.get(item[0]);
                        if (label == null) continue;
                        ImageIcon icon = loaded.get(item[0]);
                        if (icon != null) {
                            label.setText("");
                            label.setIcon(icon);
                        } else {
                            label.setIcon(null);
                            label.setText(item[0].equals("Near Reality") ? "NR" :
                                item[0].equals("Roat Pkz") ? "RP" :
                                item[0].equals("Reason") ? "R" : item[0].substring(0,1));
                            label.setForeground(new Color(145,151,157));
                            label.setHorizontalAlignment(SwingConstants.CENTER);
                            label.setOpaque(true);
                            label.setBackground(new Color(39,43,47));
                        }
                    }
                } catch (Exception ex) {
                    System.err.println("[Panda Scripts] Client logo loading failed: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private Image fetchClientIcon(String address) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(address))
                .timeout(Duration.ofSeconds(7))
                .header("User-Agent","Mozilla/5.0 PandaScriptsLauncher/1.0")
                .GET().build();
            HttpResponse<byte[]> response = http.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length < 100) return null;
            try (ByteArrayInputStream input = new ByteArrayInputStream(response.body())) {
                return ImageIO.read(input);
            }
        } catch (Exception ex) {
            System.err.println("[Panda Scripts] Icon source failed (" + address + "): " + ex.getMessage());
            return null;
        }
    }

    private void loadUpdateNotesAsync() {
        if (updateNotes == null) return;
        updateNotes.setText("Loading recent changes…");
        new SwingWorker<String,Void>() {
            protected String doInBackground() throws Exception {
                HttpRequest request = HttpRequest.newBuilder(URI.create(API))
                    .timeout(Duration.ofSeconds(25)).header("User-Agent","PandaScripts-JAR/3.2")
                    .header("Accept","application/vnd.github+json").GET().build();
                HttpResponse<String> response = http.send(request,HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300)
                    throw new IOException("GitHub returned HTTP " + response.statusCode());
                String json = response.body();
                String body = jsonString(json,"body");
                Map<String,List<String>> grouped = new LinkedHashMap<>();
                if (body != null) {
                    for (String raw : body.replace("\r","").split("\n")) {
                        String line = raw.trim().replaceFirst("^[-*]\\s*","");
                        if (line.isEmpty() || line.startsWith("#") || line.toLowerCase(Locale.ROOT).contains("source commit") || line.toLowerCase(Locale.ROOT).matches(".*reason[- ]pvm[- ]build[- ]?\\d+.*") || line.toLowerCase(Locale.ROOT).startsWith("published:")) continue;
                        String lower = line.toLowerCase(Locale.ROOT);
                        String category = lower.contains("timeline") || lower.contains("recorder") || lower.contains("replay") ? "Timeline Recorder" :
                            lower.contains("debug") || lower.contains("projectile") || lower.contains("developer") ? "Developer Tools" :
                            lower.contains("launcher") || lower.contains("install") || lower.contains("branding") || lower.contains("settings") || lower.contains("update") ? "Launcher" :
                            lower.contains("logic") || lower.contains("fix") || lower.contains("bug") || lower.contains("dodge") || lower.contains("combat") || lower.contains("path") ? "Gameplay & Logic" : "Panda Scripts";
                        grouped.computeIfAbsent(category,k->new ArrayList<>()).add(line);
                    }
                }
                StringBuilder out = new StringBuilder("WHAT'S NEW  •  PANDA SCRIPTS\n\n");
                if (grouped.isEmpty()) out.append("No detailed release notes were published for this build.");
                for (Map.Entry<String,List<String>> section : grouped.entrySet()) {
                    out.append(section.getKey()).append("\n");
                    for (String line : section.getValue().stream().distinct().limit(12).collect(Collectors.toList()))
                        out.append("  •  ").append(line).append("\n");
                    out.append("\n");
                }
                return out.toString();
            }
            protected void done() {
                try { updateNotes.setText(get()); updateNotes.setCaretPosition(0); }
                catch(Exception ex) {
                    Throwable cause = ex.getCause()==null ? ex : ex.getCause();
                    updateNotes.setText("Couldn't load recent changes.\n\n" + cause.getMessage());
                }
            }
        }.execute();
    }

    private static String formatTimeAgo(java.time.Duration age) {
        long minutes=Math.max(0,age.toMinutes());
        if(minutes<1) return "Just now";
        if(minutes<60) return minutes+" min"+(minutes==1?"":"s")+" ago";
        long hours=age.toHours();
        if(hours<24) return hours+" hour"+(hours==1?"":"s")+" ago";
        long days=age.toDays();
        if(days<7) return days+" day"+(days==1?"":"s")+" ago";
        return java.time.LocalDate.now().minusDays(days).toString();
    }

    private void loadReplaySessions() {
        if(replaySessions==null) return;
        DefaultListModel<String> model=new DefaultListModel<>();
        Path root=HOME.resolve("panda-scripts/recordings");
        if(Files.isDirectory(root)) try(Stream<Path> dirs=Files.list(root)) {
            dirs.filter(Files::isDirectory).filter(d->Files.isRegularFile(d.resolve("video-index.jsonl")))
                .sorted((a,b)->{try{return Files.getLastModifiedTime(b).compareTo(Files.getLastModifiedTime(a));}catch(IOException ex){return 0;}})
                .forEach(d->model.addElement(d.getFileName().toString()));
        } catch(IOException ignored) {}
        if(model.isEmpty()) model.addElement("No video recordings found");
        replaySessions.setModel(model);
    }

    private void loadSelectedReplay() {
        if (replaySessions == null || replaySessions.getSelectedValue() == null) return;
        String name = replaySessions.getSelectedValue();
        Path folder = HOME.resolve("panda-scripts/recordings").resolve(name);
        if (!Files.isDirectory(folder)) return;
        activeReplayFolder = folder;
        if (replayTimer != null) replayTimer.stop();
        replayFrames.clear();
        replayTickDetails.clear();
        replayEvents.setText("Reading recording…");
        replayInfo.setText("Loading session data…");
        new SwingWorker<Void,Void>() {
            private final List<ReplayFrame> frames = new ArrayList<>();
            private final Map<Long,List<String>> events = new LinkedHashMap<>();
            protected Void doInBackground() throws Exception {
                Path index = folder.resolve("video-index.jsonl");
                if (!Files.isRegularFile(index)) throw new IOException("Missing video-index.jsonl.");
                for (String line : Files.readAllLines(index)) {
                    String file = jsonString(line,"file");
                    long elapsed = jsonLong(line,"elapsedMs",-1);
                    long tick = jsonLong(line,"tick",-1);
                    if (file == null || elapsed < 0 || tick < 0) continue;
                    Path frame = folder.resolve(file).normalize();
                    if (!frame.startsWith(folder.normalize())) continue;
                    if (Files.isRegularFile(frame)) frames.add(new ReplayFrame(frame,elapsed,tick));
                }
                Path timeline = folder.resolve("timeline.jsonl");
                if (Files.isRegularFile(timeline)) {
                    for (String line : Files.readAllLines(timeline)) {
                        long tick = jsonLong(line,"tick",-1);
                        if (tick < 0) continue;
                        String type = jsonString(line,"type");
                        List<String> details = events.computeIfAbsent(tick,k->new ArrayList<>());
                        if ("event".equalsIgnoreCase(type)) {
                            String event = jsonString(line,"event");
                            String detail = jsonString(line,"detail");
                            details.add((event==null?"Event":event)+(detail==null||detail.isBlank()?"":": "+detail));
                        } else if ("tick".equalsIgnoreCase(type)) {
                            Matcher player = Pattern.compile("\"player\"\\s*:\\s*\\{([^}]*)\\}").matcher(line);
                            if (player.find()) {
                                String data=player.group(1);
                                details.add("PLAYER  "+valueOr(jsonString(data,"name"),"Player")+"  •  "+jsonLong(data,"x",0)+","+jsonLong(data,"y",0)+"  •  animation "+jsonLong(data,"animation",-1));
                            }
                            Matcher npcs=Pattern.compile("\"npcs\"\\s*:\\s*\\[(.*?)\\]").matcher(line);
                            if(npcs.find()) {
                                Matcher npc=Pattern.compile("\\{([^{}]*)\\}").matcher(npcs.group(1));
                                while(npc.find()) {
                                    String data=npc.group(1);
                                    details.add("NPC  "+valueOr(jsonString(data,"name"),"NPC")+" [id "+jsonLong(data,"id",-1)+"]  •  "+jsonLong(data,"x",0)+","+jsonLong(data,"y",0)+"  •  animation "+jsonLong(data,"animation",-1));
                                }
                            }
                        }
                    }
                }
                frames.sort(Comparator.comparingLong(f -> f.elapsedMs));
                return null;
            }
            protected void done() {
                try {
                    get();
                    replayFrames.addAll(frames);
                    replayTickDetails.putAll(events);
                    replaySlider.setMinimum(0);
                    replaySlider.setMaximum(Math.max(0,replayFrames.size()-1));
                    replaySlider.setValue(0);
                    replaySlider.setEnabled(!replayFrames.isEmpty());
                    if (replayFrames.isEmpty()) {
                        replayInfo.setText("No readable JPEG frames were found in this recording.");
                        replayPreview.setIcon(null);
                        replayPreview.setText("No video frames");
                        replayEvents.setText(events.isEmpty() ? "No timeline events were recorded." : "Events loaded. Select a frame to inspect its tick.");
                    } else {
                        replayInfo.setText(replayFrames.size()+" frames • "+name);
                        showReplayFrame();
                    }
                } catch(Exception ex) {
                    Throwable cause=ex.getCause()==null?ex:ex.getCause();
                    replayInfo.setText("Could not read recording: "+cause.getMessage());
                    replayEvents.setText("Timeline load failed: "+cause.getMessage());
                }
            }
        }.execute();
    }

    private void showReplayFrame() {
        if(replayFrames.isEmpty()||replaySlider==null) return;
        int index=Math.max(0,Math.min(replaySlider.getValue(),replayFrames.size()-1));
        ReplayFrame frame=replayFrames.get(index);
        try {
            Image image=ImageIO.read(frame.file.toFile());
            if(image==null) throw new IOException("Frame image could not be decoded.");
            replayPreview.setIcon(new ImageIcon(fitImage(image,640,360)));
            replayPreview.setText("");
            replayInfo.setText("Frame "+(index+1)+"/"+replayFrames.size()+"  •  Tick "+frame.tick+"  •  "+String.format(Locale.ROOT,"%.1fs",frame.elapsedMs/1000.0));
            loadReplayEventsForTick(frame.tick);
        } catch(Exception ex) { replayPreview.setIcon(null); replayPreview.setText("Frame unavailable"); replayInfo.setText(ex.getMessage()); }
    }

    private static String jsonString(String json,String key) {
        Matcher m=Pattern.compile("\""+Pattern.quote(key)+"\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        if (!m.find()) return null;
        return m.group(1).replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t")
            .replace("\\\"", "\"").replace("\\\\", "\\");
    }
    private static long jsonLong(String json,String key,long fallback) {
        Matcher m=Pattern.compile("\\\""+Pattern.quote(key)+"\\\"\\s*:\\s*(-?\\d+)").matcher(json);
        try{return m.find()?Long.parseLong(m.group(1)):fallback;}catch(Exception ex){return fallback;}
    }
    private void loadReplayTimelineCache(Path folder) throws IOException {
        Path path=folder.resolve("timeline.jsonl");
        if(!Files.isRegularFile(path)) return;
        for(String line:Files.readAllLines(path)) {
            long tick=jsonLong(line,"tick",-1);
            if(tick<0) continue;
            List<String> details=replayTickDetails.computeIfAbsent(tick,k->new ArrayList<>());
            String type=jsonString(line,"type");
            if("event".equalsIgnoreCase(type)) {
                String event=jsonString(line,"event");
                String detail=jsonString(line,"detail");
                details.add((event==null?"Event":event)+(detail==null||detail.isBlank()?"":": "+detail));
            } else if("tick".equalsIgnoreCase(type)) {
                Matcher player=Pattern.compile("\\\"player\\\"\\s*:\\s*\\{([^}]*)\\}").matcher(line);
                if(player.find()) {
                    String data=player.group(1);
                    details.add("PLAYER  "+valueOr(jsonString(data,"name"),"Player")+"  •  "+jsonLong(data,"x",0)+","+jsonLong(data,"y",0)+"  •  animation "+jsonLong(data,"animation",-1));
                }
                            Matcher npcs=Pattern.compile("\"npcs\"\\s*:\\s*\\[(.*?)\\]").matcher(line);
                if(npcs.find()) {
                    Matcher npc=Pattern.compile("\\{([^{}]*)\\}").matcher(npcs.group(1));
                    while(npc.find()) {
                        String data=npc.group(1);
                        details.add("NPC  "+valueOr(jsonString(data,"name"),"NPC")+" [id "+jsonLong(data,"id",-1)+"]  •  "+jsonLong(data,"x",0)+","+jsonLong(data,"y",0)+"  •  animation "+jsonLong(data,"animation",-1));
                    }
                }
            }
        }
    }
    private static String valueOr(String value,String fallback) { return value==null||value.isBlank()?fallback:value; }
    private void loadReplayEventsForTick(long tick) {
        if(replayEvents==null) return;
        List<String> details=replayTickDetails.get(tick);
        replayEvents.setText(details==null||details.isEmpty()?"No recorded events for this tick.":String.join("\n",details));
        replayEvents.setCaretPosition(0);
    }

    private void toggleReplay() {
        if(replayFrames.isEmpty()) return;
        if(replayTimer!=null&&replayTimer.isRunning()) { replayTimer.stop(); return; }
        replayTimer=new javax.swing.Timer(200,e->{
            if(replaySlider.getValue()>=replaySlider.getMaximum()) { replayTimer.stop(); return; }
            int current=replaySlider.getValue();
            long delay=Math.max(40,Math.min(2000,replayFrames.get(current+1).elapsedMs-replayFrames.get(current).elapsedMs));
            replayTimer.setDelay((int)delay);
            replaySlider.setValue(current+1);
        });
        replayTimer.start();
    }

    private void openReplayVideo() {
        if(activeReplayFolder==null) return;
        Path video=activeReplayFolder.resolve("recording.mp4");
        try {
            if(!Files.isRegularFile(video)) throw new IOException("This recording has no MP4 export yet. Stop the recording first.");
            Desktop.getDesktop().open(video.toFile());
        } catch(Exception ex) { JOptionPane.showMessageDialog(frame,ex.getMessage(),"Event Viewer",JOptionPane.INFORMATION_MESSAGE); }
    }

    private void loadSettings() {
        try {
            Files.createDirectories(SETTINGS_DIR);
            if (Files.exists(SETTINGS_FILE))
                try (InputStream in=Files.newInputStream(SETTINGS_FILE)) { settings.load(in); }
        } catch(IOException ex) { status.setText("SETTINGS COULD NOT BE LOADED"); }
    }
    private boolean setting(String key,boolean fallback) {
        return Boolean.parseBoolean(settings.getProperty(key,Boolean.toString(fallback)));
    }
    private void saveSetting(String key,boolean value) {
        settings.setProperty(key,Boolean.toString(value));
        saveSettings();
    }
    private void saveSettings() {
        try {
            Files.createDirectories(SETTINGS_DIR);
            try(OutputStream out=Files.newOutputStream(SETTINGS_FILE)) {
                settings.store(out,"Panda Scripts launcher settings");
            }
        } catch(IOException ex) {
            JOptionPane.showMessageDialog(frame,"Could not save settings: "+ex.getMessage());
        }
    }

    private void refreshClientStatus() {
        boolean running = ProcessHandle.allProcesses().anyMatch(ph -> {
            String cmd = ph.info().commandLine().orElse("").toLowerCase(Locale.ROOT);
            return cmd.contains("client.jar") && cmd.contains(".reason");
        });
        clientState.setText(running ? "● ACTIVE  •  RUNNING" : "○ NOT RUNNING");
        clientState.setForeground(running ? new Color(145,151,157) : MUTED);
    }

    private void updateAndLaunch() {
        if (!selectedClient.equals("Reason")) {
            status.setText("PLUGIN UPDATES ARE ONLY AVAILABLE FOR PANDA SCRIPTS");
            return;
        }
        updatePlay.setEnabled(false);
        play.setEnabled(false);
        status.setText("CHECKING FOR PLUGIN UPDATES...");
        new SwingWorker<Void,String>() {
            protected Void doInBackground() throws Exception {
                HttpRequest req=HttpRequest.newBuilder(URI.create(API))
                    .header("User-Agent","PandaScripts-JAR/1.0").GET().build();
                String json=http.send(req,HttpResponse.BodyHandlers.ofString()).body();
                String tag=match(json,"\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
                String[] prefixes={"Reason-","Argentavis-","P-Timeline-","P-LiveDebugging-","Bandos-Prayer-"};
                Map<String,String> assets=new LinkedHashMap<>();
                for(String prefix:prefixes) {
                    Matcher m=Pattern.compile("\"name\"\\s*:\\s*\"("+Pattern.quote(prefix)+"[^\"]+\\.jar)\".*?\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"",Pattern.DOTALL).matcher(json);
                    if(!m.find()) throw new IOException("Latest release is missing "+prefix+" plugin JAR.");
                    assets.put(m.group(1),m.group(2));
                }
                Path tagFile=SETTINGS_DIR.resolve("plugin-release.txt");
                boolean current=Files.exists(tagFile)&&Files.readString(tagFile).trim().equals(tag)
                    &&assets.keySet().stream().allMatch(n->Files.exists(PLUGINS.resolve(n)));
                if(current) { publish("PLUGINS UP TO DATE  •  STARTING REASONPS"); SwingUtilities.invokeLater(ReasonPvmLauncher.this::launchClient); return null; }
                if(setting("confirmUpdates",true)) {
                    int answer=JOptionPane.showConfirmDialog(frame,
                        "Install Panda Scripts updates?\n\n"+String.join("\n",assets.keySet()),
                        "Plugin updates available",JOptionPane.YES_NO_OPTION);
                    if(answer!=JOptionPane.YES_OPTION) { publish("UPDATE CANCELLED"); return null; }
                }
                Files.createDirectories(PLUGINS);
                for(Map.Entry<String,String> a:assets.entrySet()) {
                    publish("DOWNLOADING "+a.getKey());
                    HttpRequest dl=HttpRequest.newBuilder(URI.create(a.getValue()))
                        .header("User-Agent","PandaScripts-JAR/1.0").GET().build();
                    HttpResponse<byte[]> response=http.send(dl,HttpResponse.BodyHandlers.ofByteArray());
                    if(response.statusCode()!=200) throw new IOException("Download failed: "+a.getKey());
                    Path stagedJar = PLUGINS.resolve(a.getKey()+".download");
                    Files.write(stagedJar,response.body());
                    validatePluginJar(stagedJar, a.getKey());
                }
                // All new JARs have been downloaded and validated. Install them before
                // removing superseded plugins, so a failed download never leaves the
                // client without its previous working set.
                for(String name:assets.keySet())
                    Files.move(PLUGINS.resolve(name+".download"),PLUGINS.resolve(name),StandardCopyOption.REPLACE_EXISTING);
                // Remove superseded Bandos Prayer versions only. Keep independent
                // plugins such as Argentavis and P-Timeline untouched.
                try(Stream<Path> files=Files.list(PLUGINS)) {
                    files.filter(file -> {
                        String name=file.getFileName().toString();
                        return name.startsWith("Bandos-Prayer-") && name.endsWith(".jar")
                            && !assets.containsKey(name);
                    }).forEach(file -> {
                        try { Files.deleteIfExists(file); } catch(IOException ignored) { }
                    });
                }
                Files.createDirectories(SETTINGS_DIR);
                Files.writeString(tagFile,tag);
                publish("PLUGINS UPDATED: "+tag);
                SwingUtilities.invokeLater(ReasonPvmLauncher.this::launchClient);
                return null;
            }
            protected void process(List<String> chunks) {
                if(!chunks.isEmpty()) status.setText(chunks.get(chunks.size()-1));
            }
            protected void done() {
                updatePlay.setEnabled(selectedClient.equals("Reason"));
                play.setEnabled(true);
                try { get(); }
                catch(Exception ex) {
                    status.setText("UPDATE FAILED");
                    JOptionPane.showMessageDialog(frame,
                        ex.getCause()==null?ex.getMessage():ex.getCause().getMessage(),
                        "Update error",JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static void validatePluginJar(Path jarPath, String assetName) throws IOException {
        Map<String, List<String>> requiredEntries = new LinkedHashMap<>();
        requiredEntries.put("Reason-", Arrays.asList(
            "com/reasonps/plugin/ReasonPSPlugin.class",
            "com/reasonps/plugin/ReasonPSConfig.class",
            "com/reasonps/plugin/TornadoOverlay.class",
            "com/reasonps/plugin/task/DodgeAttackTask.class",
            "com/reasonps/plugin/task/TaskManager.class"
        ));
        requiredEntries.put("P-LiveDebugging-", Arrays.asList(
            "com/reasonps/plugin/ReasonPSTimelinePlugin.class",
            "com/reasonps/plugin/ReasonPSTimelineConfig.class",
            "com/reasonps/plugin/TimelineRecorder.class"
        ));
        // Legacy standalone plugins are retained and validated as readable JARs.
        requiredEntries.put("Argentavis-", Collections.emptyList());
        requiredEntries.put("P-Timeline-", Collections.emptyList());
        requiredEntries.put("Bandos-Prayer-", Arrays.asList(
            "com/reasonps/bandos/BandosPlugin.class",
            "com/reasonps/bandos/BandosTracker.class",
            "com/reasonps/bandos/BandosTask.class",
            "com/reasonps/bandos/BandosOverlay.class"
        ));

        List<String> required = requiredEntries.entrySet().stream()
            .filter(entry -> assetName.startsWith(entry.getKey()))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElseThrow(() -> new IOException("Unrecognised plugin asset: " + assetName));

        if (!Files.isRegularFile(jarPath) || Files.size(jarPath) < 1000) {
            throw new IOException("Downloaded plugin is empty or incomplete: " + assetName);
        }

        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (String entry : required) {
                if (jar.getJarEntry(entry) == null) {
                    throw new IOException("Plugin JAR is missing " + entry + ": " + assetName);
                }
            }
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("Downloaded plugin is not a valid JAR: " + assetName, ex);
        }
    }

    private void publish(String message) {
        SwingUtilities.invokeLater(() -> status.setText(message));
    }

    private static String match(String s,String regex)throws IOException {
        Matcher m=Pattern.compile(regex).matcher(s);
        if(!m.find()) throw new IOException("Could not read latest release information.");
        return m.group(1);
    }

    private void launchSelectedClient() {
        if (selectedClient.equals("Reason")) {
            updateAndLaunch();
            return;
        }
        for (String[] item : CLIENTS) {
            if (item[0].equals(selectedClient)) {
                try {
                    if (!Desktop.isDesktopSupported()) throw new IOException("Opening web links is not supported on this system.");
                    Desktop.getDesktop().browse(URI.create(item[2]));
                    status.setText("OPENED " + selectedClient.toUpperCase(Locale.ROOT) + " OFFICIAL PAGE");
                } catch(Exception ex) {
                    JOptionPane.showMessageDialog(frame,ex.getMessage(),"Could not open client page",JOptionPane.ERROR_MESSAGE);
                }
                return;
            }
        }
    }

    private void launchClient() {
        try {
            if(!Files.exists(JAVA)) {
                JOptionPane.showMessageDialog(frame,"Bundled Java was not found: "+JAVA);
                return;
            }
            if(!Files.exists(CLIENT)) {
                JOptionPane.showMessageDialog(frame,"Reason client was not found: "+CLIENT);
                return;
            }
            if (reasonClientProcess != null && reasonClientProcess.isAlive()) {
                status.setText("REASONPS CLIENT IS ALREADY RUNNING");
            } else {
                java.util.List<String> command = new ArrayList<>();
                command.add(JAVA.toString());
                if (eventViewerUnlocked) command.add("-ea");
                command.add("-jar");
                command.add(CLIENT.toString());
                if (eventViewerUnlocked) command.add("--developer-mode");
                reasonClientProcess = new ProcessBuilder(command)
                    .directory(CLIENT.getParent().toFile()).start();
                status.setText("REASONPS CLIENT LAUNCHED");
            }
            startLiveClientPreview();
            refreshClientStatus();
        } catch(Exception ex) {
            JOptionPane.showMessageDialog(frame,ex.getMessage(),"Launch failed",JOptionPane.ERROR_MESSAGE);
        }
    }

    private void startLiveClientPreview() {
        if (liveClientPreviewTimer == null) {
            liveClientPreviewTimer = new javax.swing.Timer(1800, e -> { if (frame.getState() != Frame.ICONIFIED) refreshLiveClientPreview(); });
            liveClientPreviewTimer.setCoalesce(true);
        }
        if (!liveClientPreviewTimer.isRunning()) liveClientPreviewTimer.start();
        refreshLiveClientPreview();
    }

    private void refreshLiveClientPreview() {
        if (liveClientPreview == null || liveClientPreviewStatus == null || reasonClientProcess == null || !reasonClientProcess.isAlive()) {
            if (liveClientPreviewStatus != null) liveClientPreviewStatus.setText("WAITING FOR GAME WINDOW");
            if (liveClientPreview != null) { liveClientPreview.setIcon(null); liveClientPreview.setText("Game window preview"); }
            return;
        }
        if (screenRobot == null) { liveClientPreviewStatus.setText("SCREEN CAPTURE IS UNAVAILABLE"); return; }
        if (livePreviewCaptureRunning) return;
        livePreviewCaptureRunning = true;
        final long clientPid = reasonClientProcess.pid();
        new SwingWorker<BufferedImage,Void>() {
            @Override protected BufferedImage doInBackground() throws Exception {
                String script = "Add-Type -TypeDefinition 'using System; using System.Runtime.InteropServices; public class WinRect { [DllImport(\"user32.dll\")] public static extern bool GetWindowRect(IntPtr h, out RECT r); [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; } }'; " +
                    "$p=Get-Process -Id " + clientPid + " -ErrorAction SilentlyContinue; " +
                    "if($p -and $p.MainWindowHandle -ne 0){$r=New-Object 'WinRect+RECT'; if([WinRect]::GetWindowRect($p.MainWindowHandle,[ref]$r)){ '{0},{1},{2},{3}' -f $r.Left,$r.Top,($r.Right-$r.Left),($r.Bottom-$r.Top) }}";
                Process probe = new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",script).redirectErrorStream(true).start();
                if (!probe.waitFor(2,java.util.concurrent.TimeUnit.SECONDS)) { probe.destroyForcibly(); return null; }
                String bounds = new String(probe.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
                String lastLine = bounds.lines().filter(line -> line.matches("-?\\\\d+,-?\\\\d+,\\\\d+,\\\\d+")).reduce((a,b) -> b).orElse("");
                if (lastLine.isEmpty()) return null;
                String[] parts = lastLine.split(",");
                int x=Integer.parseInt(parts[0]), y=Integer.parseInt(parts[1]);
                int width=Integer.parseInt(parts[2]), height=Integer.parseInt(parts[3]);
                if (width<80 || height<60 || width>10000 || height>10000) return null;
                Rectangle boundsRect = new Rectangle(x,y,width,height).intersection(new Rectangle(Toolkit.getDefaultToolkit().getScreenSize()));
                if (boundsRect.width<80 || boundsRect.height<60) return null;
                return screenRobot.createScreenCapture(boundsRect);
            }
            @Override protected void done() {
                livePreviewCaptureRunning = false;
                try {
                    BufferedImage capture = get();
                    if (capture == null) { liveClientPreviewStatus.setText("WAITING FOR THE GAME WINDOW..."); return; }
                    liveClientPreviewCapture = capture;
                    int targetWidth = Math.max(1, liveClientPreview.getWidth());
                    int targetHeight = Math.max(1, liveClientPreview.getHeight());
                    double scale = Math.min((double) targetWidth / capture.getWidth(),
                        (double) targetHeight / capture.getHeight());
                    int scaledWidth = Math.max(1, (int) Math.round(capture.getWidth() * scale));
                    int scaledHeight = Math.max(1, (int) Math.round(capture.getHeight() * scale));
                    Image scaled = capture.getScaledInstance(scaledWidth,scaledHeight,Image.SCALE_SMOOTH);
                    liveClientPreview.setIcon(new ImageIcon(scaled));
                    liveClientPreview.setText("");
                    liveClientPreviewStatus.setText("GAME WINDOW • LIVE");
                } catch (Exception ex) {
                    liveClientPreviewStatus.setText("GAME WINDOW PREVIEW UNAVAILABLE");
                }
            }
        }.execute();
    }

    private void open(Path path) {
        try {
            Files.createDirectories(path);
            Desktop.getDesktop().open(path.toFile());
        } catch(Exception ex) {
            JOptionPane.showMessageDialog(frame,ex.getMessage());
        }
    }
}
