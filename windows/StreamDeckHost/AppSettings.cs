using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace StreamDeckHost;

/// <summary>Nastavenia aplikácie (appsettings.json vedľa .exe) + chránené údaje (token, secret) cez DPAPI.</summary>
public class AppSettings
{
    public static string DefaultApiBaseUrl =>
        typeof(AppSettings).Assembly.GetCustomAttributes(typeof(System.Reflection.AssemblyMetadataAttribute), false)
            .OfType<System.Reflection.AssemblyMetadataAttribute>().FirstOrDefault(a => a.Key == "ApiBaseUrl")?.Value
        ?? "https://YOUR-DOMAIN/api/index.php";

    public string ApiBaseUrl { get; set; } = DefaultApiBaseUrl;
    public int UdpPort { get; set; } = Protocol.DefaultCommandPort;
    public int DiscoveryPort { get; set; } = Protocol.DiscoveryPort;
    public bool CheckUpdates { get; set; } = true;
    public bool StartWithWindows { get; set; }
    public bool StartMinimized { get; set; } = true;
    public bool AllowShellCommands { get; set; } = true;
    public bool SendCommandLogToApi { get; set; } = true;
    /// <summary>Zapisovať prijaté príkazy do súboru, ktorý si používateľ vybral.</summary>
    public bool CommandFileEnabled { get; set; }
    public string? CommandFilePath { get; set; }
    /// <summary>true = súbor obsahuje len posledný príkaz (prepisuje sa), false = pridáva riadky.</summary>
    public bool CommandFileOverwrite { get; set; }
    public string DeviceUid { get; set; } = "";
    public string DeviceName { get; set; } = Environment.MachineName;
    public string? Username { get; set; }
    public int UserId { get; set; }
    public string? ProtectedToken { get; set; }
    public string? ProtectedSecret { get; set; }

    [JsonIgnore] public string? Token { get => Unprotect(ProtectedToken); set => ProtectedToken = Protect(value); }
    [JsonIgnore] public string? UdpSecret { get => Unprotect(ProtectedSecret); set => ProtectedSecret = Protect(value); }

    private static readonly JsonSerializerOptions JsonOpts = new() { WriteIndented = true };
    public static string FilePath => Path.Combine(AppContext.BaseDirectory, "appsettings.json");

    public static AppSettings Load()
    {
        AppSettings s;
        try
        {
            s = File.Exists(FilePath)
                ? JsonSerializer.Deserialize<AppSettings>(File.ReadAllText(FilePath)) ?? new AppSettings()
                : new AppSettings();
        }
        catch (Exception ex)
        {
            Log.Error("Nepodarilo sa načítať appsettings.json", ex);
            s = new AppSettings();
        }
        if (string.IsNullOrWhiteSpace(s.ApiBaseUrl) || s.ApiBaseUrl.Contains("YOUR-DOMAIN")) s.ApiBaseUrl = DefaultApiBaseUrl;
        if (string.IsNullOrWhiteSpace(s.DeviceUid))
        {
            s.DeviceUid = "win-" + Guid.NewGuid().ToString("N")[..20];
            s.Save();
        }
        return s;
    }

    public void Save()
    {
        try { File.WriteAllText(FilePath, JsonSerializer.Serialize(this, JsonOpts)); }
        catch (Exception ex) { Log.Error("Nepodarilo sa uložiť appsettings.json", ex); }
    }

    private static string? Protect(string? plain)
    {
        if (string.IsNullOrEmpty(plain)) return null;
        var bytes = ProtectedData.Protect(Encoding.UTF8.GetBytes(plain), null, DataProtectionScope.CurrentUser);
        return Convert.ToBase64String(bytes);
    }

    private static string? Unprotect(string? enc)
    {
        if (string.IsNullOrEmpty(enc)) return null;
        try
        {
            return Encoding.UTF8.GetString(ProtectedData.Unprotect(Convert.FromBase64String(enc), null, DataProtectionScope.CurrentUser));
        }
        catch { return null; }
    }

    public void ApplyAutostart()
    {
        try
        {
            using var key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run", true);
            if (key == null) return;
            if (StartWithWindows) key.SetValue("StreamDeckHost", $"\"{Environment.ProcessPath}\" --minimized");
            else key.DeleteValue("StreamDeckHost", false);
        }
        catch (Exception ex) { Log.Error("Autostart nastavenie zlyhalo", ex); }
    }
}
