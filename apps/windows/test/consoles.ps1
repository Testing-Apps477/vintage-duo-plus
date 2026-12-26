# Starts free test programs for the DS, PS1, N64 and PSP with the built program, on Mesa's OpenGL as the build machine has
# no graphics card. Says how each went and prints a small picture of the screen (a JPEG in base64) into the log.
# $Folder: the built program's folder. $Work: a folder for downloads.
param([string] $Folder, [string] $Work)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing

$Folder = (Resolve-Path $Folder).Path
function Get-File($Url, $Name) { Invoke-WebRequest $Url -OutFile "$Work\$Name" }
New-Item $Work -ItemType Directory -Force | Out-Null
Get-File 'https://github.com/pal1000/mesa-dist-win/releases/download/24.3.4/mesa3d-24.3.4-release-msvc.7z' mesa.7z
Get-File 'https://github.com/JaCzekanski/ps1-tests/releases/download/build-158/tests.zip' ps1.zip
Get-File 'https://raw.githubusercontent.com/hrydgard/pspautotests/master/tests/gpu/triangle/triangle.prx' psp.prx
Get-File 'https://raw.githubusercontent.com/RockPolish/rockwrestler/master/rockwrestler.nds' ds.nds
Get-File 'https://raw.githubusercontent.com/PeterLemon/N64/master/HelloWorld/32BPP/HelloWorldRDP320x240/HelloWorldRDP32BPP320X240.N64' n64.n64
Expand-Archive "$Work\ps1.zip" "$Work\ps1"
7z x "$Work\mesa.7z" "-o$Work\mesa" x64 | Out-Null
python -m pip install --quiet pycdlib
$triangle = (Get-ChildItem "$Work\ps1" -Recurse -Filter animated-triangle.exe)[0].FullName
python "$PSScriptRoot\make_test_disc.py" psx $triangle "$Work\ps1.cue"
python "$PSScriptRoot\make_test_disc.py" psp "$Work\psp.prx" "$Work\psp.iso"

# In place of Windows' own OpenGL, which the program has loaded before it looks anywhere else.
$system = "$env:windir\System32"
takeown /f "$system\opengl32.dll" | Out-Null
icacls "$system\opengl32.dll" /grant "$($env:USERNAME):F" | Out-Null
Rename-Item "$system\opengl32.dll" opengl32-windows.dll
Copy-Item "$Work\mesa\x64\opengl32.dll", "$Work\mesa\x64\libgallium_wgl.dll", "$Work\mesa\x64\libglapi.dll" $system
$env:GALLIUM_DRIVER = 'llvmpipe'
$env:VINTAGE_DUO_HOME = "$Work\home"
$failed = @()
foreach ($rom in 'ds.nds', 'ps1.cue', 'psp.iso', 'n64.n64') {
    $game = Start-Process "$Folder\Vintage Duo Plus.exe" -ArgumentList '--fullscreen', "`"$Work\$rom`"" -PassThru -RedirectStandardError "$Work\$rom.err" -RedirectStandardOutput "$Work\$rom.out"
    Start-Sleep 22
    $screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $picture = New-Object System.Drawing.Bitmap $screen.Width, $screen.Height
    [System.Drawing.Graphics]::FromImage($picture).CopyFromScreen($screen.Location, [System.Drawing.Point]::Empty, $screen.Size)
    $small = New-Object System.Drawing.Bitmap $picture, 320, 240
    $colours = @{}
    for ($x = 40; $x -lt 280; $x += 4) { for ($y = 20; $y -lt 220; $y += 4) { $colours[$small.GetPixel($x, $y).ToArgb()] = 1 } }
    $bytes = New-Object System.IO.MemoryStream
    $small.Save($bytes, [System.Drawing.Imaging.ImageFormat]::Jpeg)
    $ended = $game.HasExited
    Write-Host "$rom : $(if ($ended) { "ended with code $($game.ExitCode)" } else { 'running' }), $($colours.Count) colours"
    Write-Host "PICTURE $rom $([Convert]::ToBase64String($bytes.ToArray()))"
    Get-Content "$Work\$rom.err", "$Work\$rom.out" -ErrorAction SilentlyContinue | Select-Object -First 15 | Write-Host
    Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | ForEach-Object { $_.Modules } | Where-Object { $_.ModuleName -match 'opengl|gallium|vulkan|ppsspp|mupen|swan' } | ForEach-Object { Write-Host "  $($_.FileName)" }
    # The N64 program fills the screen with yellow.
    $right = if ($rom -eq 'n64.n64') { $colours.ContainsKey([System.Drawing.Color]::FromArgb(255, 255, 0).ToArgb()) } else { $colours.Count -ge 40 }
    if ($ended -or -not $right) { $failed += $rom }
    Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | Stop-Process -Force
    Start-Sleep 1
}
if ($failed) { throw "Not right: $failed" }
