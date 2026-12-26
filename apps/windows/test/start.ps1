# Starts the built program with the test game, takes a picture of the screen, closes the window and checks that the
# program ended with it. $Program: the .exe, $Rom: the game, $Picture: where the picture goes.
param([string] $Program, [string] $Rom, [string] $Picture)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing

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
