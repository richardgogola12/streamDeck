using System.Diagnostics;
using System.Reflection;
using System.Text.Json.Nodes;

namespace StreamDeckHost;

/// <summary>Autoupdate: zistí najnovšiu verziu cez API (fallback GitHub Releases), stiahne .exe a nahradí sa.</summary>
public class Updater(AppSettings settings)
{
    public const string GitHubRepo = "richardgogola12/streamDeck";

    public static Version CurrentVersion
    {
        get
        {
            var v = Assembly.GetExecutingAssembly().GetName().Version ?? new Version(1, 0, 0);
            return new Version(v.Major, v.Minor, Math.Max(v.Build, 0));
        }
    }

    public record UpdateInfo(Version Version, string Url, string? Changelog);

    public async Task<UpdateInfo?> CheckAsync()
    {
        UpdateInfo? info = null;
        try
        {
            var r = await new ApiClient(settings).LatestVersionAsync();
            info = new UpdateInfo(Version.Parse(r["version_name"]!.ToString()), r["download_url"]!.ToString(), r["changelog"]?.ToString());
        }
        catch (Exception ex)
        {
            Log.Warn("Kontrola verzie cez API zlyhala, skúšam GitHub: " + ex.Message);
            info = await FromGitHubAsync();
        }
        if (info == null) return null;
        Log.Info($"Aktuálna verzia {CurrentVersion}, najnovšia {info.Version}");
        return info.Version > CurrentVersion ? info : null;
    }

    private static async Task<UpdateInfo?> FromGitHubAsync()
    {
        try
        {
            using var http = new HttpClient();
            http.DefaultRequestHeaders.UserAgent.ParseAdd("StreamDeckHost");
            var json = JsonNode.Parse(await http.GetStringAsync($"https://api.github.com/repos/{GitHubRepo}/releases/latest"));
            var tag = json?["tag_name"]?.ToString()?.TrimStart('v');
            var asset = json?["assets"]?.AsArray().FirstOrDefault(a => a?["name"]?.ToString().EndsWith(".exe", StringComparison.OrdinalIgnoreCase) == true);
            if (tag == null || asset == null) return null;
            return new UpdateInfo(Version.Parse(tag), asset["browser_download_url"]!.ToString(), json?["body"]?.ToString());
        }
        catch (Exception ex)
        {
            Log.Warn("GitHub kontrola verzie zlyhala: " + ex.Message);
            return null;
        }
    }

    /// <summary>Stiahne novú verziu a spustí výmenu súboru po ukončení aplikácie.</summary>
    public async Task ApplyAsync(UpdateInfo info, IProgress<int>? progress = null)
    {
        var exe = Environment.ProcessPath ?? throw new InvalidOperationException("Neznáma cesta k exe");
        var dir = Path.GetDirectoryName(exe)!;
        var newExe = Path.Combine(dir, "StreamDeckHost.update.exe");
        Log.Info($"Sťahujem aktualizáciu {info.Version} z {info.Url}");

        using (var http = new HttpClient { Timeout = TimeSpan.FromMinutes(10) })
        {
            http.DefaultRequestHeaders.UserAgent.ParseAdd("StreamDeckHost");
            using var resp = await http.GetAsync(info.Url, HttpCompletionOption.ResponseHeadersRead);
            resp.EnsureSuccessStatusCode();
            var total = resp.Content.Headers.ContentLength ?? -1;
            await using var src = await resp.Content.ReadAsStreamAsync();
            await using var dst = File.Create(newExe);
            var buf = new byte[81920];
            long read = 0;
            int n;
            while ((n = await src.ReadAsync(buf)) > 0)
            {
                await dst.WriteAsync(buf.AsMemory(0, n));
                read += n;
                if (total > 0) progress?.Report((int)(read * 100 / total));
            }
        }

        if (new FileInfo(newExe).Length < 100_000) throw new InvalidOperationException("Stiahnutý súbor je poškodený");

        var script = Path.Combine(dir, "update.cmd");
        var pid = Environment.ProcessId;
        File.WriteAllText(script, $"""
            @echo off
            :wait
            tasklist /FI "PID eq {pid}" | find "{pid}" >nul && (timeout /t 1 /nobreak >nul & goto wait)
            move /Y "{exe}" "{exe}.old" >nul
            move /Y "{newExe}" "{exe}" >nul
            del "{exe}.old" >nul 2>&1
            start "" "{exe}" --updated
            del "%~f0"
            """);
        Log.Info("Aktualizácia stiahnutá, reštartujem aplikáciu");
        Process.Start(new ProcessStartInfo("cmd.exe", $"/c \"{script}\"") { CreateNoWindow = true, UseShellExecute = false, WorkingDirectory = dir });
        Application.Exit();
    }
}
