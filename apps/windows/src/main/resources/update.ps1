# Puts a downloaded version in place of the running one and starts it. The program runs this and then closes.
# $Folder: where the program is. $Download: the installer's package, or the zip for a copy that runs without installing.
param([string] $Folder, [string] $Download)
$ErrorActionPreference = 'Stop'
$program = Join-Path $Folder 'Vintage Duo Plus.exe'
$work = Split-Path $Download
# Tells the program that this runs, so it can close.
Set-Content (Join-Path $work 'started') ''
try {
    foreach ($i in 1..60) {
        if (-not (Get-Process 'Vintage Duo Plus' -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $program })) { break }
        Start-Sleep -Milliseconds 500
    }
    if ($Download -like '*.msi') {
        # The folder is named, as an installer doesn't know which one was picked the last time.
        $setup = Start-Process msiexec.exe -ArgumentList "/i `"$Download`" /passive /norestart INSTALLDIR=`"$Folder`"" -Wait -PassThru
        if ($setup.ExitCode -notin 0, 3010) { throw "The installer ended with $($setup.ExitCode)" }
    } else {
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $new = Join-Path $work 'new'
        if (Test-Path $new) { Remove-Item $new -Recurse -Force }
        [System.IO.Compression.ZipFile]::ExtractToDirectory($Download, $new)
        # Only what the program came with is replaced. Anything else in the folder stays.
        $parts = Get-ChildItem (Join-Path $new 'Vintage Duo Plus')
        $old = Join-Path $Folder 'old version'
        if (Test-Path $old) { Remove-Item $old -Recurse -Force }
        New-Item $old -ItemType Directory | Out-Null
        try {
            foreach ($part in $parts) {
                $there = Join-Path $Folder $part.Name
                if (Test-Path $there) { Move-Item $there $old }
                Copy-Item $part.FullName $there -Recurse
            }
        } catch {
            foreach ($part in Get-ChildItem $old) {
                $there = Join-Path $Folder $part.Name
                if (Test-Path $there) { Remove-Item $there -Recurse -Force }
                Move-Item $part.FullName $there
            }
            throw
        } finally {
            Remove-Item $old, $new -Recurse -Force -ErrorAction SilentlyContinue
        }
    }
    Remove-Item $Download -ErrorAction SilentlyContinue
} catch {
    Set-Content (Join-Path $work 'problem.txt') "$_"
}
if (Test-Path $program) { Start-Process $program -WorkingDirectory $Folder }
