namespace StreamDeckHost;

/// <summary>Prihlásenie a registrácia.</summary>
public class LoginForm : Form
{
    private readonly AppSettings _s;
    private readonly ApiClient _api;
    private readonly TextBox _login = new() { PlaceholderText = "E-mail alebo meno" };
    private readonly TextBox _pass = new() { PlaceholderText = "Heslo", UseSystemPasswordChar = true };
    private readonly TextBox _rEmail = new() { PlaceholderText = "E-mail" };
    private readonly TextBox _rUser = new() { PlaceholderText = "Používateľské meno" };
    private readonly TextBox _rPass = new() { PlaceholderText = "Heslo (min. 8 znakov)", UseSystemPasswordChar = true };
    private readonly TextBox _rPass2 = new() { PlaceholderText = "Heslo znova", UseSystemPasswordChar = true };
    private readonly TextBox _api_url = new();
    private readonly Label _status = new() { AutoSize = false, Height = 40, ForeColor = Color.Firebrick, Dock = DockStyle.Bottom, Padding = new Padding(12, 0, 12, 0) };

    public LoginForm(AppSettings s)
    {
        _s = s;
        _api = new ApiClient(s);
        Text = "StreamDeck Host – prihlásenie";
        Icon = Program.AppIcon;
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        ClientSize = new Size(380, 400);
        Font = new Font("Segoe UI", 10f);

        var tabs = new TabControl { Dock = DockStyle.Fill };
        var tLogin = new TabPage("Prihlásenie");
        var tReg = new TabPage("Registrácia");
        var tSrv = new TabPage("Server");
        tabs.TabPages.AddRange(new[] { tLogin, tReg, tSrv });

        var bLogin = new Button { Text = "Prihlásiť sa", Height = 36 };
        bLogin.Click += async (_, _) => await Run(() => _api.LoginAsync(_login.Text.Trim(), _pass.Text));
        tLogin.Controls.Add(Stack(_login, _pass, bLogin));
        AcceptButton = bLogin;

        var bReg = new Button { Text = "Vytvoriť účet", Height = 36 };
        bReg.Click += async (_, _) =>
        {
            if (_rPass.Text != _rPass2.Text) { _status.Text = "Heslá sa nezhodujú"; return; }
            await Run(() => _api.RegisterAsync(_rEmail.Text.Trim(), _rUser.Text.Trim(), _rPass.Text));
        };
        tReg.Controls.Add(Stack(_rEmail, _rUser, _rPass, _rPass2, bReg));

        _api_url.Text = s.ApiBaseUrl;
        var bSave = new Button { Text = "Uložiť adresu API", Height = 36 };
        bSave.Click += (_, _) =>
        {
            _s.ApiBaseUrl = _api_url.Text.Trim();
            _s.Save();
            _status.ForeColor = Color.SeaGreen;
            _status.Text = "Adresa API uložená";
        };
        tSrv.Controls.Add(Stack(new Label { Text = "Adresa API (napr. https://domena.sk/api/index.php)", AutoSize = true }, _api_url, bSave));

        Controls.Add(tabs);
        Controls.Add(_status);
    }

    private static Control Stack(params Control[] items)
    {
        var p = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.TopDown, Padding = new Padding(16), WrapContents = false };
        foreach (var c in items)
        {
            c.Width = 320;
            c.Margin = new Padding(0, 0, 0, 10);
            p.Controls.Add(c);
        }
        return p;
    }

    private async Task Run(Func<Task> action)
    {
        UseWaitCursor = true;
        Enabled = false;
        _status.ForeColor = Color.Firebrick;
        _status.Text = "";
        try
        {
            await action();
            Log.Info($"Prihlásený používateľ {_s.Username}");
            DialogResult = DialogResult.OK;
            Close();
        }
        catch (ApiException ex) { _status.Text = ex.Message; }
        catch (Exception ex) { _status.Text = ex.Message; Log.Error("Prihlásenie zlyhalo", ex); }
        finally { Enabled = true; UseWaitCursor = false; }
    }
}
