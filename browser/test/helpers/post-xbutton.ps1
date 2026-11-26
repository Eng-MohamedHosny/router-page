# Posts a mouse side-button click to a window of the app under test: the messages Windows queues for a real
# one, without moving the user's cursor. Client coordinates in physical pixels.
param([long]$Hwnd, [ValidateSet('back', 'forward')][string]$Button, [int]$X, [int]$Y)
Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class Post {
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint message, IntPtr w, IntPtr l);
}
'@
$h = [IntPtr]$Hwnd
$b = if ($Button -eq 'back') { 1 } else { 2 }
$down = if ($b -eq 1) { 0x20 } else { 0x40 }
$point = [IntPtr](($Y -shl 16) -bor ($X -band 0xFFFF))
[void][Post]::PostMessage($h, 0x200, [IntPtr]0, $point)                          # WM_MOUSEMOVE
[void][Post]::PostMessage($h, 0x20B, [IntPtr](($b -shl 16) -bor $down), $point)  # WM_XBUTTONDOWN
[void][Post]::PostMessage($h, 0x20C, [IntPtr]($b -shl 16), $point)               # WM_XBUTTONUP
