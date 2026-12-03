using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace StreamDeckHost;

/// <summary>Implementácia UDP protokolu – pozri docs/PROTOCOL.md.</summary>
public static class Protocol
{
    public const int Version = 1;
    public const int DefaultCommandPort = 51234;
    public const int DiscoveryPort = 51235;
    public const int MaxPacket = 60000;
    public const int MaxClockSkewSec = 60;

    public static long Now => DateTimeOffset.UtcNow.ToUnixTimeSeconds();

    public static string NewId() => Convert.ToHexString(RandomNumberGenerator.GetBytes(8)).ToLowerInvariant();

    public static string SigningString(Packet p) =>
        $"{p.V}|{p.T}|{p.Id}|{p.Ts}|{p.Dev}|{p.Host}|{p.Body}";

    public static string Sign(Packet p, string secretB64)
    {
        using var h = new HMACSHA256(Convert.FromBase64String(secretB64));
        return Convert.ToBase64String(h.ComputeHash(Encoding.UTF8.GetBytes(SigningString(p))));
    }

    public static bool Verify(Packet p, string secretB64)
    {
        if (string.IsNullOrEmpty(p.Sig)) return false;
        byte[] given;
        try { given = Convert.FromBase64String(p.Sig); } catch { return false; }
        using var h = new HMACSHA256(Convert.FromBase64String(secretB64));
        var expected = h.ComputeHash(Encoding.UTF8.GetBytes(SigningString(p)));
        return CryptographicOperations.FixedTimeEquals(expected, given);
    }

    public static readonly JsonSerializerOptions Json = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.SnakeCaseLower,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    };

    public static Packet? Parse(byte[] data)
    {
        if (data.Length > MaxPacket) return null;
        try { return JsonSerializer.Deserialize<Packet>(data, Json); }
        catch { return null; }
    }

    public static byte[] Serialize(Packet p) => JsonSerializer.SerializeToUtf8Bytes(p, Json);

    public static Packet Create(string type, string dev, string host, object body, string? secret)
    {
        var p = new Packet
        {
            V = Version, T = type, Id = NewId(), Ts = Now, Dev = dev, Host = host,
            Body = JsonSerializer.Serialize(body, Json),
        };
        if (secret != null) p.Sig = Sign(p, secret);
        return p;
    }
}

public class Packet
{
    public int V { get; set; }
    public string T { get; set; } = "";
    public string Id { get; set; } = "";
    public long Ts { get; set; }
    public string Dev { get; set; } = "";
    public string Host { get; set; } = "";
    public string Body { get; set; } = "{}";
    public string? Sig { get; set; }
}

public static class MsgType
{
    public const string Discover = "DISCOVER";
    public const string DiscoverReply = "DISCOVER_REPLY";
    public const string Ping = "PING";
    public const string Pong = "PONG";
    public const string Exec = "EXEC";
    public const string Ack = "ACK";
    public const string Error = "ERROR";
}

public class ExecBody
{
    public string? ButtonId { get; set; }
    public string? ButtonLabel { get; set; }
    public List<JsonElement> Actions { get; set; } = new();
}
