using System.Runtime.InteropServices;

namespace StreamDeckHost;

/// <summary>P/Invoke – simulácia klávesnice (SendInput) a systémové volania.</summary>
internal static class Native
{
    [StructLayout(LayoutKind.Sequential)]
    private struct INPUT
    {
        public uint type;
        public InputUnion U;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MOUSEINPUT
    {
        public int dx, dy;
        public uint mouseData, dwFlags, time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KEYBDINPUT
    {
        public ushort wVk, wScan;
        public uint dwFlags, time;
        public IntPtr dwExtraInfo;
    }

    private const uint INPUT_KEYBOARD = 1;
    private const uint KEYEVENTF_EXTENDEDKEY = 0x1;
    private const uint KEYEVENTF_KEYUP = 0x2;
    private const uint KEYEVENTF_UNICODE = 0x4;

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("user32.dll")] public static extern bool LockWorkStation();
    [DllImport("user32.dll")] public static extern bool ExitWindowsEx(uint uFlags, uint dwReason);
    [DllImport("powrprof.dll")] public static extern bool SetSuspendState(bool hibernate, bool forceCritical, bool disableWakeEvent);
    [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr w, IntPtr l);

    private static readonly HashSet<ushort> Extended = new()
    {
        0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B, 0x5C, 0x6F, 0x90, 0xA3, 0xA5,
        0xAD, 0xAE, 0xAF, 0xB0, 0xB1, 0xB2, 0xB3,
    };

    private static INPUT Key(ushort vk, bool up) => new()
    {
        type = INPUT_KEYBOARD,
        U = new InputUnion
        {
            ki = new KEYBDINPUT
            {
                wVk = vk,
                dwFlags = (up ? KEYEVENTF_KEYUP : 0) | (Extended.Contains(vk) ? KEYEVENTF_EXTENDEDKEY : 0),
            },
        },
    };

    public static void KeyPress(ushort vk) => Send(new[] { Key(vk, false), Key(vk, true) });

    /// <summary>Stlačí všetky klávesy postupne a pustí v opačnom poradí.</summary>
    public static void Chord(IReadOnlyList<ushort> vks)
    {
        var list = new List<INPUT>();
        foreach (var vk in vks) list.Add(Key(vk, false));
        for (var i = vks.Count - 1; i >= 0; i--) list.Add(Key(vks[i], true));
        Send(list.ToArray());
    }

    public static void TypeText(string text)
    {
        var list = new List<INPUT>();
        foreach (var ch in text.Replace("\r\n", "\n"))
        {
            if (ch == '\n') { list.Add(Key(0x0D, false)); list.Add(Key(0x0D, true)); continue; }
            list.Add(new INPUT { type = INPUT_KEYBOARD, U = new InputUnion { ki = new KEYBDINPUT { wScan = ch, dwFlags = KEYEVENTF_UNICODE } } });
            list.Add(new INPUT { type = INPUT_KEYBOARD, U = new InputUnion { ki = new KEYBDINPUT { wScan = ch, dwFlags = KEYEVENTF_UNICODE | KEYEVENTF_KEYUP } } });
        }
        // po dávkach, aby sa nezahltil vstup
        foreach (var chunk in list.Chunk(200)) { Send(chunk); Thread.Sleep(5); }
    }

    private static void Send(INPUT[] inputs)
    {
        if (inputs.Length == 0) return;
        var sent = SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<INPUT>());
        if (sent != inputs.Length)
            throw new InvalidOperationException($"SendInput zlyhal (error {Marshal.GetLastWin32Error()}) – aplikácia v popredí môže bežať ako admin");
    }

    public static readonly Dictionary<string, ushort> KeyMap = BuildKeyMap();

    private static Dictionary<string, ushort> BuildKeyMap()
    {
        var m = new Dictionary<string, ushort>(StringComparer.OrdinalIgnoreCase)
        {
            ["CTRL"] = 0x11, ["CONTROL"] = 0x11, ["SHIFT"] = 0x10, ["ALT"] = 0x12, ["WIN"] = 0x5B, ["META"] = 0x5B,
            ["ENTER"] = 0x0D, ["ESC"] = 0x1B, ["ESCAPE"] = 0x1B, ["TAB"] = 0x09, ["SPACE"] = 0x20, ["BACKSPACE"] = 0x08,
            ["DELETE"] = 0x2E, ["DEL"] = 0x2E, ["INSERT"] = 0x2D, ["HOME"] = 0x24, ["END"] = 0x23, ["PAGEUP"] = 0x21,
            ["PAGEDOWN"] = 0x22, ["UP"] = 0x26, ["DOWN"] = 0x28, ["LEFT"] = 0x25, ["RIGHT"] = 0x27,
            ["PRINTSCREEN"] = 0x2C, ["CAPSLOCK"] = 0x14, ["NUMLOCK"] = 0x90, ["SCROLLLOCK"] = 0x91, ["PAUSE"] = 0x13,
            ["PLUS"] = 0xBB, ["MINUS"] = 0xBD, ["COMMA"] = 0xBC, ["PERIOD"] = 0xBE, ["SEMICOLON"] = 0xBA,
            ["SLASH"] = 0xBF, ["BACKSLASH"] = 0xDC, ["QUOTE"] = 0xDE, ["BACKQUOTE"] = 0xC0, ["LBRACKET"] = 0xDB, ["RBRACKET"] = 0xDD,
            ["MULTIPLY"] = 0x6A, ["ADD"] = 0x6B, ["SUBTRACT"] = 0x6D, ["DECIMAL"] = 0x6E, ["DIVIDE"] = 0x6F,
            ["MEDIA_PLAY_PAUSE"] = 0xB3, ["MEDIA_NEXT"] = 0xB0, ["MEDIA_PREV"] = 0xB1, ["MEDIA_STOP"] = 0xB2,
            ["VOLUME_UP"] = 0xAF, ["VOLUME_DOWN"] = 0xAE, ["VOLUME_MUTE"] = 0xAD,
            ["APPS"] = 0x5D, ["MENU"] = 0x5D,
        };
        for (var c = 'A'; c <= 'Z'; c++) m[c.ToString()] = c;
        for (var c = '0'; c <= '9'; c++) m[c.ToString()] = c;
        for (var i = 1; i <= 24; i++) m["F" + i] = (ushort)(0x70 + i - 1);
        for (var i = 0; i <= 9; i++) m["NUM" + i] = (ushort)(0x60 + i);
        return m;
    }
}

/// <summary>Core Audio – nastavenie hlasitosti systému (IAudioEndpointVolume).</summary>
internal static class Audio
{
    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")]
    private class MMDeviceEnumeratorCom { }

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceEnumerator
    {
        int NotImpl1();
        [PreserveSig] int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice ppDevice);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDevice
    {
        [PreserveSig] int Activate(ref Guid iid, int dwClsCtx, IntPtr pActivationParams, [MarshalAs(UnmanagedType.IUnknown)] out object ppInterface);
    }

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioEndpointVolume
    {
        int RegisterControlChangeNotify(IntPtr pNotify);
        int UnregisterControlChangeNotify(IntPtr pNotify);
        int GetChannelCount(out int pnChannelCount);
        int SetMasterVolumeLevel(float fLevelDB, ref Guid pguidEventContext);
        int SetMasterVolumeLevelScalar(float fLevel, ref Guid pguidEventContext);
        int GetMasterVolumeLevel(out float pfLevelDB);
        int GetMasterVolumeLevelScalar(out float pfLevel);
        int SetChannelVolumeLevel(uint nChannel, float fLevelDB, ref Guid pguidEventContext);
        int SetChannelVolumeLevelScalar(uint nChannel, float fLevel, ref Guid pguidEventContext);
        int GetChannelVolumeLevel(uint nChannel, out float pfLevelDB);
        int GetChannelVolumeLevelScalar(uint nChannel, out float pfLevel);
        int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, ref Guid pguidEventContext);
        int GetMute(out bool pbMute);
    }

    private static IAudioEndpointVolume GetVolume()
    {
        var enumerator = (IMMDeviceEnumerator)new MMDeviceEnumeratorCom();
        Marshal.ThrowExceptionForHR(enumerator.GetDefaultAudioEndpoint(0 /*eRender*/, 1 /*eMultimedia*/, out var dev));
        var iid = typeof(IAudioEndpointVolume).GUID;
        Marshal.ThrowExceptionForHR(dev.Activate(ref iid, 23 /*CLSCTX_ALL*/, IntPtr.Zero, out var o));
        return (IAudioEndpointVolume)o;
    }

    public static void SetVolume(int percent)
    {
        var v = GetVolume();
        var g = Guid.Empty;
        v.SetMasterVolumeLevelScalar(Math.Clamp(percent, 0, 100) / 100f, ref g);
        if (percent > 0) v.SetMute(false, ref g);
    }
}
