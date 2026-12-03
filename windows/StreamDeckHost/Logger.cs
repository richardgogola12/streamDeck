using System.Collections.Concurrent;
using System.Text;

namespace StreamDeckHost;

/// <summary>
/// Logy sa zapisujú do priečinka "log" vedľa .exe, každý deň do vlastného podpriečinka:
///   log/2026-12-03/streamdeck.log   – všetko
///   log/2026-12-03/commands.log     – prijaté a vykonané príkazy
///   log/2026-12-03/errors.log       – chyby
/// </summary>
public static class Log
{
    public static string BaseDir { get; } = Path.Combine(AppContext.BaseDirectory, "log");
    private static readonly object Lock = new();
    public static event Action<string>? OnLine;
    private static readonly ConcurrentQueue<string> Recent = new();

    public static string TodayDir
    {
        get
        {
            var dir = Path.Combine(BaseDir, DateTime.Now.ToString("yyyy-MM-dd"));
            Directory.CreateDirectory(dir);
            return dir;
        }
    }

    public static void Info(string msg) => Write("INFO", msg, "streamdeck.log");
    public static void Warn(string msg) => Write("WARN", msg, "streamdeck.log");
    public static void Command(string msg)
    {
        Write("CMD", msg, "streamdeck.log");
        Write("CMD", msg, "commands.log", notify: false);
    }
    public static void Error(string msg, Exception? ex = null)
    {
        var full = ex == null ? msg : $"{msg}: {ex}";
        Write("ERROR", full, "streamdeck.log");
        Write("ERROR", full, "errors.log", notify: false);
    }

    public static IEnumerable<string> RecentLines => Recent.ToArray();

    private static void Write(string level, string msg, string file, bool notify = true)
    {
        var line = $"{DateTime.Now:yyyy-MM-dd HH:mm:ss.fff} [{level}] {msg}";
        try
        {
            lock (Lock)
            {
                File.AppendAllText(Path.Combine(TodayDir, file), line + Environment.NewLine, Encoding.UTF8);
            }
        }
        catch { /* logovanie nesmie zhodiť aplikáciu */ }

        if (!notify) return;
        Recent.Enqueue(line);
        while (Recent.Count > 500 && Recent.TryDequeue(out _)) { }
        try { OnLine?.Invoke(line); } catch { }
    }

    /// <summary>Zmaže logy staršie ako zadaný počet dní.</summary>
    public static void Cleanup(int keepDays = 60)
    {
        try
        {
            if (!Directory.Exists(BaseDir)) return;
            foreach (var d in Directory.GetDirectories(BaseDir))
            {
                if (DateTime.TryParse(Path.GetFileName(d), out var date) && date < DateTime.Today.AddDays(-keepDays))
                    Directory.Delete(d, true);
            }
        }
        catch (Exception ex) { Error("Čistenie logov zlyhalo", ex); }
    }
}
