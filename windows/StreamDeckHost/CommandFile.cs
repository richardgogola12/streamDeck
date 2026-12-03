using System.Text;
using System.Text.Json;

namespace StreamDeckHost;

/// <summary>Zapisuje prijaté príkazy do súboru, ktorý si používateľ vybral v nastaveniach.</summary>
public static class CommandFile
{
    private static readonly object Lock = new();

    public static void Write(AppSettings s, string fromIp, string clientUid, ExecBody body)
    {
        if (!s.CommandFileEnabled || string.IsNullOrWhiteSpace(s.CommandFilePath)) return;
        try
        {
            var actions = string.Join(" | ", body.Actions.Select(Describe));
            var line = $"{DateTime.Now:yyyy-MM-dd HH:mm:ss}\t{fromIp}\t{clientUid}\t{body.ButtonLabel ?? body.ButtonId}\t{actions}";
            var path = Environment.ExpandEnvironmentVariables(s.CommandFilePath);
            var dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            lock (Lock)
            {
                if (s.CommandFileOverwrite) File.WriteAllText(path, line + Environment.NewLine, Encoding.UTF8);
                else File.AppendAllText(path, line + Environment.NewLine, Encoding.UTF8);
            }
        }
        catch (Exception ex)
        {
            Log.Error($"Zápis príkazu do súboru '{s.CommandFilePath}' zlyhal", ex);
        }
    }

    /// <summary>Čitateľný popis akcie, napr. "hotkey CTRL+C" alebo "text Ahoj".</summary>
    public static string Describe(JsonElement a)
    {
        string? S(string n) => a.TryGetProperty(n, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;
        var type = S("type") ?? "?";
        return type switch
        {
            "hotkey" => "hotkey " + (a.TryGetProperty("keys", out var k) && k.ValueKind == JsonValueKind.Array
                ? string.Join("+", k.EnumerateArray().Select(x => x.GetString())) : S("combo")),
            "text" or "clipboard" => $"{type} {S("text")?.Replace("\r", " ").Replace("\n", " ")}",
            "launch" => $"launch {S("path")} {S("args")}".TrimEnd(),
            "url" => "url " + S("url"),
            "media" or "system" or "window" or "shell" => $"{type} {S("cmd")}",
            "volume" => "volume " + (a.TryGetProperty("level", out var l) ? l.ToString() : ""),
            "delay" => "delay " + (a.TryGetProperty("ms", out var m) ? m.ToString() : ""),
            _ => a.GetRawText(),
        };
    }
}
