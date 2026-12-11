import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.*;
import java.util.stream.*;

public final class ReasonPvmLauncher {
    private static final String API = "https://api.github.com/repos/projectexp/ReasonPVM-Downloads/releases/latest";
    private static final Path HOME = Paths.get(System.getProperty("user.home"), ".reason");
    private static final Path JAVA = HOME.resolve("jre/bin/javaw.exe");
    private static final Path CLIENT = HOME.resolve("repository2/client.jar");
    private static final Path PLUGINS = HOME.resolve("sideloaded-plugins");
    private static final Path SETTINGS_DIR = Paths.get(System.getenv("APPDATA") == null ? System.getProperty("user.home") : System.getenv("APPDATA"), "PandaScripts");
    private static final Path SETTINGS_FILE = SETTINGS_DIR.resolve("launcher.properties");
    private final Properties settings = new Properties();
    private final JFrame frame = new JFrame("Panda Scripts");
    private final JLabel status = new JLabel("READY TO PLAY");
    private final JLabel clientState = new JLabel("CHECKING CLIENT...");
    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);
    private final JButton updatePlay = button("UPDATE & PLAY", new Color(177,92,255), Color.BLACK);
    private final JButton play = button("PLAY CLIENT", new Color(38,52,73), Color.WHITE);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ReasonPvmLauncher().show());
    }

    private ReasonPvmLauncher() {
        loadSettings();
        frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        frame.setMinimumSize(new Dimension(900, 650));
        frame.setSize(1080, 720);
        frame.setLocationRelativeTo(null);
        frame.getContentPane().setBackground(new Color(11,16,27));
        buildUi();
        new javax.swing.Timer(2000, e -> refreshClientStatus()).start();
        refreshClientStatus();
    }

    private void show() { frame.setVisible(true); }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(new Color(11,16,27));
        JPanel side = new JPanel();
        side.setBackground(new Color(14,21,34));
        side.setPreferredSize(new Dimension(220, 0));
        side.setBorder(new EmptyBorder(28,18,20,18));
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        JLabel brand = new JLabel("<html><b style='font-size:22px'>PANDA</b><br><span style='color:#aebbd0'>S C R I P T S</span></html>");
        brand.setForeground(Color.WHITE);
        brand.setBorder(new EmptyBorder(4,8,34,0));
        side.add(brand);
        side.add(nav("⌂   Overview", "overview"));
        side.add(nav("▦   My clients", "clients"));
        side.add(nav("⚙   Settings", "settings"));
        side.add(Box.createVerticalGlue());
        JLabel footer = new JLabel("PANDA SCRIPTS  •  GAME HUB");
        footer.setForeground(new Color(151,164,185));
        side.add(footer);

        pages.add(overviewPage(), "overview");
        pages.add(clientsPage(), "clients");
        pages.add(settingsPage(), "settings");
        root.add(side, BorderLayout.WEST);
        root.add(pages, BorderLayout.CENTER);
        frame.setContentPane(root);
    }

    private JButton nav(String label, String page) {
        JButton b = new JButton(label);
        b.setAlignmentX(Component.LEFT_ALIGNMENT);
        b.setMaximumSize(new Dimension(190,44));
        b.setPreferredSize(new Dimension(190,44));
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setForeground(Color.WHITE);
        b.setBackground(new Color(30,38,57));
        b.setBorder(new EmptyBorder(8,12,8,8));
        b.addActionListener(e -> cards.show(pages,page));
        return b;
    }

    private JPanel page(String title) {
        JPanel p = new JPanel();
        p.setBackground(new Color(11,16,27));
        p.setBorder(new EmptyBorder(28,34,28,34));
        p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));
        JLabel heading = new JLabel(title);
        heading.setForeground(Color.WHITE);
        heading.setFont(new Font("Segoe UI",Font.BOLD,25));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(heading);
        p.add(Box.createVerticalStrut(22));
        return p;
    }

    private JPanel overviewPage() {
        JPanel p = page("Panda Scripts  •  Game Hub");
        JPanel hero = panel();
        hero.setLayout(new BoxLayout(hero,BoxLayout.Y_AXIS));
        JLabel name = new JLabel("ReasonPS");
        name.setForeground(Color.WHITE); name.setFont(new Font("Segoe UI",Font.BOLD,30));
        JLabel desc = new JLabel("Your RuneScape private server client and plugins.");
        desc.setForeground(new Color(190,202,218));
        hero.add(name); hero.add(Box.createVerticalStrut(8)); hero.add(desc); hero.add(Box.createVerticalStrut(22));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT,10,0)); actions.setOpaque(false);
        actions.add(updatePlay); actions.add(play);
        hero.add(actions);
        p.add(hero);
        p.add(Box.createVerticalStrut(20));
        JPanel active = panel(); active.setLayout(new BorderLayout());
        JLabel activeTitle = new JLabel("REASONPS CLIENT");
        activeTitle.setForeground(Color.WHITE); activeTitle.setFont(new Font("Segoe UI",Font.BOLD,15));
        clientState.setForeground(new Color(177,92,255));
        active.add(activeTitle,BorderLayout.WEST); active.add(clientState,BorderLayout.EAST);
        p.add(active);
        p.add(Box.createVerticalStrut(20));
        JButton folders = button("OPEN PLUGIN FOLDER",new Color(29,42,61),Color.WHITE);
        folders.addActionListener(e -> open(PLUGINS));
        JButton clientFolder = button("OPEN CLIENT FOLDER",new Color(29,42,61),Color.WHITE);
        clientFolder.addActionListener(e -> open(CLIENT.getParent()));
        JPanel quick = new JPanel(new FlowLayout(FlowLayout.LEFT,10,0)); quick.setOpaque(false);
        quick.add(folders); quick.add(clientFolder); p.add(quick);
        p.add(Box.createVerticalGlue());
        p.add(status);
        updatePlay.addActionListener(e -> updateAndLaunch());
        play.addActionListener(e -> launchClient());
        return p;
    }

    private JPanel clientsPage() {
        JPanel p = page("My clients");
        JPanel card = panel(); card.setLayout(new BorderLayout());
        JLabel n = new JLabel("ReasonPS"); n.setForeground(Color.WHITE); n.setFont(new Font("Segoe UI",Font.BOLD,20));
        card.add(n,BorderLayout.WEST); card.add(clientState,BorderLayout.EAST);
        p.add(card);
        p.add(Box.createVerticalStrut(14));
        JButton start = button("PLAY REASONPS",new Color(177,92,255),Color.BLACK);
        start.addActionListener(e -> launchClient()); p.add(start);
        return p;
    }

    private JPanel settingsPage() {
        JPanel p = page("Settings");
        JCheckBox confirm = new JCheckBox("Ask before installing plugin updates", setting("confirmUpdates",true));
        JCheckBox launchAfter = new JCheckBox("Launch ReasonPS after installing updates", setting("launchAfterUpdate",true));
        JCheckBox minimize = new JCheckBox("Start launcher minimized", setting("startMinimized",false));
        styleCheck(confirm); styleCheck(launchAfter); styleCheck(minimize);
        confirm.addActionListener(e -> saveSetting("confirmUpdates",confirm.isSelected()));
        launchAfter.addActionListener(e -> saveSetting("launchAfterUpdate",launchAfter.isSelected()));
        minimize.addActionListener(e -> saveSetting("startMinimized",minimize.isSelected()));
        p.add(confirm); p.add(Box.createVerticalStrut(14)); p.add(launchAfter); p.add(Box.createVerticalStrut(14)); p.add(minimize);
        p.add(Box.createVerticalStrut(25));
        JButton save = button("SAVE SETTINGS",new Color(177,92,255),Color.BLACK);
        save.addActionListener(e -> { saveSettings(); status.setText("SETTINGS SAVED"); });
        p.add(save);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private void styleCheck(JCheckBox c) {
        c.setOpaque(false); c.setForeground(Color.WHITE); c.setFont(new Font("Segoe UI",Font.PLAIN,14));
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    private JPanel panel() {
        JPanel p = new JPanel(); p.setBackground(new Color(19,27,43));
        p.setBorder(new EmptyBorder(24,24,24,24)); p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    private static JButton button(String text, Color bg, Color fg) {
        JButton b = new JButton(text); b.setFocusPainted(false); b.setForeground(fg); b.setBackground(bg);
        b.setFont(new Font("Segoe UI",Font.BOLD,12)); b.setBorder(new EmptyBorder(13,18,13,18));
        return b;
    }

    private void loadSettings() {
        try { Files.createDirectories(SETTINGS_DIR); if(Files.exists(SETTINGS_FILE)) try(InputStream in=Files.newInputStream(SETTINGS_FILE)){settings.load(in);} }
        catch(IOException ex) { status.setText("SETTINGS COULD NOT BE LOADED"); }
    }
    private boolean setting(String key, boolean fallback) { return Boolean.parseBoolean(settings.getProperty(key,Boolean.toString(fallback))); }
    private void saveSetting(String key, boolean value) { settings.setProperty(key,Boolean.toString(value)); saveSettings(); }
    private void saveSettings() {
        try { Files.createDirectories(SETTINGS_DIR); try(OutputStream out=Files.newOutputStream(SETTINGS_FILE)){settings.store(out,"Panda Scripts launcher settings");} }
        catch(IOException ex) { JOptionPane.showMessageDialog(frame,"Could not save settings: "+ex.getMessage()); }
    }

    private void refreshClientStatus() {
        boolean running = ProcessHandle.allProcesses().anyMatch(ph -> {
            String cmd = ph.info().commandLine().orElse("").toLowerCase(Locale.ROOT);
            return cmd.contains("client.jar") && cmd.contains(".reason");
        });
        clientState.setText(running ? "● ACTIVE  •  RUNNING" : "○ NOT RUNNING");
        clientState.setForeground(running ? new Color(95,220,174) : new Color(151,164,185));
    }

    private void updateAndLaunch() {
        updatePlay.setEnabled(false); play.setEnabled(false); status.setText("CHECKING FOR PLUGIN UPDATES...");
        new SwingWorker<Void,String>() {
            protected Void doInBackground() throws Exception {
                HttpRequest req=HttpRequest.newBuilder(URI.create(API)).header("User-Agent","PandaScripts-JAR/1.0").GET().build();
                String json=http.send(req,HttpResponse.BodyHandlers.ofString()).body();
                String tag=match(json,"\\"tag_name\\"\\s*:\\s*\\"([^\\"]+)\\"");
                String[] prefixes={"Argentavis-","ReasonPSTimeline-"};
                Map<String,String> assets=new LinkedHashMap<>();
                for(String prefix:prefixes) {
                    Matcher m=Pattern.compile("\\"name\\"\\s*:\\s*\\"("+Pattern.quote(prefix)+"[^\\"]+\\.jar)\\".*?\\"browser_download_url\\"\\s*:\\s*\\"([^\\"]+)\\"",Pattern.DOTALL).matcher(json);
                    if(!m.find()) throw new IOException("Latest release is missing "+prefix+" plugin JAR.");
                    assets.put(m.group(1),m.group(2));
                }
                Path tagFile=SETTINGS_DIR.resolve("plugin-release.txt");
                boolean current=Files.exists(tagFile)&&Files.readString(tagFile).trim().equals(tag)&&assets.keySet().stream().allMatch(n->Files.exists(PLUGINS.resolve(n)));
                if(current){publish("PLUGINS UP TO DATE");return null;}
                if(setting("confirmUpdates",true)) {
                    int answer=JOptionPane.showConfirmDialog(frame,"Install Reason PVM updates?\n\n"+String.join("\n",assets.keySet()),"Plugin updates available",JOptionPane.YES_NO_OPTION);
                    if(answer!=JOptionPane.YES_OPTION){publish("UPDATE CANCELLED");return null;}
                }
                Files.createDirectories(PLUGINS);
                for(Map.Entry<String,String> a:assets.entrySet()){
                    publish("DOWNLOADING "+a.getKey());
                    HttpRequest dl=HttpRequest.newBuilder(URI.create(a.getValue())).header("User-Agent","PandaScripts-JAR/1.0").GET().build();
                    HttpResponse<byte[]> response=http.send(dl,HttpResponse.BodyHandlers.ofByteArray());
                    if(response.statusCode()!=200) throw new IOException("Download failed: "+a.getKey());
                    Files.write(PLUGINS.resolve(a.getKey()+".download"),response.body());
                }
                try(Stream<Path> files=Files.list(PLUGINS)){files.filter(f->f.toString().endsWith(".jar")).forEach(f->{try{Files.deleteIfExists(f);}catch(IOException ignored){}});}
                for(String name:assets.keySet()) Files.move(PLUGINS.resolve(name+".download"),PLUGINS.resolve(name),StandardCopyOption.REPLACE_EXISTING);
                Files.createDirectories(SETTINGS_DIR); Files.writeString(tagFile,tag);
                publish("PLUGINS UPDATED: "+tag);
                if(setting("launchAfterUpdate",true)) SwingUtilities.invokeLater(this::launchClient);
                return null;
            }
            protected void process(java.util.List<String> chunks){if(!chunks.isEmpty())status.setText(chunks.get(chunks.size()-1));}
            private void publish(String s){publish(s);}
            protected void done(){updatePlay.setEnabled(true);play.setEnabled(true);try{get();}catch(Exception ex){status.setText("UPDATE FAILED");JOptionPane.showMessageDialog(frame,ex.getCause()==null?ex.getMessage():ex.getCause().getMessage(),"Update error",JOptionPane.ERROR_MESSAGE);}}
        }.execute();
    }

    private static String match(String s,String regex)throws IOException {Matcher m=Pattern.compile(regex).matcher(s);if(!m.find())throw new IOException("Could not read latest release information.");return m.group(1);}
    private void launchClient() {
        try {
            if(!Files.exists(JAVA)){JOptionPane.showMessageDialog(frame,"Bundled Java was not found: "+JAVA);return;}
            if(!Files.exists(CLIENT)){JOptionPane.showMessageDialog(frame,"ReasonPS client was not found: "+CLIENT);return;}
            new ProcessBuilder(JAVA.toString(),"-jar",CLIENT.toString()).directory(CLIENT.getParent().toFile()).start();
            status.setText("REASONPS CLIENT LAUNCHED"); refreshClientStatus();
        } catch(Exception ex){JOptionPane.showMessageDialog(frame,ex.getMessage(),"Launch failed",JOptionPane.ERROR_MESSAGE);}
    }
    private void open(Path path) {
        try { Files.createDirectories(path); Desktop.getDesktop().open(path.toFile()); }
        catch(Exception ex){JOptionPane.showMessageDialog(frame,ex.getMessage());}
    }
}
