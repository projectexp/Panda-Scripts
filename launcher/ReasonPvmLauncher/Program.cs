using System.Diagnostics;
using System.Net.Http;
using System.Text.Json;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;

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
    private const string CommitsApi = "https://api.github.com/repos/projectexp/Panda-Scripts/commits?sha=panda-scripts-testing&per_page=20";
    private static readonly Color BackgroundColor = Color.FromArgb(30, 34, 38);
    private static readonly Color SurfaceColor = Color.FromArgb(39, 43, 47);
    private static readonly Color MutedColor = Color.FromArgb(164, 170, 176);
    private static readonly Color AccentColor = Color.FromArgb(112, 120, 128);

    private readonly string reasonHome = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".reason");
    private readonly string javaPath;
    private readonly string clientJarPath;
    private readonly string pluginDirectory;
    private readonly string lockedPluginDirectory = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "ReasonPVM", "LockedPlugins");
    private bool premiumLicenceAuthorised;
    private int? reasonPsClientProcessId;
    private const string EventViewerAccessCode = "REASONPVM-7264";
    private bool eventViewerUnlocked;
    private readonly Label statusLabel = new()
    {
        AutoSize = false,
        Text = "",
        ForeColor = AccentColor,
        Font = new Font("Segoe UI Semibold", 9, FontStyle.Bold),
        TextAlign = ContentAlignment.MiddleLeft
    };
    private readonly Button updateLaunchButton;
    private readonly Button launchButton;
    private string selectedClient = "Reason";
    private readonly string launcherSettingsPath = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PandaScripts", "settings.json");
    private bool showClientUpdateStatus = true;
    private Label? clientUpdateStatusLabel;
    private PictureBox? selectedClientFooterIcon;
    private CheckBox? clientUpdateToggle;

    private string? lastPromptedLauncherTag;
    private bool checkingLauncherUpdate;
    private readonly System.Windows.Forms.Timer launcherUpdateTimer = new() { Interval = 300000 };
    private readonly System.Windows.Forms.Timer whatsNewRefreshTimer = new() { Interval = 300000 };
    private bool loadingWhatsNew;
    private TextBox? updateNotesTextBox;
    private Label? selectedClientLabel;
    private PictureBox? livePreviewPicture;
    private Label? previewStatusLabel;
    private sealed record ReplayFrame(string File, long ElapsedMs, long Tick);
    private readonly List<ReplayFrame> replayFrames = new();
    private readonly Dictionary<long, List<string>> replayTickDetails = new();
    private string? activeReplayFolder;
    private int replayFrameIndex;
    private ListBox? replaySessionsList;
    private PictureBox? replayPicture;
    private TrackBar? replayTrackBar;
    private Label? replayInfoLabel;
    private TextBox? replayEventsBox;
    private System.Windows.Forms.Timer? replayTimer;
    private Panel? brandMark;
    private PictureBox? sidebarBrandLogo;
    private readonly Dictionary<string, PictureBox> clientIconPictures = new();
    private readonly Dictionary<string, Panel> clientCards = new();
    private readonly ModernProgressBar progress = new() { Minimum = 0, Maximum = 100, Value = 0, Visible = false, Width = 650, Height = 8 };
    private readonly Label progressPercentLabel = new()
    {
        Text = "0%", AutoSize = false, Width = 48, Height = 20,
        ForeColor = MutedColor, Font = new Font("Segoe UI", 8, FontStyle.Bold),
        TextAlign = ContentAlignment.MiddleRight, Visible = false
    };

    public LauncherForm()
    {
        Text = "Panda Scripts";
        MinimumSize = new Size(980, 680);
        Size = new Size(1160, 780);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = BackgroundColor;
        ForeColor = Color.White;
        Font = new Font("Segoe UI", 10);
        FormBorderStyle = FormBorderStyle.Sizable;
        DoubleBuffered = true;
        Opacity = 0.97;

        javaPath = Path.Combine(reasonHome, "jre", "bin", "javaw.exe");
        clientJarPath = Path.Combine(reasonHome, "repository2", "client.jar");
        pluginDirectory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".reason-local", ".runelite", "sideloaded-plugins");
        Icon = CreatePandaIcon();

        updateLaunchButton = MakeButton("INSTALL PLUGINS", AccentColor, Color.FromArgb(30, 34, 38), 176, 46);
        launchButton = MakeButton("PLAY", Color.FromArgb(65, 70, 75), Color.White, 150, 46);
        updateLaunchButton.Click += async (_, _) => await HandlePluginButtonClickAsync();
        launchButton.Click += async (_, _) => await LaunchSelectedClientAsync();

        BuildInterface();
        RefreshPluginButtonState();
        launcherUpdateTimer.Tick += async (_, _) => await CheckForLauncherUpdateAsync();
        Shown += async (_, _) =>
        {
            // The launcher remains usable without a premium licence. Only managed premium
            // plugin JARs are quarantined when authorisation is missing or invalid.
            premiumLicenceAuthorised = await LicenceManager.EnsureAuthorisedAsync(this);
            ApplyPremiumPluginAccess();
            ApplyRuneLiteTitleBar();
            await LoadBrandArtworkAsync();
            await LoadReasonLogoAsync();
            await LoadClientIconsAsync();
            await CheckForLauncherUpdateAsync();
            launcherUpdateTimer.Start();
            await LoadUpdateNotesIntoPageAsync();
            whatsNewRefreshTimer.Tick += async (_, _) => await LoadUpdateNotesIntoPageAsync();
            whatsNewRefreshTimer.Start();
            if (premiumLicenceAuthorised)
                await AutoUpdatePluginsAsync();
            RefreshPluginButtonState();
        };
        FormClosed += (_, _) => { launcherUpdateTimer.Stop(); whatsNewRefreshTimer.Stop(); };
    }

    private async Task CheckForLauncherUpdateAsync()
    {
        if (checkingLauncherUpdate || IsDisposed) return;
        checkingLauncherUpdate = true;
        try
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
                lastPromptedLauncherTag = null;
                clientUpdateAvailable = false;
                UpdateClientFooter();
                SetStatus("LAUNCHER UP TO DATE  •  READY TO PLAY");
                return;
            }
            clientUpdateAvailable = true;
            UpdateClientFooter();
            if (string.Equals(lastPromptedLauncherTag, tag, StringComparison.OrdinalIgnoreCase))
            {
                SetStatus("LAUNCHER UPDATE AVAILABLE  •  PLEASE RESTART WHEN CONVENIENT");
                return;
            }

            JsonElement launcherAsset = default;
            foreach (var asset in release.RootElement.GetProperty("assets").EnumerateArray())
            {
                if (string.Equals(asset.GetProperty("name").GetString(), "PandaLauncher.exe", StringComparison.OrdinalIgnoreCase))
                {
                    launcherAsset = asset;
                    break;
                }
            }

            if (launcherAsset.ValueKind == JsonValueKind.Undefined)
                throw new InvalidOperationException("The latest release does not contain the launcher EXE.");

            lastPromptedLauncherTag = tag;
            SetStatus("LAUNCHER UPDATE AVAILABLE  •  INSTALLING...");

            SetBusy(true, "DOWNLOADING LAUNCHER UPDATE...");
            Directory.CreateDirectory(appData);
            var downloadedExe = Path.Combine(appData, "PandaLauncher.update.exe");
            var downloadUrl = launcherAsset.GetProperty("browser_download_url").GetString()
                ?? throw new InvalidOperationException("The launcher download URL is missing.");

            using (var download = await http.GetAsync(downloadUrl, HttpCompletionOption.ResponseHeadersRead))
            {
                download.EnsureSuccessStatusCode();
                var total = download.Content.Headers.ContentLength
                    ?? (launcherAsset.TryGetProperty("size", out var assetSize) ? assetSize.GetInt64() : 0);
                long received = 0;
                await using var output = File.Create(downloadedExe);
                await using var input = await download.Content.ReadAsStreamAsync();
                var buffer = new byte[1024 * 256];
                int read;
                while ((read = await input.ReadAsync(buffer)) > 0)
                {
                    await output.WriteAsync(buffer.AsMemory(0, read));
                    received += read;
                    if (total > 0) SetProgress((int)Math.Clamp(received * 100.0 / total, 0, 99));
                }
                SetProgress(100);
            }

            var targetExe = Environment.ProcessPath
                ?? throw new InvalidOperationException("Could not determine the current launcher path.");
            var updaterScript = Path.Combine(appData, "update-launcher.ps1");
            await File.WriteAllTextAsync(updaterScript, """
param([int]$WaitPid, [string]$Downloaded, [string]$Target, [string]$VersionFile, [string]$Version)
while (Get-Process -Id $WaitPid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 400 }
$NewTarget = Join-Path (Split-Path -Parent $Target) 'PandaLauncher.exe'
Copy-Item -LiteralPath $Downloaded -Destination $NewTarget -Force
Set-Content -LiteralPath $VersionFile -Value $Version
Start-Process -FilePath $NewTarget
if ($Target -ne $NewTarget) { Remove-Item -LiteralPath $Target -Force -ErrorAction SilentlyContinue }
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
            SetBusy(false, "LAUNCHER UPDATE FAILED  •  CURRENT VERSION KEPT");
            // Keep the existing launcher usable and show the actual failure instead of silently swallowing it.
            Debug.WriteLine("Panda Scripts launcher update failed: " + ex);
            if (!IsDisposed)
                MessageBox.Show(this, "The launcher update could not be completed. Your current launcher is still available.\n\n" + ex.Message,
                    "Panda Scripts update", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        }
        finally
        {
            checkingLauncherUpdate = false;
        }
    }

    private void BuildInterface()
    {
        var sidebar = new Panel { Dock = DockStyle.Left, Width = 220, BackColor = BackgroundColor, Padding = new Padding(18, 18, 16, 12) };
        var brand = new Panel { Dock = DockStyle.Top, Height = 110, BackColor = Color.Transparent };
        // Use the single complete Panda Scripts artwork. The previous mascot + text + artwork stack duplicated the panda and clipped the wordmark in the narrow sidebar.
        sidebarBrandLogo = new PictureBox { Left = 0, Top = 0, Width = 188, Height = 88, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.Transparent };
        brand.Controls.Add(sidebarBrandLogo);
        sidebar.Controls.Add(brand);

        var nav = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 250, FlowDirection = FlowDirection.TopDown, WrapContents = false, BackColor = Color.Transparent };
        var overviewNav = NavButton("⌂   Home", true);
        var clientsNav = NavButton("🎮   My Clients", false);
        var updatesNav = NavButton("🤖   What's New", false);
        var replayNav = NavButton("▶   Event Viewer", false);
        var settingsNav = NavButton("⚙   Settings", false);
        nav.Controls.Add(overviewNav); nav.Controls.Add(clientsNav); nav.Controls.Add(updatesNav); nav.Controls.Add(settingsNav);
        sidebar.Controls.Add(nav);

        var main = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, Padding = new Padding(36, 26, 36, 18) };
        var header = new Panel { Dock = DockStyle.Top, Height = 48 };
        var pageHost = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor };
        var footer = new Panel { Dock = DockStyle.Bottom, Height = 70, BackColor = Color.Transparent };
        selectedClientFooterIcon = new PictureBox { Left = 0, Top = 5, Width = 24, Height = 24, SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.Transparent };
        clientUpdateStatusLabel = new Label { Left = 34, Top = 5, Width = 520, Height = 24, ForeColor = MutedColor, Font = new Font("Segoe UI Semibold", 9, FontStyle.Bold), Text = "Reason Client selected", TextAlign = ContentAlignment.MiddleLeft };
        statusLabel.Left = 560; statusLabel.Top = 5; statusLabel.Width = 420; statusLabel.Height = 24;
        progress.Left = 0; progress.Top = 38; progress.Width = 650;
        progressPercentLabel.Left = 660; progressPercentLabel.Top = 31;
        footer.Controls.Add(selectedClientFooterIcon); footer.Controls.Add(clientUpdateStatusLabel);
        footer.Controls.Add(statusLabel); footer.Controls.Add(progress); footer.Controls.Add(progressPercentLabel);

        var overviewPage = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, AutoScroll = true };
        var hero = new GradientPanel { Left = 0, Top = 8, Width = 780, Height = 240, Padding = new Padding(30), Radius = 18, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
        hero.Controls.Add(new Label { Text = "SELECTED CLIENT", Left = 30, Top = 28, AutoSize = true, ForeColor = AccentColor, Font = new Font("Segoe UI", 8, FontStyle.Bold), BackColor = Color.Transparent });
        selectedClientLabel = new Label { Text = (selectedClient == "Reason" ? "Reason" : selectedClient), Left = 29, Top = 68, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI", 25, FontStyle.Regular), BackColor = Color.Transparent };
        hero.Controls.Add(selectedClientLabel);
        hero.Controls.Add(new Label { Text = "Manage your plugins or launch the selected client.", Left = 32, Top = 116, AutoSize = true, ForeColor = Color.FromArgb(190, 195, 200), Font = new Font("Segoe UI", 9.5f), BackColor = Color.Transparent });
        updateLaunchButton.Left = 30; updateLaunchButton.Top = 170;
        launchButton.Left = 224; launchButton.Top = 170;
        hero.Controls.Add(updateLaunchButton); hero.Controls.Add(launchButton);
        var emblem = CreateReasonLogo(150, 150);
        emblem.Left = 570; emblem.Top = 42; emblem.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        hero.Controls.Add(emblem);
        overviewPage.Controls.Add(hero);
        overviewPage.Controls.Add(new Label { Text = "FEATURES", Left = 2, Top = 270, Width = 760, Height = 28, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 12, FontStyle.Bold) });
        overviewPage.Controls.Add(new Label { Text = "Included with the launcher", Left = 2, Top = 298, Width = 760, Height = 24, ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        var featureGrid = new FlowLayoutPanel { Left = 0, Top = 332, Width = 780, Height = 190, FlowDirection = FlowDirection.LeftToRight, WrapContents = true, AutoScroll = false, BackColor = BackgroundColor, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right, Padding = new Padding(0, 2, 0, 2) };
        var featureTiles = new[]
        {
            ("PVM PLUGINS", "Helper and automation options for supported bosses.", "AVAILABLE"),            ("LIVE DEBUGGING", "Record and review client activity.", "AVAILABLE"),
            ("[P] SKILLING", "Coming soon", "COMING SOON"),
            ("[P] ONE CLICK", "Coming soon", "COMING SOON")
        };
        foreach (var feature in featureTiles)
        {
            var tile = new Panel { Width = 184, Height = 154, Margin = new Padding(0, 0, 12, 12), BackColor = SurfaceColor, Padding = new Padding(12) };
            tile.Controls.Add(new Label { Text = "◆", Left = 12, Top = 10, Width = 24, Height = 28, ForeColor = AccentColor, Font = new Font("Segoe UI Symbol", 13, FontStyle.Bold) });
            tile.Controls.Add(new Label { Text = feature.Item1, Left = 12, Top = 42, Width = 158, Height = 24, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 8.5f, FontStyle.Bold) });
            tile.Controls.Add(new Label { Text = feature.Item2, Left = 12, Top = 68, Width = 158, Height = 48, ForeColor = MutedColor, Font = new Font("Segoe UI", 8) });
            tile.Controls.Add(new Label { Text = feature.Item3, Left = 12, Top = 126, Width = 158, Height = 18, ForeColor = AccentColor, Font = new Font("Segoe UI", 7.5f, FontStyle.Bold) });
            featureGrid.Controls.Add(tile);
        }
        overviewPage.Controls.Add(featureGrid);

        var clientsPage = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, AutoScroll = true, Visible = false };
        clientsPage.Controls.Add(new Label { Text = "CLIENT LIBRARY", Left = 0, Top = 8, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 15, FontStyle.Bold) });
        clientsPage.Controls.Add(new Label { Text = "Choose a client. Its official page and download details are shown here.", Left = 0, Top = 40, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        var previewPanel = new Panel { Left = 0, Top = 48, Width = 780, Height = 170, BackColor = SurfaceColor, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right, Padding = new Padding(12) };
        livePreviewPicture = new PictureBox { Left = 12, Top = 12, Width = 260, Height = 146, BackColor = Color.FromArgb(30, 34, 38), SizeMode = PictureBoxSizeMode.Zoom };
        previewStatusLabel = new Label { Left = 286, Top = 18, Width = 440, Height = 28, Text = "Client View Feed", ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold) };
        previewPanel.Controls.Add(livePreviewPicture); previewPanel.Controls.Add(previewStatusLabel);
        previewPanel.Controls.Add(new Label { Left = 286, Top = 52, Width = 440, Height = 70, Text = "Live view of game window, Keep it open for cleanest view", ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        clientsPage.Controls.Add(previewPanel);
        var clientGrid = new FlowLayoutPanel { Left = 0, Top = 238, Width = 780, Height = 500, FlowDirection = FlowDirection.LeftToRight, WrapContents = true, AutoScroll = false, BackColor = BackgroundColor, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right, Padding = new Padding(0, 2, 0, 2) };
        var clientDefinitions = new[]
        {
            ("Reason", "reasonps.com", "https://reasonps.com/", "Your configured client"),
            ("Ferox", "ferox.is", "https://ferox.is/download", "Official Windows downloads"),
            ("Near Reality", "play.near-reality.com", "https://play.near-reality.com/", "Official launcher downloads"),
            ("Orion", "orion.ps", "https://orion.ps/", "Official website"),
            ("Roat Pkz", "roatpkz.com", "https://roatpkz.com/download/", "Official client downloads"),
            ("Amascut", "amascut.com", "https://amascut.com/play", "Official client downloads")
        };
        foreach (var client in clientDefinitions)
            clientGrid.Controls.Add(CreateClientCard(client.Item1, client.Item2, client.Item3, client.Item4));
        clientsPage.Controls.Add(clientGrid);

        var updatesPage = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, Visible = false };
        updatesPage.Controls.Add(new Label { Text = "WHAT'S NEW", Left = 0, Top = 8, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 15, FontStyle.Bold) });
        updatesPage.Controls.Add(new Label { Text = "Recent launcher and plugin changes.", Left = 0, Top = 40, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        var refreshNotes = MakeButton("REFRESH", Color.FromArgb(57, 62, 67), Color.White, 110, 34);
        refreshNotes.Left = 650; refreshNotes.Top = 6; refreshNotes.Anchor = AnchorStyles.Top | AnchorStyles.Right;
        updatesPage.Controls.Add(refreshNotes);
        updateNotesTextBox = new TextBox { Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, WordWrap = true, BorderStyle = BorderStyle.None, Left = 0, Top = 76, Width = 780, Height = 560, Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right, BackColor = SurfaceColor, ForeColor = Color.FromArgb(220, 226, 231), Font = new Font("Segoe UI", 9.5f), Text = "Select What's New to load the latest changes." };
        updatesPage.Controls.Add(updateNotesTextBox);
        refreshNotes.Click += async (_, _) => await LoadUpdateNotesIntoPageAsync();

        var replayPage = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, Visible = false };
        replayPage.Controls.Add(new Label { Text = "EVENT VIEWER", Left = 0, Top = 8, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 15, FontStyle.Bold) });
        replayPage.Controls.Add(new Label { Text = "Record a session with the [P] Timeline Recorder. Video overlays are controlled in the recorder settings.", Left = 0, Top = 40, AutoSize = true, ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        replaySessionsList = new ListBox { Left = 0, Top = 78, Width = 220, Height = 460, BackColor = SurfaceColor, ForeColor = Color.White, BorderStyle = BorderStyle.FixedSingle, Font = new Font("Segoe UI", 9), Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left, DrawMode = DrawMode.OwnerDrawFixed, ItemHeight = 34 };
        replaySessionsList.DrawItem += (_, e) =>
        {
            if (e.Index < 0) return;
            bool selected = (e.State & DrawItemState.Selected) == DrawItemState.Selected;
            using var background = new SolidBrush(selected ? Color.FromArgb(74, 61, 88) : SurfaceColor);
            e.Graphics.FillRectangle(background, e.Bounds);
            string label = replaySessionsList.Items[e.Index]?.ToString() ?? "";
            TextRenderer.DrawText(e.Graphics, label, replaySessionsList.Font,
                Rectangle.Inflate(e.Bounds, -10, 0), selected ? Color.White : Color.FromArgb(205, 210, 215),
                TextFormatFlags.Left | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
            if (selected)
            {
                using var accent = new SolidBrush(Color.FromArgb(151, 112, 190));
                e.Graphics.FillRectangle(accent, e.Bounds.Left, e.Bounds.Top + 5, 3, Math.Max(1, e.Bounds.Height - 10));
            }
        };
        replayPage.Controls.Add(replaySessionsList);
        ApplyDarkScrollbars(replaySessionsList);
        replayPicture = new PictureBox { Left = 236, Top = 78, Width = 540, Height = 340, BackColor = Color.FromArgb(30, 34, 38), BorderStyle = BorderStyle.FixedSingle, SizeMode = PictureBoxSizeMode.Zoom, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
        replayPage.Controls.Add(replayPicture);
        replayInfoLabel = new Label { Left = 236, Top = 426, Width = 540, Height = 24, Text = "Select a recording to begin.", ForeColor = MutedColor, Font = new Font("Segoe UI", 9), Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
        replayPage.Controls.Add(replayInfoLabel);
        replayTrackBar = new TrackBar { Left = 232, Top = 452, Width = 548, Height = 42, Minimum = 0, Maximum = 0, TickStyle = TickStyle.None, Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
        replayTrackBar.Scroll += (_, _) => { replayFrameIndex = replayTrackBar.Value; ShowReplayFrame(); };
        replayPage.Controls.Add(replayTrackBar);
        var replayPlay = MakeButton("PLAY", Color.FromArgb(57, 62, 67), Color.White, 90, 34);
        replayPlay.Left = 236; replayPlay.Top = 500;
        replayPlay.Click += (_, _) =>
        {
            if (replayFrames.Count == 0) return;
            if (replayTimer?.Enabled == true) { replayTimer.Stop(); replayPlay.Text = "PLAY"; }
            else { if (replayFrameIndex >= replayFrames.Count - 1) replayFrameIndex = 0; replayTimer ??= new System.Windows.Forms.Timer { Interval = 200 }; replayTimer.Tick -= ReplayTimerTick; replayTimer.Tick += ReplayTimerTick; replayTimer.Start(); replayPlay.Text = "PAUSE"; }
        };
        replayPage.Controls.Add(replayPlay);
        var openVideo = MakeButton("OPEN MP4 VIDEO", Color.FromArgb(57, 62, 67), Color.White, 160, 34);
        openVideo.Left = 336; openVideo.Top = 500;
        openVideo.Click += (_, _) =>
        {
            if (string.IsNullOrWhiteSpace(activeReplayFolder)) return;
            var videoPath = Path.Combine(activeReplayFolder, "recording.mp4");
            if (File.Exists(videoPath))
            {
                try { Process.Start(new ProcessStartInfo { FileName = videoPath, UseShellExecute = true }); }
                catch (Exception ex) { MessageBox.Show("Could not open the MP4 video: " + ex.Message, "Replay Viewer", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
            }
            else
            {
                MessageBox.Show("This recording has no MP4 export yet. Stop the recording first so the video can be generated.", "Replay Viewer", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
        };
        replayPage.Controls.Add(openVideo);
        var reloadSessions = MakeButton("REFRESH RECORDINGS", Color.FromArgb(57, 62, 67), Color.White, 170, 34);
        reloadSessions.Left = 0; reloadSessions.Top = 548; reloadSessions.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
        reloadSessions.Click += (_, _) => LoadReplaySessions();
        replayPage.Controls.Add(reloadSessions);
        replayEventsBox = new TextBox { Left = 236, Top = 542, Width = 540, Height = 100, Multiline = true, ReadOnly = true, ScrollBars = ScrollBars.Vertical, BorderStyle = BorderStyle.FixedSingle, BackColor = SurfaceColor, ForeColor = Color.FromArgb(220, 226, 231), Font = new Font("Consolas", 8.5f), Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right, Text = "Tick events will appear here." };
        replayPage.Controls.Add(replayEventsBox);
        ApplyDarkScrollbars(replayEventsBox);
        replaySessionsList.SelectedIndexChanged += (_, _) => { if (replaySessionsList.SelectedItem is ReplaySessionItem item) LoadReplaySession(item.Folder); };

        var settingsPage = new Panel { Dock = DockStyle.Fill, BackColor = BackgroundColor, Visible = false };
        settingsPage.Controls.Add(new Label { Text = "SETTINGS", Left = 0, Top = 8, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 15, FontStyle.Bold) });
        settingsPage.Controls.Add(new Label { Text = "Launcher information", Left = 0, Top = 48, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 10, FontStyle.Bold) });
        settingsPage.Controls.Add(new Label { Text = "The launcher checks for updates to its own plugins.\nInstall / Uninstall Plugins only affects the Panda Scripts plugin set; other sideloaded plugins are not changed.\n\nSee What's New for a list of recent changes.", Left = 0, Top = 78, Width = 760, Height = 112, ForeColor = MutedColor, Font = new Font("Segoe UI", 9.5f) });

        var openPluginsFolder = MakeButton("OPEN PLUGIN FOLDER", Color.FromArgb(57, 62, 67), Color.White, 190, 38);
        openPluginsFolder.Left = 0; openPluginsFolder.Top = 245;
        openPluginsFolder.Click += (_, _) => OpenLocalFolder(pluginDirectory);
        settingsPage.Controls.Add(openPluginsFolder);
        var openRecordingsFolder = MakeButton("OPEN RECORDINGS FOLDER", Color.FromArgb(57, 62, 67), Color.White, 210, 38);
        openRecordingsFolder.Left = 204; openRecordingsFolder.Top = 245;
        openRecordingsFolder.Click += (_, _) => OpenLocalFolder(Path.Combine(reasonHome, "panda-scripts", "recordings"));
        settingsPage.Controls.Add(openRecordingsFolder);

        settingsPage.Controls.Add(new Label { Text = "RESTRICTED EVENT VIEWER", Left = 0, Top = 310, AutoSize = true, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 10, FontStyle.Bold) });
        settingsPage.Controls.Add(new Label { Text = "Enable Dev Mode to unlock the Event Viewer for this launcher session.", Left = 0, Top = 340, Width = 760, Height = 34, ForeColor = MutedColor, Font = new Font("Segoe UI", 9) });
        clientUpdateToggle = new CheckBox { Text = "Show client updates in the bottom status bar", Left = 0, Top = 205, Width = 420, Height = 30, ForeColor = Color.White, Font = new Font("Segoe UI", 9.5f) };
        clientUpdateToggle.Checked = LoadClientUpdateSetting();
        clientUpdateToggle.CheckedChanged += (_, _) => { showClientUpdateStatus = clientUpdateToggle.Checked; SaveClientUpdateSetting(); UpdateClientFooter(); };
        settingsPage.Controls.Add(clientUpdateToggle);

        var devModeToggle = new CheckBox { Text = "Dev Mode", Left = 0, Top = 386, Width = 180, Height = 32, ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 10, FontStyle.Bold), AutoSize = false };
        settingsPage.Controls.Add(devModeToggle);
        var lockEventViewer = MakeButton("LOCK EVENT VIEWER", Color.FromArgb(57, 62, 67), Color.White, 170, 36);
        lockEventViewer.Left = 0; lockEventViewer.Top = 428; lockEventViewer.Visible = false;
        settingsPage.Controls.Add(lockEventViewer);

        devModeToggle.CheckedChanged += (_, _) =>
        {
            if (!devModeToggle.Checked || eventViewerUnlocked) return;
            var enteredKey = PromptForMasterKey();
            if (!string.Equals(enteredKey, EventViewerAccessCode, StringComparison.Ordinal))
            {
                devModeToggle.Checked = false;
                MessageBox.Show(this, "That master key is not correct.", "Dev Mode", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return;
            }
            eventViewerUnlocked = true;
            nav.Controls.Add(replayNav);
            replayNav.Visible = true;
            nav.Height = 300;
            lockEventViewer.Visible = true;
            SetStatus("DEV MODE ENABLED • EVENT VIEWER UNLOCKED");
            ShowPage(settingsPage);
        };
        lockEventViewer.Click += (_, _) =>
        {
            eventViewerUnlocked = false;
            nav.Controls.Remove(replayNav);
            replayNav.Visible = false;
            nav.Height = 250;
            lockEventViewer.Visible = false;
            devModeToggle.Checked = false;
            ShowPage(settingsPage);
            SetStatus("DEV MODE DISABLED • EVENT VIEWER LOCKED");
        };

        pageHost.Controls.Add(settingsPage); pageHost.Controls.Add(replayPage); pageHost.Controls.Add(updatesPage); pageHost.Controls.Add(clientsPage); pageHost.Controls.Add(overviewPage);
        void ShowPage(Panel page)
        {
            overviewPage.Visible = page == overviewPage;
            clientsPage.Visible = page == clientsPage;
            updatesPage.Visible = page == updatesPage;
            settingsPage.Visible = page == settingsPage;
            if (page == replayPage && !eventViewerUnlocked) page = settingsPage;
            replayPage.Visible = page == replayPage;
            page.BringToFront();
            foreach (var item in new[] { (overviewNav, overviewPage), (clientsNav, clientsPage), (updatesNav, updatesPage), (replayNav, replayPage), (settingsNav, settingsPage) })
            {
                item.Item1.BackColor = Color.Transparent;
                item.Item1.ForeColor = Color.White;
            }
            if (page == updatesPage)
                _ = LoadUpdateNotesIntoPageAsync();
            if (page == clientsPage) UpdateClientPreview();
            if (page == replayPage) LoadReplaySessions();
        }
        overviewNav.Click += (_, _) => ShowPage(overviewPage);
        clientsNav.Click += (_, _) => ShowPage(clientsPage);
        updatesNav.Click += (_, _) => ShowPage(updatesPage);
        settingsNav.Click += (_, _) => ShowPage(settingsPage);
        replayNav.Click += (_, _) => { if (eventViewerUnlocked) ShowPage(replayPage); };

        pageHost.Resize += (_, _) =>
        {
            var width = Math.Max(620, pageHost.ClientSize.Width);
            hero.Width = width;
            previewPanel.Width = width;
            clientGrid.Width = width;
            updateNotesTextBox.Width = width;
            updateNotesTextBox.Height = Math.Max(300, pageHost.ClientSize.Height - 90);
            emblem.Left = Math.Max(450, hero.ClientSize.Width - 210);
        };
        var previewTimer = new System.Windows.Forms.Timer { Interval = 1800 };
        previewTimer.Tick += (_, _) => { if (clientsPage.Visible && WindowState != FormWindowState.Minimized) UpdateClientPreview(); };
        previewTimer.Start();
        FormClosed += (_, _) => { previewTimer.Stop(); replayTimer?.Stop(); };

        main.Controls.Add(pageHost); main.Controls.Add(footer); main.Controls.Add(header);
        Controls.Add(main); Controls.Add(sidebar);
    }

    private static string? PromptForMasterKey()
    {
        using var prompt = new Form
        {
            Text = "Enable Dev Mode",
            Width = 360,
            Height = 155,
            FormBorderStyle = FormBorderStyle.FixedDialog,
            StartPosition = FormStartPosition.CenterParent,
            MaximizeBox = false,
            MinimizeBox = false
        };
        var label = new Label { Text = "Enter the master key:", Left = 14, Top = 14, Width = 310, Height = 22 };
        var input = new TextBox { Left = 14, Top = 42, Width = 310, UseSystemPasswordChar = true };
        var ok = new Button { Text = "Unlock", Left = 164, Top = 78, Width = 76, DialogResult = DialogResult.OK };
        var cancel = new Button { Text = "Cancel", Left = 248, Top = 78, Width = 76, DialogResult = DialogResult.Cancel };
        prompt.Controls.Add(label);
        prompt.Controls.Add(input);
        prompt.Controls.Add(ok);
        prompt.Controls.Add(cancel);
        prompt.AcceptButton = ok;
        prompt.CancelButton = cancel;
        return prompt.ShowDialog() == DialogResult.OK ? input.Text : null;
    }

    private static void OpenLocalFolder(string path)
    {
        try
        {
            Directory.CreateDirectory(path);
            Process.Start(new ProcessStartInfo { FileName = path, UseShellExecute = true });
        }
        catch (Exception ex)
        {
            MessageBox.Show("Could not open folder: " + ex.Message, "Panda Scripts", MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
    }

    private Icon CreatePandaIcon()
    {
        using var bitmap = new Bitmap(64, 64);
        using (var graphics = Graphics.FromImage(bitmap))
            DrawPanda(graphics, new Rectangle(0, 0, 64, 64));
        return Icon.FromHandle(bitmap.GetHicon());
    }

    private async Task LoadBrandAssetsAsync(Panel mark)
    {
        try
        {
            using var http = new HttpClient();
            var bytes = await http.GetByteArrayAsync("https://i.ibb.co/rfQvw0TJ/Neon-Hooded-Panda-Esports-Mascot.png");
            using var stream = new MemoryStream(bytes);
            using var decoded = Image.FromStream(stream);
            using var bitmap = new Bitmap(decoded);
            mark.BackgroundImage = new Bitmap(bitmap);
            Icon = Icon.FromHandle(bitmap.GetHicon());
        }
        catch (Exception ex) { Debug.WriteLine("Panda mascot load failed: " + ex.Message); }
    }

    private async Task LoadBrandArtworkAsync()
    {
        try
        {
            using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            var bytes = await http.GetByteArrayAsync("https://i.ibb.co/r2x2D0j4/Neon-Purple-Panda-Gaming-Logo.png");
            using var stream = new MemoryStream(bytes);
            using var decoded = Image.FromStream(stream);
            if (sidebarBrandLogo is not null) sidebarBrandLogo.Image = new Bitmap(decoded);
            using var iconHttp = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            var iconBytes = await iconHttp.GetByteArrayAsync("https://i.ibb.co/rfQvw0TJ/Neon-Hooded-Panda-Esports-Mascot.png");
            using var iconStream = new MemoryStream(iconBytes);
            using var iconImage = Image.FromStream(iconStream);
            using var iconBitmap = new Bitmap(iconImage, new Size(64, 64));
            Icon = Icon.FromHandle(iconBitmap.GetHicon());
        }
        catch (Exception ex) { Debug.WriteLine("Transparent Panda Scripts artwork load failed: " + ex.Message); }
    }

    private static Bitmap ToRuneLiteGrey(Image source)
    {
        var result = new Bitmap(source.Width, source.Height, System.Drawing.Imaging.PixelFormat.Format32bppArgb);
        using var graphics = Graphics.FromImage(result);
        var matrix = new ColorMatrix(new float[][]
        {            new float[] { 0.2126f, 0.2126f, 0.2126f, 0, 0 },
            new float[] { 0.7152f, 0.7152f, 0.7152f, 0, 0 },
            new float[] { 0.0722f, 0.0722f, 0.0722f, 0, 0 },
            new float[] { 0, 0, 0, 1, 0 },
            new float[] { 0, 0, 0, 0, 1 }
        });
        using var attributes = new ImageAttributes();
        attributes.SetColorMatrix(matrix);
        graphics.DrawImage(source, new Rectangle(0, 0, source.Width, source.Height), 0, 0, source.Width, source.Height, GraphicsUnit.Pixel, attributes);
        return result;
    }

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int valueSize);

    private void ApplyRuneLiteTitleBar()
    {
        try
        {
            int darkMode = 1, captionColor = 0x26221E, textColor = 0xE7E4E1;
            DwmSetWindowAttribute(Handle, 20, ref darkMode, sizeof(int));
            DwmSetWindowAttribute(Handle, 35, ref captionColor, sizeof(int));
            DwmSetWindowAttribute(Handle, 36, ref textColor, sizeof(int));
        }
        catch (Exception ex) { Debug.WriteLine("Could not apply RuneLite grey title bar: " + ex.Message); }
    }

    private static T? FindControl<T>(Control parent, Func<T, bool> predicate) where T : Control
    {
        foreach (Control child in parent.Controls)
        {
            if (child is T match && predicate(match)) return match;
            var nested = FindControl(child, predicate);
            if (nested is not null) return nested;
        }
        return null;
    }

    private static PictureBox CreateReasonLogo(int width, int height)
    {
        return new PictureBox { Width = width, Height = height, SizeMode = PictureBoxSizeMode.Zoom,
            BackColor = Color.Transparent, Image = null };
    }

    private async Task LoadReasonLogoAsync()
    {
        try
        {
            using var http = new HttpClient();
            var bytes = await http.GetByteArrayAsync("https://reasonps.com/static/img/logo.png");
            using var stream = new MemoryStream(bytes);
            using var decoded = Image.FromStream(stream);            FindReasonLogoPictures(this, new Bitmap(decoded));
        }
        catch (Exception ex) { Debug.WriteLine("Reason logo load failed: " + ex.Message); }
    }

    private void FindReasonLogoPictures(Control parent, Image logo)
    {
        foreach (Control child in parent.Controls)
        {
            if (child is PictureBox picture && picture != livePreviewPicture && picture.Image == null && picture.Width >= 70)
                picture.Image = new Bitmap(logo);
            FindReasonLogoPictures(child, logo);
        }
    }


    private async Task LaunchSelectedClientAsync()
    {
        if (string.Equals(selectedClient, "Reason", StringComparison.OrdinalIgnoreCase))
        {
            // The base Reason client remains free to launch. Premium JARs are
            // controlled separately and are absent from the active plugin folder
            // whenever the launcher is in restricted mode.
            LaunchClient();
            return;
        }

        var urls = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase)
        {
            ["Ferox"] = "https://ferox.is/download",
            ["Near Reality"] = "https://play.near-reality.com/",
            ["Orion"] = "https://orion.ps/",
            ["Roat Pkz"] = "https://roatpkz.com/download/",
            ["Amascut"] = "https://amascut.com/play"
        };
        if (!urls.TryGetValue(selectedClient, out var url))
            return;

        try
        {
            Process.Start(new ProcessStartInfo { FileName = url, UseShellExecute = true });
            SetStatus($"OPENED {selectedClient.ToUpperInvariant()} DOWNLOAD PAGE");
        }
        catch (Exception ex)
        {
            SetStatus("COULD NOT OPEN CLIENT PAGE");
            MessageBox.Show(this, ex.Message, "Panda Scripts", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private async Task LoadClientIconsAsync()
    {
        using var http = new HttpClient();
        foreach (var item in new[]
        {
            ("Reason", "reasonps.com"), ("Ferox", "ferox.is"),
            ("Near Reality", "play.near-reality.com"), ("Orion", "orion.ps"),
            ("Roat Pkz", "roatpkz.com"), ("Amascut", "amascut.com")
        })
        {
            try
            {
                var bytes = await http.GetByteArrayAsync($"https://www.google.com/s2/favicons?domain_url={Uri.EscapeDataString("https://" + item.Item2)}&sz=128");
                using var stream = new MemoryStream(bytes);
                using var decoded = Image.FromStream(stream);
                if (clientIconPictures.TryGetValue(item.Item1, out var picture))
                    picture.Image = new Bitmap(decoded);
                if (item.Item1 == selectedClient) UpdateClientFooter();
            }
            catch (Exception ex) { Debug.WriteLine($"Could not load {item.Item1} icon: {ex.Message}"); }
        }
    }

    private Control CreateClientCard(string name, string domain, string downloadPage, string description)
    {
        var card = new Panel
        {
            Width = 242, Height = 190, Margin = new Padding(0, 0, 16, 16),
            BackColor = Color.FromArgb(39, 43, 47), Padding = new Padding(14), Cursor = Cursors.Hand
        };
        var icon = new PictureBox
        {
            Left = 14, Top = 14, Width = 42, Height = 42,
            SizeMode = PictureBoxSizeMode.Zoom, BackColor = Color.Transparent
        };
        clientIconPictures[name] = icon;
        card.Controls.Add(icon);
        card.Controls.Add(new Label
        {
            Text = name, Left = 14, Top = 67, Width = 210, Height = 26,
            ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 11, FontStyle.Bold)
        });
        card.Controls.Add(new Label
        {
            Text = description, Left = 14, Top = 96, Width = 210, Height = 34,
            ForeColor = MutedColor, Font = new Font("Segoe UI", 8),
        });
        var select = MakeButton(name == selectedClient ? "SELECTED" : "SELECT CLIENT",
            name == selectedClient ? Color.FromArgb(72, 77, 82) : Color.FromArgb(57, 62, 67),
            Color.White, 210, 32);
        select.Left = 14;
        select.Top = 145;
        select.Click += (_, _) => SelectClient(name);
        card.Controls.Add(select);
        card.Tag = (name, domain, downloadPage);
        clientCards[name] = card;
        card.Click += (_, _) => SelectClient(name);
        foreach (Control child in card.Controls)
            child.Click += (_, _) => SelectClient(name);
        return card;
    }

    private void SelectClient(string name)
    {
        selectedClient = name;
        if (selectedClientLabel is not null) selectedClientLabel.Text = name == "Reason" ? "Reason" : name;
        launchButton.Text = name == "Reason" ? "PLAY" : "OPEN DOWNLOAD PAGE";
        foreach (var pair in clientCards)
        {
            foreach (Control child in pair.Value.Controls)
            {
                if (child is Button button)
                {
                    button.Text = pair.Key == name ? "SELECTED" : "SELECT CLIENT";
                    button.BackColor = pair.Key == name ? Color.FromArgb(72, 77, 82) : Color.FromArgb(57, 62, 67);
                    button.ForeColor = pair.Key == name ? Color.FromArgb(220, 227, 232) : Color.White;
                }
            }
            pair.Value.Invalidate();
        }
        SetStatus(name == "Reason" ? "REASON SELECTED  •  READY TO PLAY" : $"{name.ToUpperInvariant()} SELECTED  •  OFFICIAL DOWNLOAD PAGE");
        UpdateClientFooter();
    }

    private void DrawPanda(Graphics graphics, Rectangle bounds)
    {
        graphics.SmoothingMode = SmoothingMode.AntiAlias;
        graphics.InterpolationMode = InterpolationMode.HighQualityBicubic;
        graphics.TranslateTransform(bounds.Left, bounds.Top);
        graphics.ScaleTransform(bounds.Width / 256f, bounds.Height / 256f);
        using var dark = new SolidBrush(Color.FromArgb(30, 34, 38));
        using var white = new SolidBrush(Color.FromArgb(225, 228, 231));
        using var eye = new SolidBrush(Color.FromArgb(145, 151, 157));
        graphics.FillEllipse(dark, 25, 18, 82, 88);
        graphics.FillEllipse(dark, 149, 18, 82, 88);
        graphics.FillEllipse(white, 37, 54, 182, 190);
        graphics.FillEllipse(dark, 49, 83, 76, 86);
        graphics.FillEllipse(dark, 131, 83, 76, 86);
        graphics.FillEllipse(eye, 79, 113, 20, 23);
        graphics.FillEllipse(eye, 157, 113, 20, 23);
        graphics.FillEllipse(white, 85, 153, 86, 60);
        graphics.FillPolygon(dark, new[] { new Point(116, 163), new Point(140, 163), new Point(128, 179) });
        using var pen = new Pen(dark, 6);
        graphics.DrawArc(pen, 104, 170, 48, 34, 8, 164);
        graphics.ResetTransform();
    }

    private void ShowSettingsDialog()
    {
        using var dialog = new Form
        {
            Text = "Settings", Width = 470, Height = 300,
            StartPosition = FormStartPosition.CenterParent, FormBorderStyle = FormBorderStyle.FixedDialog,
            MaximizeBox = false, MinimizeBox = false, BackColor = BackgroundColor, ForeColor = Color.White
        };
        dialog.Controls.Add(new Label
        {
            Text = "LAUNCHER SETTINGS", Left = 24, Top = 24, Width = 400, Height = 28,
            ForeColor = Color.White, Font = new Font("Segoe UI Semibold", 12, FontStyle.Bold)
        });
        dialog.Controls.Add(new Label
        {
            Text = "Panda Scripts manages plugin updates automatically. New plugin releases download quietly in the background.\n\nUse Install / Uninstall Plugins to manage the Panda Scripts plugin set. Your other sideloaded plugins are not changed.\n\nWhat's New shows the latest published plugin changes.",
            Left = 24, Top = 66, Width = 405, Height = 155,
            ForeColor = MutedColor, Font = new Font("Segoe UI", 9.5f)
        });
        var close = MakeButton("CLOSE", Color.FromArgb(57, 62, 67), Color.White, 110, 36);
        close.Left = 24; close.Top = 224;
        close.Click += (_, _) => dialog.Close();
        dialog.Controls.Add(close);
        dialog.ShowDialog(this);
    }

    private static Button NavButton(string text, bool selected)
    {
        var button = new Button
        {            Text = text,
            Width = 190,
            Height = 44,
            FlatStyle = FlatStyle.Flat,
            TextAlign = ContentAlignment.MiddleLeft,
            Padding = new Padding(10, 0, 0, 0),
            BackColor = Color.Transparent,
            ForeColor = Color.White,
            Font = new Font("Segoe UI Emoji", 13, FontStyle.Regular),
            Margin = new Padding(0),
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
            Width = width,            Height = height,
            BackColor = back,
            ForeColor = fore,
            FlatStyle = FlatStyle.Flat,
            Font = new Font("Segoe UI", 8.5f, FontStyle.Bold),
            Cursor = Cursors.Hand
        };
        button.FlatAppearance.BorderSize = 0;
        button.FlatAppearance.MouseOverBackColor = ControlPaint.Light(back, 0.12f);        return button;
    }

    private static readonly string[] ManagedPluginPrefixes =
    {
        "Reason-", "PandaScripts-", "P-Timeline-", "ReasonPVM-DeveloperTools-"
    };

    private bool AreAllPluginsInstalled()
    {
        if (!Directory.Exists(pluginDirectory)) return false;
        return ManagedPluginPrefixes.All(prefix =>
            Directory.EnumerateFiles(pluginDirectory, prefix + "*.jar")
                .Any());
    }

    private void RefreshPluginButtonState()
    {
        if (!premiumLicenceAuthorised)
        {
            updateLaunchButton.Text = "UNLOCK PREMIUM";
            updateLaunchButton.BackColor = AccentColor;
            return;
        }

        var installed = AreAllPluginsInstalled();
        updateLaunchButton.Text = installed ? "UNINSTALL PLUGINS" : "INSTALL PLUGINS";
        updateLaunchButton.BackColor = installed
            ? Color.FromArgb(120, 42, 55)
            : AccentColor;
    }

    private async Task AutoUpdatePluginsAsync()
    {
        if (!premiumLicenceAuthorised || !AreAllPluginsInstalled()) return;
        SetBusy(true, "CHECKING FOR PLUGIN UPDATES...");
        try
        {
            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("ReasonPVM-Launcher/4.0");
            using var response = await http.GetAsync(LatestReleaseApi);            response.EnsureSuccessStatusCode();
            using var release = await JsonDocument.ParseAsync(await response.Content.ReadAsStreamAsync());
            var releaseTag = release.RootElement.GetProperty("tag_name").GetString();
            if (string.IsNullOrWhiteSpace(releaseTag)) return;
            var appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
            var versionFile = Path.Combine(appData, "plugin-release.txt");
            var installedTag = File.Exists(versionFile) ? File.ReadAllText(versionFile).Trim() : "";
            if (string.Equals(installedTag, releaseTag, StringComparison.OrdinalIgnoreCase)) return;
            var assets = GetManagedPluginAssets(release.RootElement.GetProperty("assets"));
            await DownloadPluginAssetsAsync(http, assets, releaseTag);
            SetStatus("PLUGINS UPDATED  •  RESTART CLIENT TO LOAD");
        }
        catch (Exception ex)
        {
            SetStatus("PLUGIN UPDATE CHECK UNAVAILABLE");
            Debug.WriteLine("Panda Scripts automatic plugin update failed: " + ex);
        }
        finally { SetBusy(false, statusLabel.Text); RefreshPluginButtonState(); }
    }

    private static List<(string Name, string Url, string Prefix, long Size)> GetManagedPluginAssets(JsonElement assets)
    {
        var required = new List<(string Name, string Url, string Prefix, long Size)>();
        foreach (var prefix in ManagedPluginPrefixes)
        {
            JsonElement found = default;
            foreach (var candidate in assets.EnumerateArray())
            {
                var name = candidate.GetProperty("name").GetString() ?? "";
                if (name.StartsWith(prefix, StringComparison.OrdinalIgnoreCase) && name.EndsWith(".jar", StringComparison.OrdinalIgnoreCase))
                { found = candidate; break; }
            }
            if (found.ValueKind == JsonValueKind.Undefined)
                throw new InvalidOperationException($"The latest release is missing the {prefix} plugin JAR.");
            required.Add((found.GetProperty("name").GetString()!,
                found.GetProperty("browser_download_url").GetString()!, prefix,
                found.TryGetProperty("size", out var size) ? size.GetInt64() : 0));
        }
        return required;
    }

    private async Task DownloadPluginAssetsAsync(HttpClient http,
        List<(string Name, string Url, string Prefix, long Size)> assets, string releaseTag)
    {
        Directory.CreateDirectory(pluginDirectory);
        var totalBytes = Math.Max(1, assets.Sum(asset => asset.Size));
        long completedBytes = 0;
        var downloadedFiles = new List<(string Name, string TempPath)>();
        foreach (var asset in assets)
        {
            SetStatus("DOWNLOADING " + asset.Name.ToUpperInvariant());
            var tempFile = Path.Combine(pluginDirectory, asset.Name + ".download");
            using var response = await http.GetAsync(asset.Url, HttpCompletionOption.ResponseHeadersRead);
            response.EnsureSuccessStatusCode();
            var expected = response.Content.Headers.ContentLength ?? asset.Size;
            await using (var input = await response.Content.ReadAsStreamAsync())
            await using (var output = File.Create(tempFile))
            {
                var buffer = new byte[81920];
                int read;
                long fileBytes = 0;
                while ((read = await input.ReadAsync(buffer)) > 0)
                {
                    await output.WriteAsync(buffer.AsMemory(0, read));
                    fileBytes += read;
                    var overall = completedBytes + Math.Min(fileBytes, expected > 0 ? expected : fileBytes);
                    SetProgress((int)Math.Clamp(overall * 100.0 / totalBytes, 0, 99));
                }
            }
            completedBytes += expected > 0 ? expected : asset.Size;
            downloadedFiles.Add((asset.Name, tempFile));
        }
        foreach (var prefix in ManagedPluginPrefixes)
        {
            foreach (var existing in Directory.EnumerateFiles(pluginDirectory, prefix + "*.jar"))
            {
                if (!downloadedFiles.Any(item => string.Equals(item.Name, Path.GetFileName(existing), StringComparison.OrdinalIgnoreCase)))
                    File.Delete(existing);
            }
        }
        foreach (var item in downloadedFiles)
            File.Move(item.TempPath, Path.Combine(pluginDirectory, item.Name), overwrite: true);
        var appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
        Directory.CreateDirectory(appData);
        await File.WriteAllTextAsync(Path.Combine(appData, "plugin-release.txt"), releaseTag);
        SetProgress(100);
    }

    private async Task HandlePluginButtonClickAsync()
    {
        if (!premiumLicenceAuthorised)
        {
            await UnlockPremiumAsync();
            return;
        }

        await TogglePluginsAsync();
    }

    private async Task UnlockPremiumAsync()
    {
        SetBusy(true, "CHECKING REASON PVM LICENCE...");
        try
        {
            if (!await LicenceManager.PromptAndActivateAsync(this))
            {
                SetStatus("PREMIUM LOCKED  •  FREE CLIENTS AVAILABLE");
                return;
            }

            premiumLicenceAuthorised = true;
            ApplyPremiumPluginAccess();
            SetStatus("PREMIUM UNLOCKED  •  PREPARING PLUGINS...");
            if (AreAllPluginsInstalled())
                await AutoUpdatePluginsAsync();
            else
                await TogglePluginsAsync();
            SetStatus("PREMIUM UNLOCKED  •  READY");
        }
        finally
        {
            SetBusy(false, statusLabel.Text);
            RefreshPluginButtonState();
        }
    }

    private void ApplyPremiumPluginAccess()
    {
        Directory.CreateDirectory(pluginDirectory);
        Directory.CreateDirectory(lockedPluginDirectory);

        if (premiumLicenceAuthorised)
        {
            foreach (var file in Directory.EnumerateFiles(lockedPluginDirectory, "*.jar"))
            {
                var name = Path.GetFileName(file);
                var destination = Path.Combine(pluginDirectory, name);
                File.Move(file, destination, overwrite: true);
            }
            SetStatus("PREMIUM ACCESS ACTIVE");
        }
        else
        {
            foreach (var prefix in ManagedPluginPrefixes)
            {
                foreach (var file in Directory.EnumerateFiles(pluginDirectory, prefix + "*.jar"))
                {
                    var destination = Path.Combine(lockedPluginDirectory, Path.GetFileName(file));
                    File.Move(file, destination, overwrite: true);
                }
            }
            SetStatus("PREMIUM LOCKED  •  FREE CLIENTS AVAILABLE");
        }

        RefreshPluginButtonState();
    }

    private async Task TogglePluginsAsync()
    {
        if (!premiumLicenceAuthorised)
        {
            await UnlockPremiumAsync();
            return;
        }

        SetBusy(true, AreAllPluginsInstalled() ? "UNINSTALLING REASONPVM PLUGINS..." : "INSTALLING REASONPVM PLUGINS...");
        try
        {
            if (AreAllPluginsInstalled())
            {
                foreach (var prefix in ManagedPluginPrefixes)
                    foreach (var file in Directory.EnumerateFiles(pluginDirectory, prefix + "*.jar"))
                        File.Delete(file);
                var appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
                var versionFile = Path.Combine(appData, "plugin-release.txt");
                if (File.Exists(versionFile)) File.Delete(versionFile);
                SetStatus("REASONPVM PLUGINS UNINSTALLED");
            }
            else
            {
                using var http = new HttpClient();
                http.DefaultRequestHeaders.UserAgent.ParseAdd("ReasonPVM-Launcher/4.0");
                using var response = await http.GetAsync(LatestReleaseApi);
                response.EnsureSuccessStatusCode();
                using var release = await JsonDocument.ParseAsync(await response.Content.ReadAsStreamAsync());
                var releaseTag = release.RootElement.GetProperty("tag_name").GetString()
                    ?? throw new InvalidOperationException("The latest release tag is missing.");
                await DownloadPluginAssetsAsync(http, GetManagedPluginAssets(release.RootElement.GetProperty("assets")), releaseTag);
                SetStatus("REASONPVM PLUGINS INSTALLED  •  RESTART CLIENT TO LOAD");
            }
        }
        catch (Exception ex)
        {
            SetStatus("PLUGIN OPERATION FAILED  •  CHECK CLIENT IS CLOSED");
            Debug.WriteLine("ReasonPVM plugin install/uninstall failed: " + ex);
        }
        finally { SetBusy(false, statusLabel.Text); RefreshPluginButtonState(); }
    }

    private sealed record ReplaySessionItem(string Folder, string Name)
    {
        public override string ToString() => Name;
    }

    private void LoadReplaySessions()
    {
        if (replaySessionsList is null) return;
        replaySessionsList.Items.Clear();
        var root = Path.Combine(reasonHome, "panda-scripts", "recordings");
        if (!Directory.Exists(root))
        {
            replaySessionsList.Items.Add("No recordings found");
            return;
        }
        foreach (var folder in Directory.GetDirectories(root).OrderByDescending(Directory.GetLastWriteTimeUtc))
        {
            var index = Path.Combine(folder, "video-index.jsonl");
            if (File.Exists(index))
                replaySessionsList.Items.Add(new ReplaySessionItem(folder, Path.GetFileName(folder)));
        }
        if (replaySessionsList.Items.Count == 0) replaySessionsList.Items.Add("No video recordings found");
    }

    private void LoadReplaySession(string folder)
    {
        replayTimer?.Stop();
        replayFrames.Clear();
        replayTickDetails.Clear();
        activeReplayFolder = folder;
        var indexPath = Path.Combine(folder, "video-index.jsonl");
        try
        {
            foreach (var line in File.ReadLines(indexPath))
            {
                using var json = JsonDocument.Parse(line);
                var root = json.RootElement;
                replayFrames.Add(new ReplayFrame(
                    Path.Combine(folder, root.GetProperty("file").GetString() ?? ""),
                    root.GetProperty("elapsedMs").GetInt64(),
                    root.GetProperty("tick").GetInt64()));
            }
            LoadReplayTimelineCache(folder);
            replayFrameIndex = 0;
            if (replayTrackBar is not null)
            {
                replayTrackBar.Minimum = 0;
                replayTrackBar.Maximum = Math.Max(0, replayFrames.Count - 1);
                replayTrackBar.Value = 0;
            }
            if (replayInfoLabel is not null) replayInfoLabel.Text = replayFrames.Count == 0 ? "This session contains no video frames." : $"{replayFrames.Count} frames • {Path.GetFileName(folder)}";
            ShowReplayFrame();
        }
        catch (Exception ex)
        {
            if (replayInfoLabel is not null) replayInfoLabel.Text = "Could not read this recording: " + ex.Message;
        }
    }

    private void ReplayTimerTick(object? sender, EventArgs e)
    {
        if (replayFrames.Count == 0 || replayFrameIndex >= replayFrames.Count - 1)
        {
            replayTimer?.Stop();
            return;
        }
        var previousTime = replayFrames[replayFrameIndex].ElapsedMs;
        replayFrameIndex++;
        var nextTime = replayFrames[replayFrameIndex].ElapsedMs;
        if (replayTimer is not null)
            replayTimer.Interval = (int)Math.Clamp(nextTime - previousTime, 40, 2000);
        if (replayTrackBar is not null) replayTrackBar.Value = Math.Min(replayTrackBar.Maximum, replayFrameIndex);
        ShowReplayFrame();
    }

    private void ShowReplayFrame()
    {
        if (replayPicture is null || replayFrameIndex < 0 || replayFrameIndex >= replayFrames.Count) return;
        var frame = replayFrames[replayFrameIndex];
        try
        {
            using var source = Image.FromFile(frame.File);
            var copy = new Bitmap(source);
            var old = replayPicture.Image;
            replayPicture.Image = copy;
            old?.Dispose();
            if (replayInfoLabel is not null)
                replayInfoLabel.Text = $"Frame {replayFrameIndex + 1}/{replayFrames.Count}   •   Tick {frame.Tick}   •   {(frame.ElapsedMs / 1000.0):F1}s";
            LoadReplayEventsForTick(frame.Tick);
        }
        catch (Exception ex)
        {
            if (replayInfoLabel is not null) replayInfoLabel.Text = "Frame unavailable: " + ex.Message;
        }
    }

    private void LoadReplayTimelineCache(string folder)
    {
        var path = Path.Combine(folder, "timeline.jsonl");
        if (!File.Exists(path)) return;
        foreach (var line in File.ReadLines(path))
        {
            using var json = JsonDocument.Parse(line);
            var root = json.RootElement;
            if (!root.TryGetProperty("tick", out var tickValue)) continue;
            var tick = tickValue.GetInt64();
            if (!replayTickDetails.TryGetValue(tick, out var details))
                replayTickDetails[tick] = details = new List<string>();
            var type = root.TryGetProperty("type", out var typeValue) ? typeValue.GetString() : "";
            if (type == "event")
            {
                var eventName = root.TryGetProperty("event", out var eventValue) ? eventValue.GetString() : "event";
                var detail = root.TryGetProperty("detail", out var detailValue) ? detailValue.GetString() : "";
                details.Add($"{eventName}: {detail}");
            }
            else if (type == "tick")
            {
                if (root.TryGetProperty("player", out var player))
                {
                    var name = player.TryGetProperty("name", out var n) ? n.GetString() : "player";
                    var x = player.TryGetProperty("x", out var px) ? px.GetInt32() : 0;
                    var y = player.TryGetProperty("y", out var py) ? py.GetInt32() : 0;
                    var animation = player.TryGetProperty("animation", out var anim) ? anim.GetInt32() : -1;
                    details.Add($"Player {name} • {x},{y} • animation {animation}");
                }
                if (root.TryGetProperty("npcs", out var npcs) && npcs.ValueKind == JsonValueKind.Array)
                    foreach (var npc in npcs.EnumerateArray())
                    {
                        var name = npc.TryGetProperty("name", out var n) ? n.GetString() : "NPC";
                        var id = npc.TryGetProperty("id", out var ni) ? ni.GetInt32() : -1;
                        var animation = npc.TryGetProperty("animation", out var an) ? an.GetInt32() : -1;
                        var x = npc.TryGetProperty("x", out var nx) ? nx.GetInt32() : 0;
                        var y = npc.TryGetProperty("y", out var ny) ? ny.GetInt32() : 0;
                        details.Add($"NPC {name} [id {id}] • {x},{y} • animation {animation}");
                    }
            }
        }
    }

    private void LoadReplayEventsForTick(long tick)
    {
        if (replayEventsBox is null) return;
        replayEventsBox.Text = replayTickDetails.TryGetValue(tick, out var details) && details.Count > 0
            ? string.Join(Environment.NewLine, details)
            : "No recorded events for this tick.";
    }

    private async Task LoadUpdateNotesIntoPageAsync()
    {
        if (updateNotesTextBox is null || IsDisposed || loadingWhatsNew) return;
        loadingWhatsNew = true;
        if (string.IsNullOrWhiteSpace(updateNotesTextBox.Text) || updateNotesTextBox.Text.StartsWith("Select What's New", StringComparison.OrdinalIgnoreCase)) updateNotesTextBox.Text = "Loading recent Panda Scripts changes...";
        try
        {
            using var http = new HttpClient { Timeout = TimeSpan.FromSeconds(25) };
            http.DefaultRequestHeaders.UserAgent.ParseAdd("PandaScripts-Launcher/3.2");
            http.DefaultRequestHeaders.Accept.ParseAdd("application/vnd.github+json");
            using var response = await http.GetAsync(LatestReleaseApi);
            response.EnsureSuccessStatusCode();
            using var release = await JsonDocument.ParseAsync(await response.Content.ReadAsStreamAsync());
            var root = release.RootElement;
            var tag = root.TryGetProperty("tag_name", out var tagValue) ? tagValue.GetString() ?? "Latest release" : "Latest release";
            var notes = root.TryGetProperty("body", out var bodyValue) ? bodyValue.GetString() ?? "" : "";
            var published = root.TryGetProperty("published_at", out var publishedValue) ? publishedValue.GetString() : null;
            updateNotesTextBox.Text = FormatReleaseNotes(notes, tag, published);
            SetStatus("WHAT'S NEW UPDATED");
        }
        catch (Exception ex)
        {
            if (string.IsNullOrWhiteSpace(updateNotesTextBox.Text) || updateNotesTextBox.Text.StartsWith("Loading recent", StringComparison.OrdinalIgnoreCase)) updateNotesTextBox.Text = "What's New is temporarily unavailable. It will retry automatically in 5 minutes.\r\n\r\n" + ex.Message;
            SetStatus("WHAT'S NEW REFRESH FAILED • WILL RETRY");
            Debug.WriteLine("Could not load GitHub release notes: " + ex);
        }
        finally { loadingWhatsNew = false; }
    }
    private static string FormatTimeAgo(TimeSpan age)
    {
        if (age < TimeSpan.Zero) age = TimeSpan.Zero;
        if (age.TotalMinutes < 1) return "Just now";
        if (age.TotalMinutes < 60) { var minutes = Math.Max(1, (int)age.TotalMinutes); return minutes == 1 ? "1 min ago" : minutes + " mins ago"; }
        if (age.TotalHours < 24) { var hours = Math.Max(1, (int)age.TotalHours); return hours == 1 ? "1 hour ago" : hours + " hours ago"; }
        if (age.TotalDays < 7) { var days = Math.Max(1, (int)age.TotalDays); return days == 1 ? "1 day ago" : days + " days ago"; }
        return DateTimeOffset.Now.Subtract(age).ToString("dd MMM yyyy");
    }
    private static string FormatReleaseNotes(string notes, string tag, string? published)
    {
        var groups = new Dictionary<string, List<string>>
        {
            ["Panda Scripts"] = new(),
            ["[P] Timeline Recorder"] = new(),
            ["[P] Developer Tools"] = new(),
            ["Launcher"] = new()
        };
        foreach (var raw in notes.Replace("\r", "").Split('\n'))
        {
            var line = raw.Trim().TrimStart('-', '*', ' ');
            if (string.IsNullOrWhiteSpace(line)) continue;
            if (line.StartsWith("#") || line.Contains("source commit", StringComparison.OrdinalIgnoreCase)) continue;
            if (line.Length > 0 && line.All(c => Uri.IsHexDigit(c) || c == ' ') && line.Length >= 7) continue;
            var category = line.Contains("timeline", StringComparison.OrdinalIgnoreCase) || line.Contains("record", StringComparison.OrdinalIgnoreCase) || line.Contains("replay", StringComparison.OrdinalIgnoreCase)
                ? "[P] Timeline Recorder"
                : line.Contains("developer", StringComparison.OrdinalIgnoreCase) || line.Contains("debug", StringComparison.OrdinalIgnoreCase) || line.Contains("projectile", StringComparison.OrdinalIgnoreCase)
                    ? "[P] Developer Tools"
                    : line.Contains("launcher", StringComparison.OrdinalIgnoreCase) || line.Contains("install", StringComparison.OrdinalIgnoreCase) || line.Contains("update", StringComparison.OrdinalIgnoreCase)
                        ? "Launcher"
                        : "Panda Scripts";
            if (!groups[category].Contains(line)) groups[category].Add(line);
        }

        var output = new List<string>
        {
            "LATEST CHANGES",
            "",
            "FEATURES ADDED / CHANGED",
            "Changes are grouped by plugin. Commit identifiers are hidden."
        };
        foreach (var group in groups)
        {
            if (group.Value.Count == 0) continue;
            output.Add("");
            output.Add(group.Key);
            output.Add(new string('─', 28));
            output.AddRange(group.Value.Select(item => "• " + item));
        }
        if (groups.Values.All(items => items.Count == 0))
        {
            output.Add("");
            output.Add("No detailed feature notes have been published for this release yet.");
        }
        return string.Join(Environment.NewLine, output);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct NativeRect
    {
        public int Left;
        public int Top;
        public int Right;
        public int Bottom;
    }

    [DllImport("user32.dll")]
    private static extern bool GetWindowRect(IntPtr handle, out NativeRect rect);

    [DllImport("user32.dll")]
    private static extern bool PrintWindow(IntPtr handle, IntPtr deviceContext, uint flags);

    private static bool IsMostlyBlank(Bitmap bitmap)
    {
        int dark = 0;
        int sampled = 0;
        int stepX = Math.Max(1, bitmap.Width / 24);
        int stepY = Math.Max(1, bitmap.Height / 18);
        for (int y = stepY / 2; y < bitmap.Height; y += stepY)
        {
            for (int x = stepX / 2; x < bitmap.Width; x += stepX)
            {
                Color pixel = bitmap.GetPixel(x, y);
                if (pixel.R < 8 && pixel.G < 8 && pixel.B < 8) dark++;
                sampled++;
            }
        }
        return sampled > 0 && dark >= sampled * 0.92;
    }

    private void UpdateClientPreview()
    {
        if (livePreviewPicture is null || previewStatusLabel is null || livePreviewPicture.IsDisposed) return;
        Process? selected = null;
        try
        {
            // Use only the Java process launched by Reason; do not select the OSRS client.
            if (reasonPsClientProcessId is int clientPid)
            {
                try { selected = Process.GetProcessById(clientPid); }
                catch (ArgumentException) { reasonPsClientProcessId = null; }
            }
            if (selected is null || selected.HasExited)
            {
                previewStatusLabel.Text = "Client View Feed";
                if (livePreviewPicture.Image is not null) { var old = livePreviewPicture.Image; livePreviewPicture.Image = null; old.Dispose(); }
                return;
            }
            var handle = selected.MainWindowHandle;
            if (handle == IntPtr.Zero) { previewStatusLabel.Text = "Waiting for the Reason game window..."; return; }
            if (!GetWindowRect(handle, out var rect)) { previewStatusLabel.Text = "Reason window is not available"; return; }
            var width = rect.Right - rect.Left;
            var height = rect.Bottom - rect.Top;
            if (width < 80 || height < 60 || width > 10000 || height > 10000) return;
            using var bitmap = new Bitmap(width, height);
            using (var graphics = Graphics.FromImage(bitmap))
            {
                var hdc = graphics.GetHdc();
                bool captured;
                try { captured = PrintWindow(handle, hdc, 2) || PrintWindow(handle, hdc, 0); }
                finally { graphics.ReleaseHdc(hdc); }
                if (!captured || IsMostlyBlank(bitmap)) graphics.CopyFromScreen(rect.Left, rect.Top, 0, 0, new Size(width, height));
            }
            var preview = new Bitmap(bitmap);
            var previous = livePreviewPicture.Image;
            livePreviewPicture.Image = preview;
            previous?.Dispose();
            previewStatusLabel.Text = "Reason client";
        }
        catch (Exception ex)
        {
            previewStatusLabel.Text = "Reason preview unavailable";
            Debug.WriteLine("Reason preview capture failed: " + ex.Message);
        }
        finally { selected?.Dispose(); }
    }
    private void LaunchClient()    {
        var javaExe = Path.Combine(Path.GetDirectoryName(javaPath)!, "java.exe");
        var executable = File.Exists(javaExe) ? javaExe : javaPath;
        if (!File.Exists(executable))
        {
            MessageBox.Show(this, $"Java runtime was not found:\n{javaExe}", "Panda Scripts",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            SetStatus("JAVA RUNTIME NOT FOUND");
            return;
        }

        if (!File.Exists(clientJarPath))
        {
            MessageBox.Show(this, $"Reason client was not found:\n{clientJarPath}", "Panda Scripts",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            SetStatus("CLIENT FILE NOT FOUND");
            return;
        }

        try
        {
            var logDirectory = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "ReasonPVM");
            Directory.CreateDirectory(logDirectory);
            var logPath = Path.Combine(logDirectory, "client-launch.log");
            var startInfo = new ProcessStartInfo
            {
                FileName = executable,
                WorkingDirectory = Path.GetDirectoryName(clientJarPath)!,
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true
            };
            // Developer-only plugins are discovered by RuneLite only when its developer mode is enabled.
            if (eventViewerUnlocked)
            {
                startInfo.ArgumentList.Add("-ea");
            }
            startInfo.ArgumentList.Add("-jar");
            startInfo.ArgumentList.Add(clientJarPath);
            if (eventViewerUnlocked)
            {
                startInfo.ArgumentList.Add("--developer-mode");
            }
            var logLock = new object();
            void AppendLog(string line)
            {
                try { lock (logLock) File.AppendAllText(logPath, line + Environment.NewLine); }
                catch (Exception logError) { Debug.WriteLine("Could not write client launch log: " + logError.Message); }
            }
            var process = new Process { StartInfo = startInfo, EnableRaisingEvents = true };
            process.OutputDataReceived += (_, e) => { if (e.Data is not null) AppendLog(e.Data); };
            process.ErrorDataReceived += (_, e) => { if (e.Data is not null) AppendLog(e.Data); };
            process.Exited += (_, _) => AppendLog($"Client process exited with code {process.ExitCode} at {DateTimeOffset.Now:o}");
            AppendLog($"Launching {clientJarPath} at {DateTimeOffset.Now:o}");
            if (!process.Start()) throw new InvalidOperationException("Java did not start the client process.");
            reasonPsClientProcessId = process.Id;
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            SetStatus("REASONPS CLIENT STARTED  •  LOGGING ENABLED");
        }
        catch (Exception ex)
        {
            SetStatus("CLIENT LAUNCH FAILED");
            MessageBox.Show(this, ex.Message, "Panda Scripts", MessageBoxButtons.OK, MessageBoxIcon.Error);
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
            MessageBox.Show(this, $"Client folder was not found:\n{folder}", "Panda Scripts Launcher",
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
        progressPercentLabel.Visible = busy;
        if (!busy) SetProgress(0);
        SetStatus(message);
    }

    private void SetProgress(int value)
    {
        var safeValue = Math.Clamp(value, progress.Minimum, progress.Maximum);
        progress.Value = safeValue;
        progressPercentLabel.Text = safeValue + "%";
    }

    [DllImport("uxtheme.dll", CharSet = CharSet.Unicode)]
    private static extern int SetWindowTheme(IntPtr hwnd, string appName, string? idList);

    private static void ApplyDarkScrollbars(Control control)
    {
        void ApplyTheme()
        {
            if (!control.IsDisposed && control.IsHandleCreated)
            {
                try { SetWindowTheme(control.Handle, "DarkMode_Explorer", null); }
                catch { /* Keep the standard scrollbar if dark theming is unavailable. */ }
            }
        }

        if (control.IsHandleCreated) ApplyTheme();
        else control.HandleCreated += (_, _) => ApplyTheme();
    }

    private void SetStatus(string message) => statusLabel.Text = message;

    private bool LoadClientUpdateSetting()
    {
        try
        {
            if (!File.Exists(launcherSettingsPath)) return true;
            using var doc = JsonDocument.Parse(File.ReadAllText(launcherSettingsPath));
            return !doc.RootElement.TryGetProperty("showClientUpdateStatus", out var value) || value.GetBoolean();
        }
        catch { return true; }
    }

    private void SaveClientUpdateSetting()
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(launcherSettingsPath)!);
            File.WriteAllText(launcherSettingsPath, JsonSerializer.Serialize(new { showClientUpdateStatus }));
        }
        catch (Exception ex) { Debug.WriteLine("Could not save launcher settings: " + ex.Message); }
    }

    private void UpdateClientFooter()
    {
        if (clientUpdateStatusLabel is null || selectedClientFooterIcon is null) return;
        clientUpdateStatusLabel.Text = (selectedClient == "Reason" ? "Reason" : selectedClient) + " Client selected";
        clientUpdateStatusLabel.Visible = true;
        selectedClientFooterIcon.Image = null;
        if (clientIconPictures.TryGetValue(selectedClient, out var source) && source.Image is not null)
            selectedClientFooterIcon.Image = new Bitmap(source.Image);
        if (showClientUpdateStatus && clientUpdateAvailable)
            clientUpdateStatusLabel.Text += "   •   Update available";
    }

    private bool clientUpdateAvailable;

}

internal sealed class ModernProgressBar : Control
{
    private int value;
    public int Minimum { get; set; } = 0;
    public int Maximum { get; set; } = 100;

    public int Value
    {
        get => value;
        set
        {
            this.value = Math.Clamp(value, Minimum, Maximum);
            Invalidate();
        }
    }

    public ModernProgressBar()
    {
        SetStyle(
            ControlStyles.UserPaint |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer,
            true
        );
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);

        e.Graphics.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;

        using var backgroundBrush = new SolidBrush(Color.FromArgb(42, 45, 55));
        e.Graphics.FillRectangle(backgroundBrush, ClientRectangle);

        if (Maximum <= Minimum || Width <= 0 || Height <= 0)
            return;

        float percentage = (float)(value - Minimum) / (Maximum - Minimum);
        int fillWidth = (int)(Width * Math.Clamp(percentage, 0f, 1f));

        if (fillWidth > 0)
        {
            using var fillBrush = new SolidBrush(Color.FromArgb(75, 190, 155));
            e.Graphics.FillRectangle(fillBrush, 0, 0, fillWidth, Height);
        }
    }
}

internal sealed class GradientPanel : Panel
{
    public int Radius { get; set; } = 18;

    public GradientPanel()
    {
        DoubleBuffered = true;
        SetStyle(
            ControlStyles.UserPaint |
            ControlStyles.AllPaintingInWmPaint |
            ControlStyles.OptimizedDoubleBuffer,
            true
        );
        BackColor = Color.Transparent;
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        e.Graphics.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;

        using var path = new System.Drawing.Drawing2D.GraphicsPath();
        int diameter = Math.Max(1, Radius * 2);
        var bounds = new Rectangle(0, 0, Width - 1, Height - 1);

        path.AddArc(bounds.X, bounds.Y, diameter, diameter, 180, 90);
        path.AddArc(bounds.Right - diameter, bounds.Y, diameter, diameter, 270, 90);
        path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
        path.AddArc(bounds.X, bounds.Bottom - diameter, diameter, diameter, 90, 90);
        path.CloseFigure();

        using var brush = new System.Drawing.Drawing2D.LinearGradientBrush(
            bounds,
            Color.FromArgb(43, 49, 59),
            Color.FromArgb(25, 30, 39),
            System.Drawing.Drawing2D.LinearGradientMode.ForwardDiagonal
        );

        e.Graphics.FillPath(brush, path);
    }
}
