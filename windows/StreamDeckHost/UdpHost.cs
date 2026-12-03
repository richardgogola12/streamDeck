using System.Collections.Concurrent;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text.Json;
using System.Threading.Channels;

namespace StreamDeckHost;

/// <summary>UDP server: discovery + príkazy (EXEC/PING) s ACK, deduplikáciou a frontou.</summary>
public sealed class UdpHost : IDisposable
{
    private readonly AppSettings _s;
    private readonly ActionExecutor _executor;
    private UdpClient? _cmd;
    private UdpClient? _disc;
    private CancellationTokenSource? _cts;
    private readonly ConcurrentDictionary<string, (DateTime at, byte[] reply)> _seen = new();
    private readonly Channel<(Packet p, ExecBody body, IPEndPoint from)> _queue = Channel.CreateUnbounded<(Packet, ExecBody, IPEndPoint)>();
    private readonly DateTime _started = DateTime.UtcNow;

    public event Action<string>? OnCommand;
    public event Action<string, ActionResult>? OnExecuted;
    public bool Running => _cts is { IsCancellationRequested: false };
    public DateTime? LastClientAt { get; private set; }
    public string? LastClientIp { get; private set; }

    public UdpHost(AppSettings settings, ActionExecutor executor)
    {
        _s = settings;
        _executor = executor;
    }

    public void Start()
    {
        Stop();
        _cts = new CancellationTokenSource();
        try
        {
            _cmd = new UdpClient(new IPEndPoint(IPAddress.Any, _s.UdpPort));
            IgnoreConnReset(_cmd);
            _disc = new UdpClient();
            _disc.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true);
            _disc.Client.Bind(new IPEndPoint(IPAddress.Any, _s.DiscoveryPort));
            _disc.EnableBroadcast = true;
            IgnoreConnReset(_disc);
        }
        catch (Exception ex)
        {
            Log.Error($"Nepodarilo sa otvoriť UDP porty {_s.UdpPort}/{_s.DiscoveryPort}", ex);
            throw;
        }
        _ = Task.Run(() => ReceiveLoop(_cmd, _cts.Token));
        _ = Task.Run(() => ReceiveLoop(_disc, _cts.Token));
        _ = Task.Run(() => ExecLoop(_cts.Token));
        Log.Info($"UDP host beží: príkazy port {_s.UdpPort}, discovery port {_s.DiscoveryPort}, IP {string.Join(", ", LocalIps())}");
    }

    public void Stop()
    {
        if (_cts == null) return;
        _cts.Cancel();
        _cmd?.Dispose();
        _disc?.Dispose();
        _cmd = _disc = null;
        _cts = null;
        Log.Info("UDP host zastavený");
    }

    private static void IgnoreConnReset(UdpClient c)
    {
        // Windows: ICMP port unreachable by inak ukončil ReceiveAsync
        const int SIO_UDP_CONNRESET = -1744830452;
        try { c.Client.IOControl(SIO_UDP_CONNRESET, new byte[] { 0 }, null); } catch { }
    }

    private async Task ReceiveLoop(UdpClient client, CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            UdpReceiveResult r;
            try { r = await client.ReceiveAsync(ct); }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch (Exception ex) { Log.Warn("UDP receive: " + ex.Message); continue; }

            try { await Handle(client, r.Buffer, r.RemoteEndPoint); }
            catch (Exception ex) { Log.Error($"Chyba pri spracovaní paketu od {r.RemoteEndPoint}", ex); }
        }
    }

    private async Task Handle(UdpClient client, byte[] data, IPEndPoint from)
    {
        var p = Protocol.Parse(data);
        if (p == null) { Log.Warn($"Neplatný paket od {from} ({data.Length} B)"); return; }

        if (p.T == MsgType.Discover)
        {
            var reply = Protocol.Create(MsgType.DiscoverReply, _s.DeviceUid, _s.DeviceUid, new
            {
                name = _s.DeviceName,
                host_uid = _s.DeviceUid,
                port = _s.UdpPort,
                max_v = Protocol.Version,
                app_version = Updater.CurrentVersion.ToString(3),
                user_id = _s.UserId,
                paired = _s.UdpSecret != null,
            }, null);
            await Send(client, reply, from);
            Log.Info($"Discovery od {from} ({p.Dev})");
            return;
        }

        var secret = _s.UdpSecret;
        if (secret == null) { Log.Warn($"Paket od {from} ignorovaný – host nie je prihlásený"); return; }

        if (p.V > Protocol.Version)
        {
            await SendError(client, from, p, "UNSUPPORTED_VERSION", $"max_v={Protocol.Version}", secret);
            return;
        }
        if (!string.IsNullOrEmpty(p.Host) && p.Host != _s.DeviceUid) return; // nie je pre nás
        if (!Protocol.Verify(p, secret))
        {
            Log.Warn($"Neplatný podpis od {from} ({p.Dev}) – {p.T} {p.Id}");
            var err = Protocol.Create(MsgType.Error, _s.DeviceUid, _s.DeviceUid, new { @ref = p.Id, code = "BAD_SIGNATURE", message = "Neplatný podpis – synchronizuj účet" }, null);
            await Send(client, err, from);
            return;
        }
        if (Math.Abs(Protocol.Now - p.Ts) > Protocol.MaxClockSkewSec)
        {
            await SendError(client, from, p, "EXPIRED", "Skontroluj čas na zariadeniach", secret);
            return;
        }

        LastClientAt = DateTime.Now;
        LastClientIp = from.Address.ToString();
        CleanupSeen();
        if (_seen.TryGetValue(p.Id, out var cached))
        {
            await client.SendAsync(cached.reply, cached.reply.Length, from); // duplicita – len znova ACK
            return;
        }

        switch (p.T)
        {
            case MsgType.Ping:
            {
                var pong = Protocol.Create(MsgType.Pong, _s.DeviceUid, _s.DeviceUid, new
                {
                    @ref = p.Id, app_version = Updater.CurrentVersion.ToString(3),
                    uptime = (long)(DateTime.UtcNow - _started).TotalSeconds, name = _s.DeviceName,
                }, secret);
                var bytes = Protocol.Serialize(pong);
                _seen[p.Id] = (DateTime.UtcNow, bytes);
                await client.SendAsync(bytes, bytes.Length, from);
                break;
            }
            case MsgType.Exec:
            {
                ExecBody? body = null;
                try { body = JsonSerializer.Deserialize<ExecBody>(p.Body, Protocol.Json); } catch { }
                if (body == null)
                {
                    await SendError(client, from, p, "BAD_BODY", "Neplatné telo EXEC", secret);
                    return;
                }
                var ack = Protocol.Create(MsgType.Ack, _s.DeviceUid, _s.DeviceUid, new { @ref = p.Id, ok = true, queued = body.Actions.Count }, secret);
                var bytes = Protocol.Serialize(ack);
                _seen[p.Id] = (DateTime.UtcNow, bytes);
                await client.SendAsync(bytes, bytes.Length, from);
                var desc = $"EXEC od {from.Address} ({p.Dev}) tlačidlo '{body.ButtonLabel ?? body.ButtonId}' – {body.Actions.Count} akcií";
                Log.Command(desc);
                CommandFile.Write(_s, from.Address.ToString(), p.Dev, body);
                OnCommand?.Invoke(desc);
                await _queue.Writer.WriteAsync((p, body, from));
                break;
            }
            default:
                await SendError(client, from, p, "UNKNOWN_TYPE", p.T, secret);
                break;
        }
    }

    private async Task ExecLoop(CancellationToken ct)
    {
        try
        {
            await foreach (var (p, body, from) in _queue.Reader.ReadAllAsync(ct))
            {
                var res = await _executor.ExecuteAsync(body.Actions);
                var label = body.ButtonLabel ?? body.ButtonId ?? "?";
                if (res.Ok) Log.Command($"OK '{label}': {res.Summary}");
                else Log.Error($"Zlyhalo '{label}': {res.Summary} – {res.Error}");
                OnExecuted?.Invoke(label, res);
                if (_s.SendCommandLogToApi && _s.Token != null)
                {
                    _ = new ApiClient(_s).SendCommandLogAsync(new[]
                    {
                        new { host_uid = _s.DeviceUid, client_uid = p.Dev, button_uid = body.ButtonId,
                              summary = $"{label}: {res.Summary}", ok = res.Ok },
                    });
                }
            }
        }
        catch (OperationCanceledException) { }
    }

    private Task SendError(UdpClient c, IPEndPoint to, Packet p, string code, string msg, string secret)
    {
        Log.Warn($"ERROR {code} pre {to} ({p.T} {p.Id}): {msg}");
        return Send(c, Protocol.Create(MsgType.Error, _s.DeviceUid, _s.DeviceUid, new { @ref = p.Id, code, message = msg, max_v = Protocol.Version }, secret), to);
    }

    private static async Task Send(UdpClient c, Packet p, IPEndPoint to)
    {
        var bytes = Protocol.Serialize(p);
        await c.SendAsync(bytes, bytes.Length, to);
    }

    private void CleanupSeen()
    {
        if (_seen.Count < 512) return;
        var limit = DateTime.UtcNow.AddMinutes(-5);
        foreach (var kv in _seen.Where(k => k.Value.at < limit).ToList()) _seen.TryRemove(kv.Key, out _);
        if (_seen.Count > 1024)
            foreach (var kv in _seen.OrderBy(k => k.Value.at).Take(_seen.Count - 512).ToList()) _seen.TryRemove(kv.Key, out _);
    }

    public static List<string> LocalIps()
    {
        var list = new List<string>();
        try
        {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != OperationalStatus.Up || ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                foreach (var a in ni.GetIPProperties().UnicastAddresses)
                    if (a.Address.AddressFamily == AddressFamily.InterNetwork) list.Add(a.Address.ToString());
            }
        }
        catch { }
        return list;
    }

    public void Dispose() => Stop();
}
