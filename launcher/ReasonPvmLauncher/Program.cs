using System.Diagnostics;
using System.Net.Http;
using System.Text.Json;
using System.Drawing.Drawing2D;

namespace ReasonPvmLauncher;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.Run(new LauncherForm());
    }
}

internal sealed class LauncherForm : Form
{
    private const string LatestReleaseApi = "https://api.github.com/repos/projectexp/ReasonPVM-Downloads/releases/latest";
    private static readonly Color BackgroundColor = Color.FromArgb(11, 16, 27);
    private static readonly Color SurfaceColor = Color.FromArgb(19, 27, 43);
    private static readonly Color MutedColor = Color.FromArgb(151, 164, 185);
    private static readonly Color AccentColor = Color.FromArgb(177, 92, 255);

    private readonly string reasonHome = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".reason");
    private readonly string javaPath;
    private readonly string clientJarPath;
    private readonly string pluginDirectory;
    private readonly Label statusLabel = new()
    {
        AutoSize = false,
        Text = "READY TO PLAY",
        ForeColor = AccentColor,
        Font = new Font("Segoe UI Semibold", 9, FontStyle.Bold),
        TextAlign = ContentAlignment.MiddleLeft
    };
    private readonly Button updateLaunchButton;
    private readonly Button launchButton;
    private readonly ProgressBar progress = new()
    {
        Style = ProgressBarStyle.Marquee,
        MarqueeAnimationSpeed = 28,
        Visible = false,
        Width = 180,
        Height = 5
    };

    public LauncherForm()
    {
        Text = "Panda Scripts";
        MinimumSize = new Size(900, 620);
        Size = new Size(1080, 700);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = BackgroundColor;
        ForeColor = Color.White;
        Font = new Font("Segoe UI", 10);
        FormBorderStyle = FormBorderStyle.Sizable;
        DoubleBuffered = true;

        javaPath = Path.Combine(reasonHome, "jre", "bin", "javaw.exe");
        clientJarPath = Path.Combine(reasonHome, "repository2", "client.jar");
        pluginDirectory = Path.Combine(reasonHome, "sideloaded-plugins");

        updateLaunchButton = MakeButton("UPDATE  &  PLAY", AccentColor, Color.FromArgb(8, 25, 23), 176, 46);
        launchButton = MakeButton("PLAY CLIENT", Color.FromArgb(38, 52, 73), Color.White, 150, 46);
        updateLaunchButton.Click += async (_, _) => await UpdateAndLaunchAsync();
        launchButton.Click += (_, _) => LaunchClient();

        BuildInterface();
        Shown += async (_, _) => await CheckForLauncherUpdateAsync();
    }

    private async Task CheckForLauncherUpdateAsync()
    {
        var appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
        var versionFile = Path.Combine(appData, "launcher-version.txt");
        try
        {
            SetStatus("CHECKING FOR LAUNCHER UPDATES...");
            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("PandaScripts-Launcher/2.1");
            using var response = await http.GetAsync(LatestReleaseApi);
            response.EnsureSuccessStatusCode();
            using var release = JsonDocument.Parse(await response.Content.ReadAsStringAsync());

            var tag = release.RootElement.GetProperty("tag_name").GetString();
            if (string.IsNullOrWhiteSpace(tag))
                return;

            var installedTag = File.Exists(versionFile) ? File.ReadAllText(versionFile).Trim() : "";
            if (string.Equals(installedTag, tag, StringComparison.OrdinalIgnoreCase))
            {
                SetStatus("LAUNCHER UP TO DATE  •  READY TO PLAY");
                return;
            }

            JsonElement launcherAsset = default;
            foreach (var asset in release.RootElement.GetProperty("assets").EnumerateArray())
            {
                if (string.Equals(asset.GetProperty("name").GetString(), "ReasonPvmLauncher.exe", StringComparison.OrdinalIgnoreCase))
                {
                    launcherAsset = asset;
                    break;
                }
            }

            if (launcherAsset.ValueKind == JsonValueKind.Undefined)
                throw new InvalidOperationException("The latest release does not contain the launcher EXE.");

            SetStatus("NEW LAUNCHER VERSION FOUND  •  DOWNLOADING...");
            Directory.CreateDirectory(appData);
            var downloadedExe = Path.Combine(appData, "ReasonPvmLauncher.update.exe");
            var downloadUrl = launcherAsset.GetProperty("browser_download_url").GetString()
                ?? throw new InvalidOperationException("The launcher download URL is missing.");

            using (var download = await http.GetAsync(downloadUrl, HttpCompletionOption.ResponseHeadersRead))
            {
                download.EnsureSuccessStatusCode();
                await using var output = File.Create(downloadedExe);
                await using var input = await download.Content.ReadAsStreamAsync();
                await input.CopyToAsync(output);
            }

            var targetExe = Environment.ProcessPath
                ?? throw new InvalidOperationException("Could not determine the current launcher path.");
            var updaterScript = Path.Combine(appData, "update-launcher.ps1");
            await File.WriteAllTextAsync(updaterScript, """
param([int]$WaitPid, [string]$Downloaded, [string]$Target, [string]$VersionFile, [string]$Version)
while (Get-Process -Id $WaitPid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 400 }
Copy-Item -LiteralPath $Downloaded -Destination $Target -Force
Set-Content -LiteralPath $VersionFile -Value $Version
Start-Process -FilePath $Target
Remove-Item -LiteralPath $Downloaded -Force -ErrorAction SilentlyContinue
""");

            var powershell = Path.Combine(Environment.SystemDirectory, "WindowsPowerShell", "v1.0", "powershell.exe");
            var updater = new ProcessStartInfo
            {
                FileName = powershell,
                UseShellExecute = false,
                CreateNoWindow = true,
                WindowStyle = ProcessWindowStyle.Hidden
            };
            updater.ArgumentList.Add("-NoProfile");
            updater.ArgumentList.Add("-ExecutionPolicy");
            updater.ArgumentList.Add("Bypass");
            updater.ArgumentList.Add("-File");
            updater.ArgumentList.Add(updaterScript);
            updater.ArgumentList.Add("-WaitPid");
            updater.ArgumentList.Add(Environment.ProcessId.ToString());
            updater.ArgumentList.Add("-Downloaded");
            updater.ArgumentList.Add(downloadedExe);
            updater.ArgumentList.Add("-Target");
            updater.ArgumentList.Add(targetExe);
            updater.ArgumentList.Add("-VersionFile");
            updater.ArgumentList.Add(versionFile);
            updater.ArgumentList.Add("-Version");
            updater.ArgumentList.Add(tag);

            Process.Start(updater);
            SetStatus("UPDATE READY  •  RESTARTING LAUNCHER...");
            Application.Exit();
        }
        catch (Exception ex)
        {
            SetStatus("AUTO-UPDATE UNAVAILABLE  •  STARTING CURRENT VERSION");
            // Keep the existing launcher usable if GitHub is unavailable or an update cannot be applied.
            Debug.WriteLine("Reason PVM launcher update check failed: " + ex);
        }
    }

    private void BuildInterface()
    {
        var sidebar = new Panel { Dock = DockStyle.Left, Width = 218, BackColor = Color.FromArgb(14, 21, 34), Padding = new Padding(20, 24, 18, 20) };
        var brand = new Panel { Dock = DockStyle.Top, Height = 94 };
        var mark = new Panel { Left = 0, Top = 2, Width = 44, Height = 44, BackColor = Color.FromArgb(47, 28, 72) };
        mark.Paint += (_, e) =>
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            using var pen = new Pen(AccentColor, 2.5f);
            e.Graphics.DrawEllipse(pen, 5, 5, 33, 33);
            using var font = new Font("Segoe UI Black", 17, FontStyle.Bold);
            TextRenderer.DrawText(e.Graphics, "🐼", new Font("Segoe UI Emoji", 20), new Rectangle(0, 4, 44, 38), AccentColor,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
        };
        brand.Controls.Add(mark);
        brand.Controls.Add(new Label { Text = "PANDA", Left = 55, Top = 3, AutoSize = true, Font = new Font("Segoe UI Black", 15, FontStyle.Bold), ForeColor = Color.White });
        brand.Controls.Add(new Label { Text = "S C R I P T S   •   GAME HUB", Left = 57, Top = 29, AutoSize = true, Font = new Font("Segoe UI", 7.5f, FontStyle.Bold), ForeColor = MutedColor });
        sidebar.Controls.Add(brand);

        var navCaption = new Label { Text = "WORKSPACE", Dock = DockStyle.Top, Height = 30, ForeColor = Color.FromArgb(104, 120, 145), Font = new Font("Segoe UI", 8, FontStyle.Bold), TextAlign = ContentAlignment.MiddleLeft };
        sidebar.Controls.Add(navCaption);
        var nav = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 116, FlowDirection = FlowDirection.TopDown, WrapContents = false, BackColor = Color.Transparent };
        nav.Controls.Add(NavButton("⌂   Overview", true));
        nav.Controls.Add(NavButton("▦   My clients", false));
        nav.Controls.Add(NavButton("⚙   Settings", false));
        sidebar.Controls.Add(nav);

        var sidebarBottom = new Panel { Dock = DockStyle.Bottom, Height = 78 };
        sidebarBottom.Controls.Add(new Label { Text = "PANDA SCRIPTS", Left = 0, Top = 2, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 9, FontStyle.Bold) });
        sidebarBottom.Controls.Add(new Label { Text = "Built for your next adventure.", Left = 0, Top = 25, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 8) });
        sidebar.Controls.Add(sidebarBottom);

        var main = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, Padding = new Padding(30, 24, 30, 24), AutoScroll = true };
        var topBar = new Panel { Dock = DockStyle.Top, Height = 58 };
        topBar.Controls.Add(new Label { Text = "GAME HUB", Left = 0, Top = 0, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 9, FontStyle.Bold) });
        topBar.Controls.Add(new Label { Text = "Your games. Your setup. One place.", Left = 0, Top = 22, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 13, FontStyle.Bold) });
        var onlineDot = new Panel { Width = 8, Height = 8, BackColor = AccentColor, Left = 0, Top = 5 };
        var topStatus = new Label { Text = "LAUNCHER READY", AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 8, FontStyle.Bold), Left = 14, Top = 0 };
        var statusWrap = new Panel { Dock = DockStyle.Right, Width = 135 };
        statusWrap.Controls.Add(onlineDot);
        statusWrap.Controls.Add(topStatus);
        topBar.Controls.Add(statusWrap);

        var content = new FlowLayoutPanel
        {
            Dock = DockStyle.Fill,
            FlowDirection = FlowDirection.TopDown,
            WrapContents = false,
            AutoScroll = true,
            BackColor = BackgroundColor,
            Padding = new Padding(0, 8, 0, 12)
        };

        var hero = new GradientPanel
        {
            Width = 780,
            Height = 250,
            Margin = new Padding(0, 0, 0, 25),
            Padding = new Padding(28),
            Radius = 18
        };
        hero.Controls.Add(new Label { Text = "FEATURED CLIENT", Left = 28, Top = 25, AutoSize = true, ForeColor = AccentColor, Font = new Font("Segoe UI", 8, FontStyle.Bold) });
        hero.Controls.Add(new Label { Text = "ReasonPS", Left = 27, Top = 58, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Black", 27, FontStyle.Bold) });
        hero.Controls.Add(new Label { Text = "Your current RuneScape private server setup.", Left = 30, Top = 105, AutoSize = true, ForeColor = Color.FromArgb(190, 202, 218), Font = new Font("Segoe UI", 10) });
        hero.Controls.Add(new Label { Text = "PLUGIN UPDATES  •  CLIENT LAUNCH", Left = 30, Top = 143, AutoSize = true, ForeColor = Color.FromArgb(139, 160, 179), Font = new Font("Segoe UI", 8, FontStyle.Bold) });
        updateLaunchButton.Left = 28;
        updateLaunchButton.Top = 184;
        launchButton.Left = 216;
        launchButton.Top = 184;
        hero.Controls.Add(updateLaunchButton);
        hero.Controls.Add(launchButton);

        var emblem = new Panel { Width = 150, Height = 150, Left = 565, Top = 48, BackColor = Color.FromArgb(43, 25, 68), Anchor = AnchorStyles.Top | AnchorStyles.Right };
        emblem.Paint += (_, e) =>
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            using var pen = new Pen(Color.FromArgb(80, AccentColor), 2);
            e.Graphics.DrawEllipse(pen, 10, 10, 130, 130);
            using var inner = new Pen(AccentColor, 3);
            e.Graphics.DrawEllipse(inner, 25, 25, 100, 100);
            using var font = new Font("Segoe UI Black", 54, FontStyle.Bold);
            TextRenderer.DrawText(e.Graphics, "🐼", new Font("Segoe UI Emoji", 58), new Rectangle(0, 28, 150, 95), Color.White,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
        };
        hero.Controls.Add(emblem);

        var clientsTitle = new Panel { Width = 780, Height = 38, Margin = new Padding(0, 0, 0, 8) };
        clientsTitle.Controls.Add(new Label { Text = "YOUR CLIENTS", Left = 0, Top = 0, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold) });
        clientsTitle.Controls.Add(new Label { Text = "1 CONFIGURED", Left = 650, Top = 3, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 8, FontStyle.Bold) });

        var clientCard = new Panel { Width = 780, Height = 96, BackColor = SurfaceColor, Margin = new Padding(0, 0, 0, 22), Padding = new Padding(16) };
        var clientLogo = new Panel { Left = 16, Top = 16, Width = 62, Height = 62, BackColor = Color.FromArgb(47, 28, 72) };
        clientLogo.Paint += (_, e) =>
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            using var font = new Font("Segoe UI Black", 27, FontStyle.Bold);
            TextRenderer.DrawText(e.Graphics, "🐼", new Font("Segoe UI Emoji", 34), new Rectangle(0, 2, 62, 58), Color.White,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter);
        };
        clientCard.Controls.Add(clientLogo);
        clientCard.Controls.Add(new Label { Text = "ReasonPS", Left = 94, Top = 22, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold) });
        clientCard.Controls.Add(new Label { Text = "Default client  •  Local installation detected", Left = 94, Top = 48, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 8.5f) });
        var active = new Label { Text = "READY", Left = 680, Top = 35, AutoSize = true, ForeColor = AccentColor, Font = new Font("Segoe UI", 8, FontStyle.Bold) };
        clientCard.Controls.Add(active);

        var toolsTitle = new Label { Text = "QUICK ACCESS", AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold), Margin = new Padding(0, 0, 0, 12) };
        var tools = new FlowLayoutPanel { Width = 780, Height = 88, FlowDirection = FlowDirection.LeftToRight, WrapContents = false, BackColor = BackgroundColor };
        var folderButton = MakeButton("OPEN PLUGIN FOLDER", Color.FromArgb(29, 42, 61), Color.White, 190, 44);
        folderButton.Click += (_, _) => OpenPluginFolder();
        var clientFolderButton = MakeButton("OPEN CLIENT FOLDER", Color.FromArgb(29, 42, 61), Color.White, 190, 44);
        clientFolderButton.Click += (_, _) => OpenClientFolder();
        tools.Controls.Add(folderButton);
        tools.Controls.Add(clientFolderButton);

        var statusPanel = new Panel { Width = 780, Height = 44, BackColor = Color.FromArgb(15, 26, 39), Margin = new Padding(0, 4, 0, 0) };
        statusLabel.Left = 14;
        statusLabel.Top = 0;
        statusLabel.Width = 720;
        statusLabel.Height = 44;
        statusPanel.Controls.Add(statusLabel);
        progress.Left = 570;
        progress.Top = 19;
        statusPanel.Controls.Add(progress);

        content.Controls.Add(hero);
        content.Controls.Add(clientsTitle);
        content.Controls.Add(clientCard);
        content.Controls.Add(toolsTitle);
        content.Controls.Add(tools);
        content.Controls.Add(statusPanel);

        main.Controls.Add(content);
        main.Controls.Add(topBar);
        Controls.Add(main);
        Controls.Add(sidebar);

        main.Resize += (_, _) =>
        {
            var width = Math.Max(650, main.ClientSize.Width - 60);
            hero.Width = width;
            clientsTitle.Width = width;
            clientCard.Width = width;
            tools.Width = width;
            statusPanel.Width = width;
            emblem.Left = Math.Max(450, hero.ClientSize.Width - 185);
            active.Left = Math.Max(560, clientCard.ClientSize.Width - 82);
        };
    }

    private static Button NavButton(string text, bool selected)
    {
        var button = new Button
        {
            Text = text,
            Width = 176,
            Height = 38,
            FlatStyle = FlatStyle.Flat,
            TextAlign = ContentAlignment.MiddleLeft,
            Padding = new Padding(10, 0, 0, 0),
            BackColor = selected ? Color.FromArgb(47, 28, 72) : Color.Transparent,
            ForeColor = selected ? AccentColor : MutedColor,
            Font = new Font("Segoe UI Semibold", 9, FontStyle.Bold),
            Margin = new Padding(0, 2, 0, 4),
            Cursor = Cursors.Hand
        };
        button.FlatAppearance.BorderSize = 0;
        return button;
    }

    private static Button MakeButton(string text, Color back, Color fore, int width, int height)
    {
        var button = new Button
        {
            Text = text,
            Width = width,
            Height = height,
            BackColor = back,
            ForeColor = fore,
            FlatStyle = FlatStyle.Flat,
            Font = new Font("Segoe UI", 8.5f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        button.FlatAppearance.BorderSize = 0;
        button.FlatAppearance.MouseOverBackColor = ControlPaint.Light(back, 0.12f);
        return button;
    }

    private async Task UpdateAndLaunchAsync()
    {
        SetBusy(true, "CHECKING FOR PLUGIN UPDATES...");
        try
        {
            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("ReasonPVM-Launcher/2.0");
            using var releaseResponse = await http.GetAsync(LatestReleaseApi);
            releaseResponse.EnsureSuccessStatusCode();
            await using var releaseStream = await releaseResponse.Content.ReadAsStreamAsync();
            using var release = await JsonDocument.ParseAsync(releaseStream);

            var releaseTag = release.RootElement.GetProperty("tag_name").GetString()
                ?? throw new InvalidOperationException("The latest release tag is missing.");
            var appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
            var pluginVersionFile = Path.Combine(appData, "plugin-release.txt");
            var installedPluginTag = File.Exists(pluginVersionFile) ? File.ReadAllText(pluginVersionFile).Trim() : "";
            var assets = release.RootElement.GetProperty("assets");
            JsonElement asset = default;
            foreach (var candidate in assets.EnumerateArray())
            {
                var name = candidate.GetProperty("name").GetString() ?? "";
                if (name.EndsWith(".jar", StringComparison.OrdinalIgnoreCase) &&
                    name.StartsWith("Argentavis-", StringComparison.OrdinalIgnoreCase))
                {
                    asset = candidate;
                    break;
                }
            }

            if (asset.ValueKind == JsonValueKind.Undefined)
                throw new InvalidOperationException("The latest release did not contain an Argentavis plugin JAR.");

            var assetName = asset.GetProperty("name").GetString()!;
            var downloadUrl = asset.GetProperty("browser_download_url").GetString()!;
            var releaseName = release.RootElement.TryGetProperty("name", out var rn) ? rn.GetString() : "latest release";
            var targetFile = Path.Combine(pluginDirectory, assetName);
            var hasInstalledRelease = string.Equals(installedPluginTag, releaseTag, StringComparison.OrdinalIgnoreCase)
                && File.Exists(targetFile);

            if (hasInstalledRelease)
            {
                SetStatus("PLUGIN UP TO DATE  •  STARTING REASONPS...");
                LaunchClient();
                return;
            }

            var answer = MessageBox.Show(this,
                $"A Reason PVM plugin update is available.\\n\\nVersion: {releaseTag}\\nFile: {assetName}\\n\\nWould you like to download and install it now?",
                "Reason PVM Update Available", MessageBoxButtons.YesNo, MessageBoxIcon.Information);

            if (answer != DialogResult.Yes)
            {
                SetStatus("PLUGIN UPDATE AVAILABLE  •  NOT INSTALLED");
                return;
            }

            SetStatus($"DOWNLOADING {assetName.ToUpperInvariant()}  •  {releaseName?.ToUpperInvariant()}");
            Directory.CreateDirectory(pluginDirectory);
            Directory.CreateDirectory(appData);
            var tempFile = Path.Combine(pluginDirectory, assetName + ".download");

            using var downloadResponse = await http.GetAsync(downloadUrl, HttpCompletionOption.ResponseHeadersRead);
            downloadResponse.EnsureSuccessStatusCode();
            await using (var output = File.Create(tempFile))
            await using (var input = await downloadResponse.Content.ReadAsStreamAsync())
                await input.CopyToAsync(output);

            foreach (var oldFile in Directory.EnumerateFiles(pluginDirectory, "Argentavis-*.jar"))
            {
                if (!string.Equals(oldFile, targetFile, StringComparison.OrdinalIgnoreCase))
                    File.Delete(oldFile);
            }

            File.Move(tempFile, targetFile, overwrite: true);
            await File.WriteAllTextAsync(pluginVersionFile, releaseTag);
            MessageBox.Show(this,
                $"Reason PVM plugin updated successfully to {releaseTag}.",
                "Plugin Update Complete", MessageBoxButtons.OK, MessageBoxIcon.Information);
            SetStatus("PLUGIN UPDATED  •  STARTING REASONPS...");
            LaunchClient();
        }
        catch (Exception ex)
        {
            SetStatus("UPDATE FAILED  •  CHECK THE CLIENT IS CLOSED");
            MessageBox.Show(this,
                "Could not update or launch Reason PVM. Make sure the client is closed before updating, then try again.\n\n" + ex.Message,
                "Reason PVM Launcher", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        finally
        {
            SetBusy(false, statusLabel.Text);
        }
    }

    private void LaunchClient()
    {
        if (!File.Exists(javaPath))
        {
            MessageBox.Show(this, $"Java runtime was not found:\n{javaPath}", "Reason PVM Launcher",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            SetStatus("JAVA RUNTIME NOT FOUND");
            return;
        }

        if (!File.Exists(clientJarPath))
        {
            MessageBox.Show(this, $"Reason client JAR was not found:\n{clientJarPath}", "Reason PVM Launcher",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            SetStatus("CLIENT FILE NOT FOUND");
            return;
        }

        try
        {
            var startInfo = new ProcessStartInfo
            {
                FileName = javaPath,
                WorkingDirectory = Path.GetDirectoryName(clientJarPath)!,
                UseShellExecute = false,
                CreateNoWindow = true
            };
            startInfo.ArgumentList.Add("-jar");
            startInfo.ArgumentList.Add(clientJarPath);
            Process.Start(startInfo);
            SetStatus("REASONPS CLIENT LAUNCHED");
        }
        catch (Exception ex)
        {
            SetStatus("CLIENT LAUNCH FAILED");
            MessageBox.Show(this, ex.Message, "Reason PVM Launcher", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private void OpenPluginFolder()
    {
        Directory.CreateDirectory(pluginDirectory);
        Process.Start(new ProcessStartInfo { FileName = pluginDirectory, UseShellExecute = true });
    }

    private void OpenClientFolder()
    {
        var folder = Path.GetDirectoryName(clientJarPath)!;
        if (!Directory.Exists(folder))
        {
            MessageBox.Show(this, $"Client folder was not found:\n{folder}", "Reason PVM Launcher",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return;
        }
        Process.Start(new ProcessStartInfo { FileName = folder, UseShellExecute = true });
    }

    private void SetBusy(bool busy, string message)
    {
        updateLaunchButton.Enabled = !busy;
        launchButton.Enabled = !busy;
        progress.Visible = busy;
        SetStatus(message);
    }

    private void SetStatus(string message) => statusLabel.Text = message;
}

internal sealed class GradientPanel : Panel
{
    public int Radius { get; set; } = 16;

    public GradientPanel()
    {
        DoubleBuffered = true;
        ResizeRedraw = true;
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        using var brush = new LinearGradientBrush(ClientRectangle,
            Color.FromArgb(45, 25, 69), Color.FromArgb(24, 22, 43), 12f);
        e.Graphics.FillRectangle(brush, ClientRectangle);
        using var glow = new SolidBrush(Color.FromArgb(28, 95, 220, 174));
        e.Graphics.FillEllipse(glow, Width - 260, -95, 320, 320);
        using var pen = new Pen(Color.FromArgb(55, 95, 220, 174), 1);
        e.Graphics.DrawRectangle(pen, 0, 0, Width - 1, Height - 1);
    }
}
