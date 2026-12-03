using System.Diagnostics;
using System.Drawing.Imaging;
using System.Text.Json;

namespace StreamDeckHost;

public record ActionResult(bool Ok, string Summary, string? Error = null);

/// <summary>Vykonáva akcie prijaté z Androidu (pozri docs/PROTOCOL.md, sekcia 4).</summary>
public class ActionExecutor(AppSettings settings, Control uiInvoker)
{
    public async Task<ActionResult> ExecuteAsync(List<JsonElement> actions)
    {
        var done = new List<string>();
        foreach (var a in actions.Take(100))
        {
            var type = Str(a, "type") ?? "?";
            try
            {
                done.Add(await ExecuteOne(type, a));
            }
            catch (Exception ex)
            {
                Log.Error($"Akcia '{type}' zlyhala", ex);
                return new ActionResult(false, string.Join(", ", done.Append(type + "!")), ex.Message);
            }
        }
        return new ActionResult(true, string.Join(", ", done));
    }

    private async Task<string> ExecuteOne(string type, JsonElement a)
    {
        switch (type)
        {
            case "hotkey":
            {
                var keys = a.TryGetProperty("keys", out var k) && k.ValueKind == JsonValueKind.Array
                    ? k.EnumerateArray().Select(x => x.GetString() ?? "").ToList()
                    : (Str(a, "combo") ?? "").Split('+', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries).ToList();
                var vks = keys.Select(x => Native.KeyMap.TryGetValue(x, out var vk) ? vk : throw new ArgumentException($"Neznámy kláves '{x}'")).ToList();
                if (vks.Count == 0) throw new ArgumentException("Prázdna skratka");
                Native.Chord(vks);
                return "hotkey " + string.Join("+", keys);
            }
            case "text":
            {
                var text = Str(a, "text") ?? "";
                Native.TypeText(text);
                if (Bool(a, "enter")) Native.KeyPress(0x0D);
                return $"text ({text.Length} zn.)";
            }
            case "launch":
            {
                var path = Environment.ExpandEnvironmentVariables(Str(a, "path") ?? throw new ArgumentException("Chýba path"));
                var psi = new ProcessStartInfo(path, Str(a, "args") ?? "") { UseShellExecute = true };
                var wd = Path.GetDirectoryName(path);
                if (!string.IsNullOrEmpty(wd) && Directory.Exists(wd)) psi.WorkingDirectory = wd;
                if (Bool(a, "admin")) psi.Verb = "runas";
                Process.Start(psi);
                return "launch " + Path.GetFileName(path);
            }
            case "url":
            {
                var url = Str(a, "url") ?? throw new ArgumentException("Chýba url");
                if (!url.Contains("://") && !url.StartsWith("mailto:")) url = "https://" + url;
                if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || u.IsFile || u.IsUnc)
                    throw new ArgumentException("Neplatná URL");
                Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
                return "url " + u.Host;
            }
            case "media":
            {
                var cmd = Str(a, "cmd") ?? "";
                ushort vk = cmd switch
                {
                    "play_pause" => 0xB3, "next" => 0xB0, "prev" => 0xB1, "stop" => 0xB2,
                    "vol_up" => 0xAF, "vol_down" => 0xAE, "mute" => 0xAD,
                    _ => throw new ArgumentException($"Neznámy media príkaz '{cmd}'"),
                };
                var repeat = Math.Clamp(Int(a, "repeat", 1), 1, 50);
                for (var i = 0; i < repeat; i++) Native.KeyPress(vk);
                return "media " + cmd;
            }
            case "volume":
            {
                var level = Math.Clamp(Int(a, "level", 50), 0, 100);
                Audio.SetVolume(level);
                return $"volume {level}%";
            }
            case "shell":
            {
                if (!settings.AllowShellCommands) throw new InvalidOperationException("Shell príkazy sú v nastaveniach vypnuté");
                var cmd = Str(a, "cmd") ?? throw new ArgumentException("Chýba cmd");
                var hidden = Bool(a, "hidden", true);
                Process.Start(new ProcessStartInfo("cmd.exe", "/c " + cmd)
                {
                    UseShellExecute = !hidden, CreateNoWindow = hidden,
                    WindowStyle = hidden ? ProcessWindowStyle.Hidden : ProcessWindowStyle.Normal,
                });
                return "shell";
            }
            case "delay":
            {
                await Task.Delay(Math.Clamp(Int(a, "ms", 100), 0, 10000));
                return "delay";
            }
            case "clipboard":
            {
                var text = Str(a, "text") ?? "";
                uiInvoker.Invoke(() => Clipboard.SetText(text.Length == 0 ? " " : text));
                return "clipboard";
            }
            case "system":
            {
                var cmd = Str(a, "cmd") ?? "";
                switch (cmd)
                {
                    case "lock": Native.LockWorkStation(); break;
                    case "sleep": Native.SetSuspendState(false, false, false); break;
                    case "shutdown": Process.Start(new ProcessStartInfo("shutdown", "/s /t 5") { CreateNoWindow = true, UseShellExecute = false }); break;
                    case "restart": Process.Start(new ProcessStartInfo("shutdown", "/r /t 5") { CreateNoWindow = true, UseShellExecute = false }); break;
                    case "logoff": Native.ExitWindowsEx(0, 0); break;
                    case "screenshot": TakeScreenshot(); break;
                    default: throw new ArgumentException($"Neznámy system príkaz '{cmd}'");
                }
                return "system " + cmd;
            }
            case "window":
            {
                var cmd = Str(a, "cmd") ?? "";
                switch (cmd)
                {
                    case "minimize_all": Native.Chord(new ushort[] { 0x5B, (ushort)'D' }); break;
                    case "alt_tab": Native.Chord(new ushort[] { 0x12, 0x09 }); break;
                    case "close_active": Native.PostMessage(Native.GetForegroundWindow(), 0x0010 /*WM_CLOSE*/, IntPtr.Zero, IntPtr.Zero); break;
                    case "task_manager": Native.Chord(new ushort[] { 0x11, 0x10, 0x1B }); break;
                    default: throw new ArgumentException($"Neznámy window príkaz '{cmd}'");
                }
                return "window " + cmd;
            }
            default:
                throw new NotSupportedException("UNKNOWN_ACTION: " + type);
        }
    }

    private static void TakeScreenshot()
    {
        var bounds = SystemInformation.VirtualScreen;
        using var bmp = new Bitmap(bounds.Width, bounds.Height);
        using (var g = Graphics.FromImage(bmp)) g.CopyFromScreen(bounds.Left, bounds.Top, 0, 0, bounds.Size);
        var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures), "StreamDeck");
        Directory.CreateDirectory(dir);
        var file = Path.Combine(dir, $"screenshot_{DateTime.Now:yyyy-MM-dd_HH-mm-ss}.png");
        bmp.Save(file, ImageFormat.Png);
        Log.Info("Screenshot uložený: " + file);
    }

    private static string? Str(JsonElement e, string name) =>
        e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;

    private static bool Bool(JsonElement e, string name, bool def = false) =>
        !e.TryGetProperty(name, out var v) ? def : v.ValueKind switch
        {
            JsonValueKind.True => true,
            JsonValueKind.False => false,
            _ => def,
        };

    private static int Int(JsonElement e, string name, int def)
    {
        if (!e.TryGetProperty(name, out var v)) return def;
        if (v.ValueKind == JsonValueKind.Number && v.TryGetInt32(out var i)) return i;
        if (v.ValueKind == JsonValueKind.String && int.TryParse(v.GetString(), out i)) return i;
        return def;
    }
}
