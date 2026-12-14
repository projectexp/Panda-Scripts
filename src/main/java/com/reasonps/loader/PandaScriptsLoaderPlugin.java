package com.reasonps.loader;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarFile;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.inject.Inject;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.PluginPanel;

@PluginDescriptor(
    name = "[P] Loader",
    description = "Install and update Panda Scripts plugins from the official downloads repository.",
    tags = {"panda", "scripts", "loader", "plugins", "updates"},
    enabledByDefault = false
)
public class PandaScriptsLoaderPlugin extends Plugin
{
    private static final String RELEASE_API =
        "https://api.github.com/repos/projectexp/ReasonPVM-Downloads/releases/latest";
    private static final String DOWNLOAD_PREFIX =
        "https://github.com/projectexp/ReasonPVM-Downloads/releases/download/";
    private static final Path PLUGIN_DIRECTORY = Paths.get(
        System.getProperty("user.home"), ".reason-local", ".runelite", "sideloaded-plugins");

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    @Inject
    private ClientToolbar clientToolbar;

    private LoaderPanel panel;
    private NavigationButton navigationButton;

    @Override
    protected void startUp()
    {
        panel = new LoaderPanel();
        navigationButton = NavigationButton.builder()
            .tooltip("[P] Loader")
            .icon(createIcon())
            .priority(7)
            .panel(panel)
            .build();
        clientToolbar.addNavigation(navigationButton);
        panel.refresh();
    }

    @Override
    protected void shutDown()
    {
        if (navigationButton != null)
        {
            clientToolbar.removeNavigation(navigationButton);
            navigationButton = null;
        }
        panel = null;
    }

    private BufferedImage createIcon()
    {
        BufferedImage image = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try
        {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            // Panda head silhouette with ears, eye patches and a small muzzle.
            g.setColor(Color.BLACK);
            g.fillOval(1, 1, 9, 9);
            g.fillOval(14, 1, 9, 9);
            g.setColor(Color.WHITE);
            g.fillOval(3, 5, 18, 18);
            g.setColor(Color.BLACK);
            g.fillOval(5, 9, 6, 7);
            g.fillOval(13, 9, 6, 7);
            g.setColor(Color.WHITE);
            g.fillOval(7, 10, 2, 2);
            g.fillOval(15, 10, 2, 2);
            g.setColor(Color.BLACK);
            g.fillOval(10, 16, 4, 3);
            g.drawArc(9, 17, 6, 4, 200, 140);
        }
        finally
        {
            g.dispose();
        }
        return image;
    }

    private final class LoaderPanel extends PluginPanel
    {
        private final JPanel list = new JPanel();
        private final JLabel status = new JLabel("Checking for available plugins...");
        private final JLabel releaseLabel = new JLabel(" ");
        private List<PluginAsset> assets = new ArrayList<>();

        private LoaderPanel()
        {
            Color background = new Color(35, 35, 35);
            Color muted = new Color(155, 160, 168);
            setLayout(new BorderLayout(0, 10));
            setBackground(background);
            setBorder(BorderFactory.createEmptyBorder(12, 10, 10, 10));

            JPanel header = new JPanel();
            header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
            header.setBackground(background);

            JLabel eyebrow = new JLabel("PANDA SCRIPTS");
            eyebrow.setForeground(new Color(145, 150, 160));
            eyebrow.setFont(eyebrow.getFont().deriveFont(Font.BOLD, 9f));
            JLabel title = new JLabel("Plugin Manager");
            title.setForeground(new Color(245, 246, 248));
            title.setFont(title.getFont().deriveFont(Font.BOLD, 18f));
            JLabel subtitle = new JLabel("Keep your plugins up to date.");
            subtitle.setForeground(muted);
            subtitle.setFont(subtitle.getFont().deriveFont(11f));

            JButton installAll = new JButton("Install All");
            installAll.setAlignmentX(LEFT_ALIGNMENT);
            installAll.setFont(installAll.getFont().deriveFont(Font.BOLD, 12f));
            installAll.setForeground(Color.WHITE);
            installAll.setBackground(new Color(49, 105, 76));
            installAll.setFocusPainted(false);
            installAll.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(67, 133, 96)),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
            installAll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            installAll.addActionListener(e -> installAll());

            JButton refresh = new JButton("Check for updates");
            refresh.setAlignmentX(LEFT_ALIGNMENT);
            refresh.setForeground(new Color(190, 195, 203));
            refresh.setBackground(new Color(47, 49, 54));
            refresh.setFocusPainted(false);
            refresh.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(70, 73, 80)),
                BorderFactory.createEmptyBorder(6, 10, 6, 10)));
            refresh.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            refresh.addActionListener(e -> refresh());

            releaseLabel.setForeground(new Color(135, 141, 151));
            releaseLabel.setFont(releaseLabel.getFont().deriveFont(10f));
            status.setForeground(new Color(190, 195, 203));
            status.setFont(status.getFont().deriveFont(11f));

            header.add(eyebrow);
            header.add(Box.createVerticalStrut(4));
            header.add(title);
            header.add(Box.createVerticalStrut(3));
            header.add(subtitle);
            header.add(Box.createVerticalStrut(13));
            header.add(installAll);
            header.add(Box.createVerticalStrut(6));
            header.add(refresh);
            header.add(Box.createVerticalStrut(12));
            header.add(releaseLabel);
            header.add(Box.createVerticalStrut(4));
            header.add(status);
            header.add(Box.createVerticalStrut(8));
            header.add(new javax.swing.JSeparator());

            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            list.setBackground(background);
            list.setBorder(BorderFactory.createEmptyBorder(8, 0, 8, 2));
            JScrollPane scroll = new JScrollPane(list);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.getViewport().setBackground(background);
            scroll.getVerticalScrollBar().setUnitIncrement(14);
            add(header, BorderLayout.NORTH);
            add(scroll, BorderLayout.CENTER);
        }

        private void refresh()
        {
            status.setText("Checking GitHub releases...");
            new SwingWorker<List<PluginAsset>, Void>()
            {
                private String releaseTag;

                @Override
                protected List<PluginAsset> doInBackground() throws Exception
                {
                    HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASE_API))
                        .header("User-Agent", "Panda-Scripts-Loader")
                        .header("Accept", "application/vnd.github+json")
                        .timeout(Duration.ofSeconds(30))
                        .GET().build();
                    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 404)
                    {
                        return new ArrayList<>();
                    }
                    if (response.statusCode() != 200)
                    {
                        throw new IOException("GitHub returned HTTP " + response.statusCode());
                    }

                    JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
                    releaseTag = release.has("tag_name") ? release.get("tag_name").getAsString() : "";
                    JsonArray releaseAssets = release.getAsJsonArray("assets");
                    List<PluginAsset> found = new ArrayList<>();
                    if (releaseAssets != null)
                    {
                        for (JsonElement element : releaseAssets)
                        {
                            JsonObject asset = element.getAsJsonObject();
                            String name = asset.get("name").getAsString();
                            String url = asset.get("browser_download_url").getAsString();
                            long size = asset.has("size") ? asset.get("size").getAsLong() : 0;
                            if (isPluginAsset(name, url, size))
                            {
                                found.add(new PluginAsset(name, url, size));
                            }
                        }
                    }
                    found.sort(Comparator.comparing(a -> a.name.toLowerCase(Locale.ROOT)));
                    return found;
                }

                @Override
                protected void done()
                {
                    try
                    {
                        assets = get();
                        releaseLabel.setText(releaseTag == null || releaseTag.isEmpty()
                            ? "Latest public release"
                            : "Release " + releaseTag);
                        status.setText(assets.isEmpty()
                            ? "No plugin JARs found in the latest release."
                            : assets.size() + " plugin(s) available.");
                        renderAssets();
                    }
                    catch (Exception ex)
                    {
                        status.setText("Couldn't check releases: " + rootMessage(ex));
                    }
                }
            }.execute();
        }

        private void renderAssets()
        {
            list.removeAll();
            if (assets.isEmpty())
            {
                JPanel empty = new JPanel();
                empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
                empty.setBackground(new Color(43, 45, 50));
                empty.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(65, 68, 75)),
                    BorderFactory.createEmptyBorder(14, 12, 14, 12)));
                empty.setAlignmentX(LEFT_ALIGNMENT);
                JLabel heading = new JLabel("No plugins available");
                heading.setForeground(new Color(230, 232, 235));
                heading.setFont(heading.getFont().deriveFont(Font.BOLD, 12f));
                JLabel hint = new JLabel("Published plugins will appear here.");
                hint.setForeground(new Color(155, 160, 168));
                hint.setFont(hint.getFont().deriveFont(10f));
                empty.add(heading);
                empty.add(Box.createVerticalStrut(5));
                empty.add(hint);
                list.add(empty);
            }

            for (PluginAsset asset : assets)
            {
                boolean installed = Files.isRegularFile(PLUGIN_DIRECTORY.resolve(asset.name));
                boolean olderInstalled = !installed && hasInstalledFamily(asset.name);
                JPanel row = new JPanel(new BorderLayout(8, 4));
                row.setBackground(new Color(43, 45, 50));
                row.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(63, 66, 73)),
                    BorderFactory.createEmptyBorder(9, 9, 9, 9)));
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
                row.setAlignmentX(LEFT_ALIGNMENT);

                JPanel text = new JPanel();
                text.setOpaque(false);
                text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
                JLabel name = new JLabel(displayName(asset.name));
                name.setForeground(new Color(235, 237, 240));
                name.setFont(name.getFont().deriveFont(Font.BOLD, 12f));
                JLabel detail = new JLabel(installed ? "Current version installed"
                    : olderInstalled ? "An update is available" : formatBytes(asset.size) + "  ·  Ready to install");
                detail.setForeground(new Color(151, 157, 166));
                detail.setFont(detail.getFont().deriveFont(10f));
                text.add(name);
                text.add(Box.createVerticalStrut(4));
                text.add(detail);

                JLabel badge = new JLabel(installed ? "  INSTALLED  "
                    : olderInstalled ? "  UPDATE  " : "  AVAILABLE  ");
                badge.setFont(badge.getFont().deriveFont(Font.BOLD, 8f));
                badge.setOpaque(true);
                badge.setBorder(BorderFactory.createEmptyBorder(4, 5, 4, 5));
                if (installed)
                {
                    badge.setForeground(new Color(151, 213, 171));
                    badge.setBackground(new Color(39, 66, 50));
                }
                else if (olderInstalled)
                {
                    badge.setForeground(new Color(239, 195, 119));
                    badge.setBackground(new Color(75, 59, 34));
                }
                else
                {
                    badge.setForeground(new Color(177, 184, 196));
                    badge.setBackground(new Color(57, 60, 68));
                }

                row.add(text, BorderLayout.CENTER);
                row.add(badge, BorderLayout.EAST);
                list.add(row);
                list.add(Box.createVerticalStrut(7));
            }
            list.revalidate();
            list.repaint();
        }

        private void installAll()
        {
            List<PluginAsset> pending = new ArrayList<>();
            for (PluginAsset asset : assets)
            {
                if (!Files.isRegularFile(PLUGIN_DIRECTORY.resolve(asset.name)))
                {
                    pending.add(asset);
                }
            }
            if (pending.isEmpty())
            {
                status.setText("All available plugins are already installed.");
                return;
            }

            new SwingWorker<Integer, String>()
            {
                @Override
                protected Integer doInBackground() throws Exception
                {
                    int installed = 0;
                    for (PluginAsset asset : pending)
                    {
                        publish("Installing " + asset.name + "...");
                        downloadAndInstall(asset);
                        installed++;
                    }
                    return installed;
                }

                @Override
                protected void process(List<String> messages)
                {
                    if (!messages.isEmpty())
                    {
                        status.setText(messages.get(messages.size() - 1));
                    }
                }

                @Override
                protected void done()
                {
                    try
                    {
                        int count = get();
                        status.setText(count + " plugin(s) installed. Restart the client to load them.");
                        renderAssets();
                        JOptionPane.showMessageDialog(LoaderPanel.this,
                            count + " plugin(s) installed.\nRestart the client to load them.",
                            "Installation complete", JOptionPane.INFORMATION_MESSAGE);
                    }
                    catch (Exception ex)
                    {
                        status.setText("Install All stopped: " + rootMessage(ex));
                        renderAssets();
                        JOptionPane.showMessageDialog(LoaderPanel.this,
                            "Install All stopped: " + rootMessage(ex) + "\nSuccessfully installed files have been kept.",
                            "Installation issue", JOptionPane.WARNING_MESSAGE);
                    }
                }
            }.execute();
        }

        private void downloadAndInstall(PluginAsset asset) throws Exception
        {
            Files.createDirectories(PLUGIN_DIRECTORY);
            Path staged = PLUGIN_DIRECTORY.resolve(asset.name + ".download");
            HttpRequest request = HttpRequest.newBuilder(URI.create(asset.url))
                .header("User-Agent", "Panda-Scripts-Loader")
                .timeout(Duration.ofMinutes(3))
                .GET().build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200 || response.body().length < 5000)
            {
                throw new IOException("The plugin download was incomplete (HTTP "
                    + response.statusCode() + ").");
            }
            Files.write(staged, response.body());
            try (JarFile jar = new JarFile(staged.toFile()))
            {
                if (jar.size() == 0)
                {
                    throw new IOException("The downloaded file is not a valid plugin JAR.");
                }
            }
            catch (Exception ex)
            {
                Files.deleteIfExists(staged);
                throw ex;
            }

            Path destination = PLUGIN_DIRECTORY.resolve(asset.name);
            Files.move(staged, destination, StandardCopyOption.REPLACE_EXISTING);

            // Remove superseded versions only after the new JAR has been safely installed.
            String family = pluginFamily(asset.name);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(PLUGIN_DIRECTORY, "*.jar"))
            {
                for (Path existing : stream)
                {
                    if (!existing.equals(destination)
                        && pluginFamily(existing.getFileName().toString()).equalsIgnoreCase(family))
                    {
                        Files.deleteIfExists(existing);
                    }
                }
            }
        }

        private boolean hasInstalledFamily(String name)
        {
            if (!Files.isDirectory(PLUGIN_DIRECTORY))
            {
                return false;
            }
            String family = pluginFamily(name);
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(PLUGIN_DIRECTORY, "*.jar"))
            {
                for (Path existing : stream)
                {
                    if (pluginFamily(existing.getFileName().toString()).equalsIgnoreCase(family))
                    {
                        return true;
                    }
                }
            }
            catch (IOException ignored)
            {
                return false;
            }
            return false;
        }
    }

    private static boolean isPluginAsset(String name, String url, long size)
    {
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.matches("[a-z0-9._-]+\\.jar")
            || lower.contains("launcher")
            || lower.contains("loader")
            || lower.equals("reason-0.5.2.jar")
            || size < 5000)
        {
            return false;
        }
        try
        {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                && "github.com".equalsIgnoreCase(uri.getHost())
                && url.startsWith(DOWNLOAD_PREFIX);
        }
        catch (IllegalArgumentException ex)
        {
            return false;
        }
    }

    private static String pluginFamily(String filename)
    {
        return filename.replaceFirst("(?i)-[0-9][a-z0-9.-]*\\.jar$", "")
            .replaceFirst("(?i)\\.jar$", "");
    }

    private static String displayName(String filename)
    {
        return pluginFamily(filename).replace('-', ' ');
    }

    private static String formatBytes(long bytes)
    {
        if (bytes < 1024)
        {
            return bytes + " B";
        }
        return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
    }

    private static String rootMessage(Throwable throwable)
    {
        Throwable cause = throwable;
        while (cause.getCause() != null)
        {
            cause = cause.getCause();
        }
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }

    private static final class PluginAsset
    {
        private final String name;
        private final String url;
        private final long size;

        private PluginAsset(String name, String url, long size)
        {
            this.name = name;
            this.url = url;
            this.size = size;
        }
    }
}
