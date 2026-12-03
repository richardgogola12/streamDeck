using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace StreamDeckHost;

public class ApiException(string code, string message) : Exception(message)
{
    public string Code { get; } = code;
}

/// <summary>Klient pre PHP REST API.</summary>
public class ApiClient(AppSettings settings)
{
    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(15) };

    private string Url(string route, string? query = null)
    {
        var b = settings.ApiBaseUrl.TrimEnd('/');
        var sep = b.Contains('?') ? "&" : "?";
        return $"{b}{sep}r={Uri.EscapeDataString(route)}{(query != null ? "&" + query : "")}";
    }

    public async Task<JsonObject> SendAsync(HttpMethod method, string route, object? body = null, string? query = null, bool auth = true)
    {
        using var req = new HttpRequestMessage(method, Url(route, query));
        req.Headers.UserAgent.Add(new ProductInfoHeaderValue("StreamDeckHost", Updater.CurrentVersion.ToString()));
        if (auth && settings.Token != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", settings.Token);
        if (body != null) req.Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json");
        HttpResponseMessage resp;
        try { resp = await Http.SendAsync(req); }
        catch (Exception ex)
        {
            Log.Error($"API {method} {route} – sieťová chyba", ex);
            throw new ApiException("NETWORK", "Server API nie je dostupný: " + ex.Message);
        }
        var text = await resp.Content.ReadAsStringAsync();
        JsonObject? json = null;
        try { json = JsonNode.Parse(text) as JsonObject; } catch { }
        if (json == null) throw new ApiException("BAD_RESPONSE", $"Neplatná odpoveď API (HTTP {(int)resp.StatusCode})");
        if (json["ok"]?.GetValue<bool>() != true)
        {
            var code = json["error"]?.ToString() ?? "ERROR";
            var msg = json["message"]?.ToString() ?? code;
            Log.Warn($"API {method} {route} -> {(int)resp.StatusCode} {code}: {msg}");
            throw new ApiException(code, msg);
        }
        return json;
    }

    public async Task LoginAsync(string login, string password)
    {
        var r = await SendAsync(HttpMethod.Post, "auth/login",
            new { login, password, device_uid = settings.DeviceUid, platform = "windows" }, auth: false);
        StoreSession(r);
    }

    public async Task RegisterAsync(string email, string username, string password)
    {
        var r = await SendAsync(HttpMethod.Post, "auth/register",
            new { email, username, password, device_uid = settings.DeviceUid, platform = "windows" }, auth: false);
        StoreSession(r);
    }

    private void StoreSession(JsonObject r)
    {
        settings.Token = r["token"]!.ToString();
        settings.Username = r["user"]?["username"]?.ToString();
        settings.UserId = r["user"]?["id"]?.GetValue<int>() ?? 0;
        settings.Save();
    }

    public async Task<bool> ValidateSessionAsync()
    {
        if (settings.Token == null) return false;
        try { await SendAsync(HttpMethod.Get, "auth/me"); return true; }
        catch (ApiException ex) when (ex.Code == "UNAUTHORIZED") { return false; }
    }

    public async Task LogoutAsync()
    {
        try { await SendAsync(HttpMethod.Post, "auth/logout"); } catch { }
        settings.Token = null;
        settings.UdpSecret = null;
        settings.Save();
    }

    /// <summary>Zaregistruje tento PC ako host a získa UDP secret.</summary>
    public async Task RegisterHostAsync(string? localIp)
    {
        var r = await SendAsync(HttpMethod.Post, "devices/register", new
        {
            device_uid = settings.DeviceUid,
            name = settings.DeviceName,
            platform = "windows",
            ip = localIp,
            udp_port = settings.UdpPort,
            app_version = Updater.CurrentVersion.ToString(3),
        });
        settings.UdpSecret = r["udp_secret"]!.ToString();
        settings.Save();
    }

    public async Task SendCommandLogAsync(IEnumerable<object> items)
    {
        try { await SendAsync(HttpMethod.Post, "commands", new { items }); }
        catch (Exception ex) { Log.Warn("Odoslanie histórie príkazov zlyhalo: " + ex.Message); }
    }

    public Task<JsonObject> LatestVersionAsync() =>
        SendAsync(HttpMethod.Get, "version", query: "platform=windows", auth: false);
}
