namespace StreamDeckHost;

internal static class Program
{
    public static Icon AppIcon { get; private set; } = SystemIcons.Application;

    [STAThread]
    private static void Main(string[] args)
    {
        using var mutex = new Mutex(true, "StreamDeckHost_SingleInstance", out var first);
        if (!first && !args.Contains("--updated"))
        {
            MessageBox.Show("StreamDeck Host už beží (ikona v systémovej lište).", "StreamDeck Host");
            return;
        }

        Application.SetHighDpiMode(HighDpiMode.PerMonitorV2);
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        try { AppIcon = Icon.ExtractAssociatedIcon(Environment.ProcessPath!) ?? SystemIcons.Application; } catch { }

        Application.ThreadException += (_, e) => Log.Error("Neošetrená chyba (UI)", e.Exception);
        AppDomain.CurrentDomain.UnhandledException += (_, e) => Log.Error("Neošetrená chyba", e.ExceptionObject as Exception);
        TaskScheduler.UnobservedTaskException += (_, e) => { Log.Error("Neošetrená chyba (task)", e.Exception); e.SetObserved(); };

        Log.Info($"===== StreamDeck Host {Updater.CurrentVersion} štart ({Environment.MachineName}, {Environment.OSVersion}) =====");
        Log.Info($"Priečinok aplikácie: {AppContext.BaseDirectory}");
        Log.Cleanup();

        var settings = AppSettings.Load();

        var api = new ApiClient(settings);
        var loggedIn = false;
        try { loggedIn = api.ValidateSessionAsync().GetAwaiter().GetResult(); }
        catch (ApiException ex) when (ex.Code == "NETWORK")
        {
            // API nedostupné – pokračuj offline s uloženým secretom
            loggedIn = settings.Token != null && settings.UdpSecret != null;
            Log.Warn("API nedostupné, štart v offline režime: " + loggedIn);
        }
        catch (Exception ex) { Log.Error("Overenie relácie zlyhalo", ex); }

        if (!loggedIn)
        {
            using var login = new LoginForm(settings);
            if (login.ShowDialog() != DialogResult.OK)
            {
                Log.Info("Prihlásenie zrušené – koniec");
                return;
            }
        }

        var hidden = (args.Contains("--minimized") || args.Contains("--updated")) && settings.StartMinimized;
        Application.Run(new MainForm(settings, hidden));
    }
}
