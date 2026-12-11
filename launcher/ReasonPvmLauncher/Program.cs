using System.Diagnostics;
using System.Net.Http;
using System.Text.Json;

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
    private readonly string reasonHome = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".reason");
    private readonly string javaPath;
    private readonly string clientJarPath;
    private readonly string pluginDirectory;
    private readonly Label statusLabel = new() { AutoSize = true, Text = "Ready" };
    private readonly Button updateLaunchButton = new() { Text = "Update Plugin & Launch", Width = 210, Height = 38 };
    private readonly Button launchButton = new() { Text = "Launch Client", Width = 130, Height = 38 };
    private readonly Button openFolderButton = new() { Text = "Open Plugin Folder", Width = 150, Height = 38 };
    private readonly ProgressBar progress = new() { Width = 480, Height = 16, Style = ProgressBarStyle.Marquee, Visible = false };

    public LauncherForm()
    {
        Text = "Reason PVM Launcher";
        Width = 540;
        Height = 230;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;

        javaPath = Path.Combine(reasonHome, "jre", "bin", "javaw.exe");
        clientJarPath = Path.Combine(reasonHome, "repository2", "client.jar");
        pluginDirectory = Path.Combine(reasonHome, "sideloaded-plugins");

        var title = new Label
        {
            Text = "Reason PVM",
            Font = new Font("Segoe UI", 16, FontStyle.Bold),
            AutoSize = true,
            Left = 20,
            Top = 18
        };
        statusLabel.Left = 22;
        statusLabel.Top = 65;
        progress.Left = 22;
        progress.Top = 92;
        updateLaunchButton.Left = 22;
        updateLaunchButton.Top = 120;
        launchButton.Left = 245;
        launchButton.Top = 120;
        openFolderButton.Left = 385;
        openFolderButton.Top = 120;
        openFolderButton.Width = 125;

        updateLaunchButton.Click += async (_, _) => await UpdateAndLaunchAsync();
        launchButton.Click += (_, _) => LaunchClient();
        openFolderButton.Click += (_, _) => OpenPluginFolder();

        Controls.AddRange([title, statusLabel, progress, updateLaunchButton, launchButton, openFolderButton]);
    }

    private async Task UpdateAndLaunchAsync()
    {
        SetBusy(true, "Checking for the latest plugin release...");
        try
        {
            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("ReasonPVM-Launcher/1.0");
            using var releaseResponse = await http.GetAsync(LatestReleaseApi);
            releaseResponse.EnsureSuccessStatusCode();
            await using var releaseStream = await releaseResponse.Content.ReadAsStreamAsync();
            using var release = await JsonDocument.ParseAsync(releaseStream);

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

            SetStatus($"Downloading {assetName} ({releaseName})...");
            Directory.CreateDirectory(pluginDirectory);
            var tempFile = Path.Combine(pluginDirectory, assetName + ".download");
            var targetFile = Path.Combine(pluginDirectory, assetName);

            using var downloadResponse = await http.GetAsync(downloadUrl, HttpCompletionOption.ResponseHeadersRead);
            downloadResponse.EnsureSuccessStatusCode();
            await using (var output = File.Create(tempFile))
            await using (var input = await downloadResponse.Content.ReadAsStreamAsync())
                await input.CopyToAsync(output);

            // Remove older Argentavis versions to prevent duplicate plugin loading.
            foreach (var oldFile in Directory.EnumerateFiles(pluginDirectory, "Argentavis-*.jar"))
            {
                if (!string.Equals(oldFile, targetFile, StringComparison.OrdinalIgnoreCase))
                    File.Delete(oldFile);
            }

            File.Move(tempFile, targetFile, overwrite: true);
            SetStatus($"Plugin updated: {assetName}. Launching client...");
            LaunchClient();
        }
        catch (Exception ex)
        {
            SetStatus("Update failed.");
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
            SetStatus("Java runtime missing.");
            return;
        }

        if (!File.Exists(clientJarPath))
        {
            MessageBox.Show(this, $"Reason client JAR was not found:\n{clientJarPath}", "Reason PVM Launcher",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
            SetStatus("Client JAR missing.");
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
            SetStatus("Reason client launched.");
        }
        catch (Exception ex)
        {
            SetStatus("Client launch failed.");
            MessageBox.Show(this, ex.Message, "Reason PVM Launcher", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }

    private void OpenPluginFolder()
    {
        Directory.CreateDirectory(pluginDirectory);
        Process.Start(new ProcessStartInfo { FileName = pluginDirectory, UseShellExecute = true });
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
