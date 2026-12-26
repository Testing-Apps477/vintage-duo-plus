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
foreach ($run in 1..3) {
  $g = Start-Process $Program -PassThru -RedirectStandardError "e$run.txt" -RedirectStandardOutput "o$run.txt"
  foreach ($i in 1..24) { Start-Sleep -Milliseconds 500
    $w = Get-Process 'Vintage Duo Plus' -EA SilentlyContinue | ? MainWindowHandle -ne 0 | select -First 1
    if ($w) { $r = New-Object W+R; [void][W]::GetWindowRect($w.MainWindowHandle,[ref]$r); Write-Host "$run.$i $($r.l),$($r.t),$($r.r),$($r.b) style $('{0:x}' -f [W]::GetWindowLong($w.MainWindowHandle,-16)) exited $($g.HasExited)" } else { Write-Host "$run.$i none exited $($g.HasExited)" }
    if ($i -in 6,10,20) { Shot "$run.$i" } }
  if ($w) { [void][W]::SetForegroundWindow($w.MainWindowHandle); [System.Windows.Forms.SendKeys]::SendWait('%{F4}'); Start-Sleep 3 }
  Write-Host "after alt+f4: exited $($g.HasExited) code $($g.ExitCode)"; Get-Content $prefs; Get-Content "e$run.txt","o$run.txt" | select -First 60
  Get-Process 'Vintage Duo Plus' -EA SilentlyContinue | Stop-Process -Force; Start-Sleep 1
}
Get-ChildItem . -Recurse -Filter hs_err* | % { Get-Content $_ -TotalCount 80 }
