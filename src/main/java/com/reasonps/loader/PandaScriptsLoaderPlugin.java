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
    name = "Panda Scripts Loader",
    description = "Browse, install and update Panda Scripts plugins from the official downloads repository.",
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
            .tooltip("Panda Scripts Loader")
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
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try
        {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillOval(1, 1, 14, 14);
            g.setColor(new Color(35, 35, 35));
            g.fillOval(3, 4, 4, 5);
            g.fillOval(9, 4, 4, 5);
            g.fillOval(6, 10, 4, 3);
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
            setLayout(new BorderLayout(0, 8));
            setBackground(new Color(35, 35, 35));

            JPanel header = new JPanel();
            header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
            header.setBackground(new Color(35, 35, 35));
            JLabel title = new JLabel("Panda Scripts Loader");
            title.setForeground(Color.WHITE);
            title.setFont(title.getFont().deriveFont(Font.BOLD, 16f));
            JLabel subtitle = new JLabel("Install and update your plugins");
            subtitle.setForeground(new Color(180, 180, 180));
            subtitle.setFont(subtitle.getFont().deriveFont(11f));
            JButton installAll = new JButton("Install All");
            installAll.setAlignmentX(LEFT_ALIGNMENT);
            installAll.addActionListener(e -> installAll());
            JButton refresh = new JButton("Check for updates");
            refresh.setAlignmentX(LEFT_ALIGNMENT);
            refresh.addActionListener(e -> refresh());
            releaseLabel.setForeground(new Color(160, 160, 160));
            releaseLabel.setFont(releaseLabel.getFont().deriveFont(10f));
            status.setForeground(new Color(220, 220, 220));
            status.setFont(status.getFont().deriveFont(11f));
            header.add(title);
            header.add(Box.createVerticalStrut(3));
            header.add(subtitle);
            header.add(Box.createVerticalStrut(10));
            header.add(installAll);
            header.add(Box.createVerticalStrut(5));
            header.add(refresh);
            header.add(Box.createVerticalStrut(6));
            header.add(releaseLabel);
            header.add(status);

            list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
            list.setBackground(new Color(35, 35, 35));
            JScrollPane scroll = new JScrollPane(list);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.getViewport().setBackground(new Color(35, 35, 35));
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
                JLabel empty = new JLabel("Plugins will appear here when published.");
                empty.setForeground(Color.LIGHT_GRAY);
                list.add(empty);
            }
            for (PluginAsset asset : assets)
            {
                JPanel row = new JPanel(new BorderLayout(5, 4));
                row.setBackground(new Color(48, 48, 48));
                row.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(70, 70, 70)),
                    BorderFactory.createEmptyBorder(7, 7, 7, 7)));
                row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));

                JLabel name = new JLabel(displayName(asset.name));
                name.setForeground(Color.WHITE);
                name.setFont(name.getFont().deriveFont(Font.BOLD, 12f));
                JLabel detail = new JLabel(formatBytes(asset.size));
                detail.setForeground(new Color(175, 175, 175));
                detail.setFont(detail.getFont().deriveFont(10f));
                JPanel labels = new JPanel();
                labels.setOpaque(false);
                labels.setLayout(new BoxLayout(labels, BoxLayout.Y_AXIS));
                labels.add(name);
                labels.add(Box.createVerticalStrut(3));
                labels.add(detail);

                boolean installed = Files.isRegularFile(PLUGIN_DIRECTORY.resolve(asset.name));
                boolean olderInstalled = hasInstalledFamily(asset.name);
                JButton action = new JButton(installed ? "Installed" : olderInstalled ? "Update" : "Install");
                action.setEnabled(!installed);
                action.addActionListener(e -> install(asset, action));
                row.add(labels, BorderLayout.CENTER);
                row.add(action, BorderLayout.EAST);
                list.add(row);
                list.add(Box.createVerticalStrut(6));
            }
            list.revalidate();
            list.repaint();
        }

        private void install(PluginAsset asset, JButton button)
        {
            button.setEnabled(false);
            button.setText("Downloading...");
            status.setText("Downloading " + asset.name + "...");
            new SwingWorker<Void, Void>()
            {
                @Override
                protected Void doInBackground() throws Exception
                {
                    downloadAndInstall(asset);
                    return null;
                }

                @Override
                protected void done()
                {
                    try
                    {
                        get();
                        status.setText(asset.name + " installed. Restart the client to load it.");
                        renderAssets();
                        JOptionPane.showMessageDialog(LoaderPanel.this,
                            displayName(asset.name) + " has been installed.\nRestart the client to load or update it.",
                            "Installation complete", JOptionPane.INFORMATION_MESSAGE);
                    }
                    catch (Exception ex)
                    {
                        button.setEnabled(true);
                        button.setText("Retry");
                        status.setText("Install failed: " + rootMessage(ex));
                    }
                }
            }.execute();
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
                            count + " plugin(s) installed.\\nRestart the client to load them.",
                            "Installation complete", JOptionPane.INFORMATION_MESSAGE);
                    }
                    catch (Exception ex)
                    {
                        status.setText("Install All stopped: " + rootMessage(ex));
                        renderAssets();
                        JOptionPane.showMessageDialog(LoaderPanel.this,
                            "Install All stopped: " + rootMessage(ex) + "\\nSuccessfully installed files have been kept.",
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
