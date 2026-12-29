# Starts the built program with the test game, takes a picture of the screen, closes the window and checks that the
# program ended with it. $Program: the .exe, $Rom: the game, $Picture: where the picture goes.
param([string] $Program, [string] $Rom, [string] $Picture)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing

# Auto HDR: the program adds its choice to the ones Windows has for it.
$choices = 'HKCU:\Software\Microsoft\DirectX\UserGpuPreferences'
$Program = (Resolve-Path $Program).Path
if (-not (Test-Path $choices)) { $null = New-Item $choices -Force }
Set-ItemProperty $choices $Program 'GpuPreference=2;'

$game = Start-Process $Program -ArgumentList '--fullscreen', "`"$Rom`"" -PassThru
$window = $null
foreach ($i in 1..60) {
    Start-Sleep 1
    if ($game.HasExited) { throw "The program ended by itself with code $($game.ExitCode)" }
    $window = Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1
    if ($window) { break }
}
if (-not $window) { throw 'No window opened' }
Start-Sleep 8

$screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
$bitmap = New-Object System.Drawing.Bitmap $screen.Width, $screen.Height
[System.Drawing.Graphics]::FromImage($bitmap).CopyFromScreen($screen.Location, [System.Drawing.Point]::Empty, $screen.Size)
$bitmap.Save($Picture)
$middle = $bitmap.GetPixel([int] ($screen.Width / 2), [int] ($screen.Height / 2))
Write-Host "Window '$($window.MainWindowTitle)', the middle of the screen is $middle"
if ($middle.G -lt 120 -or $middle.R -gt $middle.G -or $middle.B -gt $middle.G) { throw "The game isn't on the screen" }

$null = $window.CloseMainWindow()
if (-not $game.WaitForExit(15000)) { throw 'The program kept running after its window closed' }
Write-Host 'The program ended with the game'
$choice = (Get-Item $choices).GetValue($Program)
$own = Get-ItemProperty 'HKCU:\Software\Microsoft\Direct3D\VintageDuoPlus'
if ($choice -ne 'GpuPreference=2;AutoHDREnable=2097;' -or $own.Name -ne 'Vintage Duo Plus.exe' -or $own.D3DBehaviors -ne 'BufferUpgradeOverride=1') { throw "Auto HDR isn't set: $choice, $own" }
# Turned off in Windows' own settings, it stays off.
Set-ItemProperty $choices $Program 'GpuPreference=2;AutoHDREnable=2096;'

# The library opening in full screen: no frame, and as big as the screen. Then Alt+F4, and the same again.
Add-Type 'using System; using System.Runtime.InteropServices; public class Win { public struct Box { public int Left, Top, Right, Bottom; }
    [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr window, out Box box);
    [DllImport("user32.dll")] public static extern int GetWindowLong(IntPtr window, int index);
    [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr window); }'
New-Item "$env:VINTAGE_DUO_HOME\settings" -ItemType Directory -Force | Out-Null
Set-Content "$env:VINTAGE_DUO_HOME\settings\windows.json" '{"library.fullscreen": true}'
foreach ($time in 'first', 'second') {
    $library = Start-Process $Program -PassThru
    Start-Sleep 12
    $window = Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1
    if (-not $window) { throw "The library did not open the $time time" }
    $box = New-Object Win+Box
    $null = [Win]::GetWindowRect($window.MainWindowHandle, [ref] $box)
    $framed = [Win]::GetWindowLong($window.MainWindowHandle, -16) -band 0xC00000
    if ($framed -or $box.Left -or $box.Top -or $box.Right -ne $screen.Width -or $box.Bottom -ne $screen.Height) { throw "The library isn't in full screen: $($box.Left) $($box.Top) $($box.Right) $($box.Bottom), frame $framed" }
    $null = [Win]::SetForegroundWindow($window.MainWindowHandle)
    [System.Windows.Forms.SendKeys]::SendWait('%{F4}')
    if (-not $library.WaitForExit(15000)) { throw 'The library kept running after Alt+F4' }
}
Write-Host 'The library opens in full screen every time'
$choice = (Get-Item $choices).GetValue($Program)
if ($choice -ne 'GpuPreference=2;AutoHDREnable=2096;' -or (Get-ItemProperty 'HKCU:\Software\Microsoft\Direct3D\VintageDuoPlus').D3DBehaviors) { throw "Auto HDR came back on: $choice" }
Write-Host 'Auto HDR follows the choice in Windows'
