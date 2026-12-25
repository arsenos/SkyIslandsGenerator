# Types one line in the window of a running server, like you would: server-console.ps1 -TargetPid <java process id> -Text "stop"
param([int]$TargetPid, [string]$Text = "stop")
Add-Type @"
using System;
using System.Runtime.InteropServices;
public static class TS {
  [DllImport("kernel32.dll")] public static extern bool FreeConsole();
  [DllImport("kernel32.dll")] public static extern bool AttachConsole(uint p);
  [DllImport("kernel32.dll", SetLastError=true, CharSet=CharSet.Unicode)]
  public static extern IntPtr CreateFile(string n, uint a, uint s, IntPtr sa, uint c, uint f, IntPtr t);
  [StructLayout(LayoutKind.Explicit, CharSet=CharSet.Unicode)]
  public struct KEY_INPUT_RECORD {
    [FieldOffset(0)] public ushort EventType;
    [FieldOffset(4)] public int bKeyDown;
    [FieldOffset(8)] public ushort wRepeatCount;
    [FieldOffset(10)] public ushort wVirtualKeyCode;
    [FieldOffset(12)] public ushort wVirtualScanCode;
    [FieldOffset(14)] public char UnicodeChar;
    [FieldOffset(16)] public uint dwControlKeyState;
  }
  [DllImport("kernel32.dll", SetLastError=true)]
  public static extern bool WriteConsoleInput(IntPtr h, KEY_INPUT_RECORD[] r, uint n, out uint w);
  public static bool Type(string s) {
    IntPtr h = CreateFile("CONIN$", 0xC0000000, 3, IntPtr.Zero, 3, 0, IntPtr.Zero);
    if (h == new IntPtr(-1)) return false;
    var recs = new KEY_INPUT_RECORD[s.Length * 2];
    for (int i = 0; i < s.Length; i++) {
      char ch = s[i];
      ushort vk = ch == '\r' ? (ushort)0x0D : ch == '-' ? (ushort)0xBD : ch == '_' ? (ushort)0xBD : Char.IsLetterOrDigit(ch) || ch == ' ' ? (ushort)Char.ToUpper(ch) : (ushort)0;
      recs[2*i] = new KEY_INPUT_RECORD { EventType = 1, bKeyDown = 1, wRepeatCount = 1, wVirtualKeyCode = vk, UnicodeChar = ch };
      recs[2*i+1] = new KEY_INPUT_RECORD { EventType = 1, bKeyDown = 0, wRepeatCount = 1, wVirtualKeyCode = vk, UnicodeChar = ch };
    }
    uint w; return WriteConsoleInput(h, recs, (uint)recs.Length, out w);
  }
}
"@
[TS]::FreeConsole() | Out-Null
if (-not [TS]::AttachConsole([uint32]$TargetPid)) { exit 2 }
if (-not [TS]::Type($Text + "`r")) { exit 3 }
exit 0
