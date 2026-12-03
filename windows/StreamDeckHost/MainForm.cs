namespace StreamDeckHost;

/// <summary>Hlavné okno: stav, IP, posledné príkazy, nastavenia. Beží v tray.</summary>
public class MainForm : Form
{
    private readonly AppSettings _s;
    private readonly NotifyIcon _tray;
    private readonly ListBox _log = new() { Dock = DockStyle.Fill, Font = new Font("Consolas", 9f), HorizontalScrollbar = true, IntegralHeight = false };
    private readonly Label _state = new() { AutoSize = true, Font = new Font("Segoe UI", 11f, FontStyle.Bold) };
    private readonly Label _info = new() { AutoSize = true };
    private UdpHost? _host;
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 2000 };
    private readonly bool _startHidden;
    private readonly Updater _updater;
    private ToolStripMenuItem _fileItem = null!;

    private void SetCommandFile(bool on)
    {
        if (on && string.IsNullOrWhiteSpace(_s.CommandFilePath))
        {
            var path = PickCommandFile(null);
            if (path == null) { _fileItem.Checked = false; return; }
            _s.CommandFilePath = path;
        }
        _s.CommandFileEnabled = on;
        _fileItem.Checked = on;
        _s.Save();
        Log.Info(on ? $"Zápis príkazov do súboru zapnutý: {_s.CommandFilePath}" : "Zápis príkazov do súboru vypnutý");
        RefreshState();
    }

    private string? PickCommandFile(string? current)
    {
        using var dlg = new SaveFileDialog
        {
            Title = "Súbor pre prijaté príkazy",
            Filter = "Textový súbor (*.txt)|*.txt|CSV / TSV (*.csv;*.tsv)|*.csv;*.tsv|Log (*.log)|*.log|Všetky súbory|*.*",
            FileName = string.IsNullOrWhiteSpace(current) ? "streamdeck-prikazy.txt" : Path.GetFileName(current),
            InitialDirectory = string.IsNullOrWhiteSpace(current) ? AppContext.BaseDirectory : Path.GetDirectoryName(current),
            OverwritePrompt = false,
        };
        return dlg.ShowDialog(this) == DialogResult.OK ? dlg.FileName : null;
    }

    public MainForm(AppSettings s, bool startHidden)
    {
        _s = s;
        _startHidden = startHidden;
        _updater = new Updater(s);
        Text = $"StreamDeck Host {Updater.CurrentVersion}";
        Icon = Program.AppIcon;
        ClientSize = new Size(760, 520);
        MinimumSize = new Size(560, 380);
        StartPosition = FormStartPosition.CenterScreen;
        Font = new Font("Segoe UI", 9.5f);

        var top = new FlowLayoutPanel { Dock = DockStyle.Top, Height = 92, Padding = new Padding(12), FlowDirection = FlowDirection.TopDown };
        top.Controls.Add(_state);
        top.Controls.Add(_info);

        var bar = new FlowLayoutPanel { Dock = DockStyle.Bottom, Height = 48, Padding = new Padding(8), FlowDirection = FlowDirection.RightToLeft };
        Button B(string text, EventHandler h) { var b = new Button { Text = text, AutoSize = true, Height = 32 }; b.Click += h; bar.Controls.Add(b); return b; }
        B("Odhlásiť", async (_, _) => await Logout());
        B("Priečinok logov", (_, _) => System.Diagnostics.Process.Start("explorer.exe", Log.TodayDir));
        B("Skontrolovať aktualizácie", async (_, _) => await CheckUpdates(true));
        B("Nastavenia", (_, _) => ShowSettings());
        B("Reštart servera", (_, _) => StartHost());

        Controls.Add(_log);
        Controls.Add(top);
        Controls.Add(bar);

        var menu = new ContextMenuStrip();
        menu.Items.Add("Otvoriť", null, (_, _) => ShowMain());
        menu.Items.Add("Priečinok logov", null, (_, _) => System.Diagnostics.Process.Start("explorer.exe", Log.TodayDir));
        menu.Items.Add("Skontrolovať aktualizácie", null, async (_, _) => await CheckUpdates(true));
        _fileItem = new ToolStripMenuItem("Zapisovať príkazy do súboru") { CheckOnClick = true, Checked = _s.CommandFileEnabled };
        _fileItem.Click += (_, _) => SetCommandFile(_fileItem.Checked);
        menu.Items.Add(_fileItem);
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Ukončiť", null, (_, _) => { _tray!.Visible = false; Application.Exit(); });
        _tray = new NotifyIcon { Icon = Program.AppIcon, Text = "StreamDeck Host", Visible = true, ContextMenuStrip = menu };
        _tray.DoubleClick += (_, _) => ShowMain();

        foreach (var l in Log.RecentLines) _log.Items.Add(l);
        Log.OnLine += line =>
        {
            if (IsDisposed || !IsHandleCreated) return;
            BeginInvoke(() =>
            {
                _log.Items.Add(line);
                while (_log.Items.Count > 500) _log.Items.RemoveAt(0);
                _log.TopIndex = Math.Max(0, _log.Items.Count - 1);
            });
        };
        _timer.Tick += (_, _) => RefreshState();
        _timer.Start();
    }

    protected override void SetVisibleCore(bool value)
    {
        if (_startHidden && !IsHandleCreated)
        {
            CreateHandle();
            value = false;
        }
        base.SetVisibleCore(value);
    }

    protected override async void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        await Startup();
    }

    private async Task Startup()
    {
        try
        {
            var ip = UdpHost.LocalIps().FirstOrDefault();
            await new ApiClient(_s).RegisterHostAsync(ip);
            Log.Info($"Host zaregistrovaný v API ako '{_s.DeviceName}' ({_s.DeviceUid})");
        }
        catch (Exception ex)
        {
            Log.Warn("Registrácia hosta v API zlyhala: " + ex.Message + (_s.UdpSecret != null ? " – používam uložený secret" : ""));
        }
        StartHost();
        if (_s.CheckUpdates) await CheckUpdates(false);
    }

    private void StartHost()
    {
        _host?.Dispose();
        _host = new UdpHost(_s, new ActionExecutor(_s, this));
        _host.OnExecuted += (label, res) =>
        {
            if (!res.Ok) BeginInvoke(() => _tray.ShowBalloonTip(3000, "StreamDeck – chyba", $"{label}: {res.Error}", ToolTipIcon.Error));
        };
        try { _host.Start(); }
        catch (Exception ex)
        {
            MessageBox.Show(this, "Nepodarilo sa spustiť UDP server: " + ex.Message + "\nSkontroluj, či port nepoužíva iná aplikácia.",
                "StreamDeck Host", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
        RefreshState();
    }

    private void RefreshState()
    {
        var running = _host?.Running == true;
        _state.Text = running ? "● Server beží" : "● Server zastavený";
        _state.ForeColor = running ? Color.SeaGreen : Color.Firebrick;
        var last = _host?.LastClientAt is { } t ? $"{t:HH:mm:ss} z {_host.LastClientIp}" : "zatiaľ nič";
        _info.Text = $"Používateľ: {_s.Username}    PC: {_s.DeviceName}\n" +
                     $"IP: {string.Join(", ", UdpHost.LocalIps())}    UDP port: {_s.UdpPort}    Discovery: {_s.DiscoveryPort}\n" +
                     $"Posledný príkaz: {last}    Zápis do súboru: {(_s.CommandFileEnabled ? _s.CommandFilePath : "vypnutý")}";
    }

    private void ShowMain()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }

    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            Hide();
            _tray.ShowBalloonTip(2000, "StreamDeck Host", "Aplikácia beží na pozadí (ikona v lište)", ToolTipIcon.Info);
            return;
        }
        _host?.Dispose();
        _tray.Visible = false;
        Log.Info("Aplikácia ukončená");
        base.OnFormClosing(e);
    }

    private async Task CheckUpdates(bool manual)
    {
        try
        {
            var info = await _updater.CheckAsync();
            if (info == null)
            {
                if (manual) MessageBox.Show(this, $"Máš najnovšiu verziu ({Updater.CurrentVersion}).", "Aktualizácie");
                return;
            }
            var ask = MessageBox.Show(this, $"Je dostupná nová verzia {info.Version} (máš {Updater.CurrentVersion}).\n\n{info.Changelog}\n\nAktualizovať teraz?",
                "Aktualizácia", MessageBoxButtons.YesNo, MessageBoxIcon.Information);
            if (ask != DialogResult.Yes) return;
            _host?.Stop();
            await _updater.ApplyAsync(info);
        }
        catch (Exception ex)
        {
            Log.Error("Aktualizácia zlyhala", ex);
            if (manual) MessageBox.Show(this, "Aktualizácia zlyhala: " + ex.Message, "Aktualizácie", MessageBoxButtons.OK, MessageBoxIcon.Error);
            if (_host?.Running != true) StartHost();
        }
    }

    private async Task Logout()
    {
        if (MessageBox.Show(this, "Odhlásiť sa? Android zariadenia sa nebudú môcť pripojiť.", "Odhlásenie", MessageBoxButtons.YesNo) != DialogResult.Yes) return;
        _host?.Stop();
        await new ApiClient(_s).LogoutAsync();
        Log.Info("Používateľ odhlásený");
        _tray.Visible = false;
        Application.Restart();
        Environment.Exit(0);
    }

    private void ShowSettings()
    {
        using var f = new Form
        {
            Text = "Nastavenia", FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false,
            StartPosition = FormStartPosition.CenterParent, ClientSize = new Size(440, 560), Font = Font,
        };
        var p = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, Padding = new Padding(16), WrapContents = false };
        var name = new TextBox { Text = _s.DeviceName, Width = 360 };
        var api = new TextBox { Text = _s.ApiBaseUrl, Width = 360 };
        var port = new NumericUpDown { Minimum = 1024, Maximum = 65535, Value = _s.UdpPort, Width = 120 };
        var auto = new CheckBox { Text = "Spúšťať so systémom Windows", Checked = _s.StartWithWindows, AutoSize = true };
        var min = new CheckBox { Text = "Spúšťať minimalizované", Checked = _s.StartMinimized, AutoSize = true };
        var upd = new CheckBox { Text = "Automaticky kontrolovať aktualizácie", Checked = _s.CheckUpdates, AutoSize = true };
        var shell = new CheckBox { Text = "Povoliť shell príkazy (cmd)", Checked = _s.AllowShellCommands, AutoSize = true };
        var hist = new CheckBox { Text = "Ukladať históriu príkazov do databázy", Checked = _s.SendCommandLogToApi, AutoSize = true };
        var cmdFile = new CheckBox { Text = "Zapisovať prijaté príkazy do súboru", Checked = _s.CommandFileEnabled, AutoSize = true, Margin = new Padding(0, 12, 0, 0) };
        var cmdPath = new TextBox { Text = _s.CommandFilePath ?? "", Width = 300 };
        var cmdBrowse = new Button { Text = "Vybrať…", AutoSize = true };
        cmdBrowse.Click += (_, _) => { var p2 = PickCommandFile(cmdPath.Text); if (p2 != null) { cmdPath.Text = p2; cmdFile.Checked = true; } };
        var cmdRow = new FlowLayoutPanel { AutoSize = true, WrapContents = false, Margin = new Padding(0) };
        cmdRow.Controls.Add(cmdPath);
        cmdRow.Controls.Add(cmdBrowse);
        var cmdOverwrite = new CheckBox { Text = "Len posledný príkaz (súbor sa prepíše)", Checked = _s.CommandFileOverwrite, AutoSize = true };
        var ok = new Button { Text = "Uložiť", Width = 120, Height = 32, DialogResult = DialogResult.OK };
        p.Controls.AddRange(new Control[]
        {
            new Label { Text = "Názov PC (zobrazí sa v Androide)", AutoSize = true }, name,
            new Label { Text = "Adresa API", AutoSize = true }, api,
            new Label { Text = "UDP port príkazov", AutoSize = true }, port,
            auto, min, upd, shell, hist, cmdFile, cmdRow, cmdOverwrite, ok,
        });
        f.Controls.Add(p);
        f.AcceptButton = ok;
        if (f.ShowDialog(this) != DialogResult.OK) return;

        var portChanged = _s.UdpPort != (int)port.Value;
        _s.DeviceName = name.Text.Trim().Length > 0 ? name.Text.Trim() : Environment.MachineName;
        _s.ApiBaseUrl = api.Text.Trim();
        _s.UdpPort = (int)port.Value;
        _s.StartWithWindows = auto.Checked;
        _s.StartMinimized = min.Checked;
        _s.CheckUpdates = upd.Checked;
        _s.AllowShellCommands = shell.Checked;
        _s.SendCommandLogToApi = hist.Checked;
        _s.CommandFilePath = cmdPath.Text.Trim().Length > 0 ? cmdPath.Text.Trim() : null;
        _s.CommandFileEnabled = cmdFile.Checked && _s.CommandFilePath != null;
        _s.CommandFileOverwrite = cmdOverwrite.Checked;
        _fileItem.Checked = _s.CommandFileEnabled;
        _s.Save();
        _s.ApplyAutostart();
        Log.Info("Nastavenia uložené");
        _ = Task.Run(async () =>
        {
            try { await new ApiClient(_s).RegisterHostAsync(UdpHost.LocalIps().FirstOrDefault()); } catch { }
        });
        if (portChanged) StartHost();
        RefreshState();
    }
}
