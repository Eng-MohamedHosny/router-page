# Posts a left-button drag to a window of the app under test: real window messages, so Chromium routes
# them across the window's views as it does for the mouse, without moving the user's cursor.
# Client coordinates in physical pixels.
param([long]$Hwnd, [int]$X, [int]$Y, [int]$ToX, [int]$ToY)
Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class Post {
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint message, IntPtr w, IntPtr l);
}
'@
$h = [IntPtr]$Hwnd
function Point([int]$px, [int]$py) { [IntPtr](($py -shl 16) -bor ($px -band 0xFFFF)) }
function Send([uint32]$message, [int]$buttons, [int]$px, [int]$py) {
  [void][Post]::PostMessage($h, $message, [IntPtr]$buttons, (Point $px $py))
  Start-Sleep -Milliseconds 40
}
Send 0x200 0 $X $Y          # WM_MOUSEMOVE
Send 0x201 1 $X $Y          # WM_LBUTTONDOWN
for ($i = 1; $i -le 10; $i++) { Send 0x200 1 ([int]($X + ($ToX - $X) * $i / 10)) ([int]($Y + ($ToY - $Y) * $i / 10)) }
Start-Sleep -Milliseconds 300
Send 0x202 0 $ToX $ToY      # WM_LBUTTONUP
