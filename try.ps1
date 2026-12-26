param($Program)
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type 'using System;using System.Runtime.InteropServices;public class W{[DllImport("user32.dll")]public static extern bool GetWindowRect(IntPtr h,out R r);[DllImport("user32.dll")]public static extern int GetWindowLong(IntPtr h,int i);[DllImport("user32.dll")]public static extern bool SetForegroundWindow(IntPtr h);public struct R{public int l,t,r,b;}}'
$env:VINTAGE_DUO_HOME = "$env:RUNNER_TEMP\home"
New-Item "$env:VINTAGE_DUO_HOME\settings" -ItemType Directory -Force | Out-Null
$prefs = "$env:VINTAGE_DUO_HOME\settings\windows.json"
'{"library.fullscreen":true,"games.fullscreen":true}' | Set-Content $prefs
function Shot($n) {
  $b=[System.Windows.Forms.Screen]::PrimaryScreen.Bounds; $p=New-Object System.Drawing.Bitmap $b.Width,$b.Height
  [System.Drawing.Graphics]::FromImage($p).CopyFromScreen(0,0,0,0,$b.Size); $s=New-Object System.Drawing.Bitmap $p,512,384
  $m=New-Object IO.MemoryStream; $s.Save($m,[System.Drawing.Imaging.ImageFormat]::Jpeg); Write-Host "PICTURE $n $([Convert]::ToBase64String($m.ToArray()))" }
function Look($n) { 
  $script:w = Get-Process 'Vintage Duo Plus' -EA SilentlyContinue | ? MainWindowHandle -ne 0 | select -First 1
  if ($w) { $r = New-Object W+R; [void][W]::GetWindowRect($w.MainWindowHandle,[ref]$r); Write-Host "$n. $($r.l),$($r.t),$($r.r),$($r.b) style $('{0:x}' -f [W]::GetWindowLong($w.MainWindowHandle,-16))" } else { Write-Host "$n. none" }
  Shot $n }
function Keys($k) { [void][W]::SetForegroundWindow($w.MainWindowHandle); [System.Windows.Forms.SendKeys]::SendWait($k); Start-Sleep 2 }
foreach ($run in 1..4) {
  $a = @{}; if ($run -eq 3) { $a = @{ArgumentList = "`"$PWD\game.nes`""} }
  if ($run -eq 4) { '{"library.fullscreen":true,"library.opening":true}' | Set-Content $prefs }
  $g = Start-Process $Program -PassThru -RedirectStandardError "e$run.txt" -RedirectStandardOutput "o$run.txt" @a
  Start-Sleep 9; Look "$run.1-start"
  Keys '{F11}'; Look "$run.2-f11"
  Keys '{F11}'; Look "$run.3-f11"
  Keys '%{F4}'
  Write-Host "after alt+f4: exited $($g.HasExited) code $($g.ExitCode)"; Get-Content $prefs; Get-Content "e$run.txt","o$run.txt" | select -First 40
  Get-Process 'Vintage Duo Plus' -EA SilentlyContinue | Stop-Process -Force; Start-Sleep 1
}
