using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text.Json;

namespace ReasonPvmLauncher;

internal static class LicenceManager
{
    private const string ApiBaseUrl = "http://127.0.0.1:5000";
    private static readonly HttpClient Http = new()
    {
        BaseAddress = new Uri(ApiBaseUrl),
        Timeout = TimeSpan.FromSeconds(10)
    };

    private static readonly string DataDirectory = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
        "ReasonPVM");

    private static readonly string DeviceIdPath = Path.Combine(DataDirectory, "device-id.txt");
    private static readonly string LicencePath = Path.Combine(DataDirectory, "licence-key.dat");

    public static async Task<bool> PromptAndActivateAsync(IWin32Window owner)
    {
        try
        {
            Directory.CreateDirectory(DataDirectory);
            var deviceId = GetOrCreateDeviceId();
            var licenceKey = PromptForLicenceKey(owner);
            if (string.IsNullOrWhiteSpace(licenceKey))
                return false;

            return await ActivateAsync(owner, licenceKey, deviceId);
        }
        catch (HttpRequestException)
        {
            MessageBox.Show(owner,
                "Could not contact the Reason PVM licensing server. Check your connection and try again.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
        catch (TaskCanceledException)
        {
            MessageBox.Show(owner,
                "The licensing server took too long to respond. Please try again.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
        catch (Exception ex)
        {
            MessageBox.Show(owner,
                "The licence activation could not be completed.\\r\\n\\r\\n" + ex.Message,
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
    }

    public static async Task<bool> EnsureAuthorisedAsync(IWin32Window owner)
    {
        try
        {
            Directory.CreateDirectory(DataDirectory);
            var deviceId = GetOrCreateDeviceId();
            var licenceKey = LoadLicenceKey();

            if (string.IsNullOrWhiteSpace(licenceKey))
            {
                licenceKey = PromptForLicenceKey(owner);
                if (string.IsNullOrWhiteSpace(licenceKey))
                    return false;

                return await ActivateAsync(owner, licenceKey, deviceId);
            }

            using var validateResponse = await Http.PostAsJsonAsync(
                "/api/licences/validate",
                new { LicenceKey = licenceKey, DeviceId = deviceId });

            if (validateResponse.IsSuccessStatusCode)
            {
                using var validation = JsonDocument.Parse(
                    await validateResponse.Content.ReadAsStringAsync());

                if (validation.RootElement.TryGetProperty("status", out var status) &&
                    status.GetString() == "valid")
                    return true;
            }
            else if ((int)validateResponse.StatusCode == 403)
            {
                using var validation = JsonDocument.Parse(
                    await validateResponse.Content.ReadAsStringAsync());

                var status = validation.RootElement.TryGetProperty("status", out var value)
                    ? value.GetString()
                    : null;

                if (status == "device_not_activated")
                    return await ActivateAsync(owner, licenceKey, deviceId);

                if (status == "invalid")
                {
                    MessageBox.Show(owner,
                        "The saved licence is invalid, expired or revoked. Enter a replacement licence key to continue.",
                        "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Warning);

                    var replacementKey = PromptForLicenceKey(owner);
                    if (string.IsNullOrWhiteSpace(replacementKey))
                        return false;

                    return await ActivateAsync(owner, replacementKey, deviceId);
                }
            }

            MessageBox.Show(owner,
                $"Licence validation failed (HTTP {(int)validateResponse.StatusCode}). Please try again or contact support.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
        catch (HttpRequestException)
        {
            MessageBox.Show(owner,
                "Could not contact the Reason PVM licensing server. Check that the licensing API is running and try again.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
        catch (TaskCanceledException)
        {
            MessageBox.Show(owner,
                "The licensing server took too long to respond. Please try again.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
        catch (Exception ex)
        {
            MessageBox.Show(owner,
                "The licence check could not be completed.\r\n\r\n" + ex.Message,
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }
    }

    private static async Task<bool> ActivateAsync(IWin32Window owner, string licenceKey, string deviceId)
    {
        using var response = await Http.PostAsJsonAsync(
            "/api/licences/activate",
            new { LicenceKey = licenceKey, DeviceId = deviceId });

        var responseText = await response.Content.ReadAsStringAsync();

        if (!response.IsSuccessStatusCode)
        {
            var error = $"Activation failed (HTTP {(int)response.StatusCode}).";

            try
            {
                using var json = JsonDocument.Parse(responseText);
                if (json.RootElement.TryGetProperty("error", out var errorValue))
                {
                    var code = errorValue.GetString();
                    error = code switch
                    {
                        "device_limit_reached" => "This licence has reached its device limit. Deactivate another device or contact support.",
                        "licence_expired" => "This licence has expired.",
                        _ => code ?? error
                    };
                }
            }
            catch (JsonException) { }

            MessageBox.Show(owner, error, "Reason PVM Licence",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
            return false;
        }

        using var result = JsonDocument.Parse(responseText);
        if (!result.RootElement.TryGetProperty("status", out var status) ||
            status.GetString() != "active")
        {
            MessageBox.Show(owner, "The licensing server returned an unexpected activation response.",
                "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return false;
        }

        SaveLicenceKey(licenceKey);
        MessageBox.Show(owner, "Your Reason PVM licence has been activated on this device.",
            "Reason PVM Licence", MessageBoxButtons.OK, MessageBoxIcon.Information);
        return true;
    }

    private static string GetOrCreateDeviceId()
    {
        if (File.Exists(DeviceIdPath))
        {
            var existing = File.ReadAllText(DeviceIdPath).Trim();
            if (!string.IsNullOrWhiteSpace(existing) && existing.Length <= 128)
                return existing;
        }

        var deviceId = Guid.NewGuid().ToString("N");
        File.WriteAllText(DeviceIdPath, deviceId);
        return deviceId;
    }

    private static string? LoadLicenceKey()
    {
        if (!File.Exists(LicencePath))
            return null;

        var encrypted = File.ReadAllBytes(LicencePath);
        var decrypted = ProtectedData.Unprotect(
            encrypted, optionalEntropy: null, DataProtectionScope.CurrentUser);

        return System.Text.Encoding.UTF8.GetString(decrypted);
    }

    private static void SaveLicenceKey(string licenceKey)
    {
        var plainBytes = System.Text.Encoding.UTF8.GetBytes(licenceKey.Trim());
        var encrypted = ProtectedData.Protect(
            plainBytes, optionalEntropy: null, DataProtectionScope.CurrentUser);

        File.WriteAllBytes(LicencePath, encrypted);
    }

    private static string? PromptForLicenceKey(IWin32Window owner)
    {
        using var dialog = new Form
        {
            Text = "Activate Reason PVM",
            StartPosition = FormStartPosition.CenterParent,
            FormBorderStyle = FormBorderStyle.FixedDialog,
            MaximizeBox = false,
            MinimizeBox = false,
            ShowInTaskbar = false,
            ClientSize = new Size(420, 150),
            BackColor = Color.FromArgb(30, 34, 38),
            ForeColor = Color.White,
            Font = new Font("Segoe UI", 9)
        };

        var label = new Label
        {
            Text = "Enter your Reason PVM licence key:",
            Left = 18, Top = 18, Width = 380, Height = 24,
            ForeColor = Color.White
        };

        var input = new TextBox
        {
            Left = 18, Top = 48, Width = 384, Height = 28,
            Font = new Font("Segoe UI", 10)
        };

        var activate = new Button
        {
            Text = "ACTIVATE",
            Left = 238, Top = 96, Width = 100, Height = 34,
            DialogResult = DialogResult.OK
        };

        var cancel = new Button
        {
            Text = "CANCEL",
            Left = 346, Top = 96, Width = 56, Height = 34,
            DialogResult = DialogResult.Cancel
        };

        dialog.Controls.AddRange(new Control[] { label, input, activate, cancel });
        dialog.AcceptButton = activate;
        dialog.CancelButton = cancel;

        return dialog.ShowDialog(owner) == DialogResult.OK
            ? input.Text.Trim()
            : null;
    }
}
