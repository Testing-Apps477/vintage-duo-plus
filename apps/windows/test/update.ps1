# Updates the released version to the one just built, as Settings > About does after its download: once installed and once
# from the zip. $New: the folder with the new downloads, $Version: their version, $Work: a folder for this.
param([string] $New, [string] $Version, [string] $Work)
$ErrorActionPreference = 'Stop'
$New = (Resolve-Path $New).Path
New-Item "$Work\old" -ItemType Directory -Force | Out-Null
$env:VINTAGE_DUO_HOME = "$Work\hôme folder"
$tag = gh release list --limit 30 --json tagName --jq '[.[].tagName|select(startswith("vintage-ss-full-"))][]' | Where-Object {
    (gh release view $_ --json assets --jq '.assets[].name') -contains 'Vintage-Duo-Plus-Windows-Setup.exe' } | Select-Object -First 1
if ((gh release view $tag --json assets --jq '.assets[].label') -contains "Vintage-Duo-Plus-Windows-Setup.exe ($Version)") {
    Write-Host "$Version is the released version already"
    exit 0
}
gh release download $tag --pattern 'Vintage-Duo-Plus-Windows*' --dir "$Work\old"

function Get-Version($Folder) { [regex]::Match((Get-Content "$Folder\app\Vintage Duo Plus.cfg" -Raw), 'app-version=([\d.]+)').Groups[1].Value }

# The program's own code does it, with the classes of the new version.
function Start-Update($What, $File) {
    & "$env:JAVA_HOME\bin\java.exe" @args -cp "$Work\classes\Vintage Duo Plus\app\*" "$PSScriptRoot\Update.java" $What $File
    if ($LASTEXITCODE) { throw "Update.java failed for $What" }
}

function Test-Update($Folder, $File) {
    $from = Get-Version $Folder
    if (-not $from -or $from -eq $Version) { throw "The old version in $Folder is '$from'" }
    $copy = "$env:VINTAGE_DUO_HOME\update\$(Split-Path $File -Leaf)"
    New-Item (Split-Path $copy) -ItemType Directory -Force | Out-Null
    Copy-Item $File $copy
    Start-Update $Version $copy "-Djpackage.app-path=$Folder\Vintage Duo Plus.exe" "-Djpackage.app-version=$from"
    Write-Host 'The update runs'
    foreach ($i in 1..120) {
        Start-Sleep 1
        $window = Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1
        if ($window) { break }
    }
    Get-ChildItem "$env:VINTAGE_DUO_HOME\update" -ErrorAction SilentlyContinue | Where-Object Extension -eq '.txt' | ForEach-Object { Write-Host "$($_.Name): $(Get-Content $_ -Raw)" }
    if (-not $window) { throw 'The new version did not open' }
    if ($window.Path -ne "$Folder\Vintage Duo Plus.exe") { throw "It opened from $($window.Path)" }
    $now = Get-Version $Folder
    if ($now -ne $Version) { throw "The version is still $now" }
    Start-Sleep 5
    if (Test-Path "$env:VINTAGE_DUO_HOME\update\started") { throw 'The new version did not notice that it was updated' }
    Get-Process 'Vintage Duo Plus' | Stop-Process -Force
    Start-Sleep 2
    Write-Host "Updated $from to $now in $Folder"
}

$installed = "$Work\Prógrams\Vintage Duo Plus"
Expand-Archive "$New\Vintage-Duo-Plus-Windows.zip" "$Work\classes"
$package = Start-Update msi "$Work\old\Vintage-Duo-Plus-Windows-Setup.exe"
$setup = Start-Process msiexec.exe -ArgumentList "/i `"$package`" /qn INSTALLDIR=`"$installed`"" -Wait -PassThru
if ($setup.ExitCode) { throw "The old installer ended with $($setup.ExitCode)" }
Test-Update $installed "$New\Vintage-Duo-Plus-Windows-Setup.exe"
if (Test-Path "$env:LOCALAPPDATA\Vintage Duo Plus\Vintage Duo Plus.exe") { throw 'It was installed a second time' }

Expand-Archive "$Work\old\Vintage-Duo-Plus-Windows.zip" "$Work\zip"
$folder = "$Work\zip\Vintage Duo Plus"
Set-Content "$folder\my notes.txt" 'mine'
Test-Update $folder "$New\Vintage-Duo-Plus-Windows.zip"
if (-not (Test-Path "$folder\my notes.txt") -or -not (Test-Path "$folder\portable.txt") -or (Test-Path "$folder\old version")) { throw 'The folder is not as it should be' }
