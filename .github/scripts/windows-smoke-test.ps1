# Essai du paquet Windows sur un vrai Windows (CI) : ligne de commande, puis fenêtre ouverte et refermée.
# Usage : windows-smoke-test.ps1 <Hydrogenoid-…-windows-x64.zip>   (capture et journal dans build/windows/)
param([Parameter(Mandatory)][string]$Zip)
$ErrorActionPreference = 'Stop'
$out = (New-Item -ItemType Directory -Force 'build/windows').FullName
$dir = Join-Path $env:RUNNER_TEMP 'Dossier été'
Expand-Archive $Zip -DestinationPath $dir
$app = Join-Path $dir 'Hydrogenoid'

function Invoke-Cli {
    & "$app\runtime\bin\java.exe" '-Dfile.encoding=UTF-8' "-Dcompose.application.resources.dir=$app\resources" `
        -cp "$app\app\*" org.hydrogenoid.desktop.MainKt @args
    if ($LASTEXITCODE -ne 0) { throw "« $args » : code $LASTEXITCODE" }
}
Write-Host '== Ligne de commande'
Invoke-Cli --version
Invoke-Cli --selftest
Invoke-Cli --render "$app\resources\demos\Demo Hydrogenoid.h2song" "$out\démo.wav"

# La ligne de commande ne charge pas l'interface : seule la fenêtre montre qu'elle est complète.
Write-Host '== Fenêtre, par le lanceur Hydrogenoid.bat'
Start-Process "$app\Hydrogenoid.bat"
$window = $null
foreach ($i in 1..60) {
    Start-Sleep 1
    $window = Get-Process javaw -ErrorAction SilentlyContinue | Where-Object MainWindowTitle -Like 'Hydrogenoid*' | Select-Object -First 1
    if ($window) { break }
}
if ($window) {
    $null = $window.Handle   # garde le code de sortie lisible
    Write-Host "fenêtre « $($window.MainWindowTitle) » après $i s"
    Start-Sleep 8
    Add-Type -AssemblyName System.Windows.Forms, System.Drawing
    $screen = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $image = [System.Drawing.Bitmap]::new($screen.Width, $screen.Height)
    [System.Drawing.Graphics]::FromImage($image).CopyFromScreen($screen.Location, [System.Drawing.Point]::Empty, $screen.Size)
    $image.Save("$out\fenetre.png")
    $null = $window.CloseMainWindow()
    $closed = $window.WaitForExit(20000)
}
$log = Get-ChildItem "$env:APPDATA\Hydrogenoid\logs\*.log" -ErrorAction SilentlyContinue | Sort-Object Name | Select-Object -Last 1
if ($log) { Copy-Item $log "$out\session.log"; Get-Content $log -Encoding utf8 | Write-Host }

if (-not $window) { throw "la fenêtre ne s'est pas ouverte" }
if (-not $closed) { throw 'le programme ne se termine pas après la fermeture de la fenêtre' }
if ($window.ExitCode -ne 0) { throw "code de sortie $($window.ExitCode)" }
# (Pas de carte son sur la machine de la CI : les erreurs « audio » sont normales.)
if (Select-String $log -Pattern 'ERREUR\s+(app|crash)' -Encoding utf8) { throw "erreur de l'interface (voir le journal)" }
if (-not (Select-String $log -Pattern 'fermeture normale' -Encoding utf8)) { throw 'pas de fermeture normale au journal' }
Write-Host '== Résultat : OK'
