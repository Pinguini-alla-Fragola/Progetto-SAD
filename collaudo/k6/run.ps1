# Uso: .\run.ps1 smoke|qs03|carico|stress|utenti|tutti|connessioni|spike|breakpoint|soak|pulizia
# Equivalente PowerShell di run.sh. Le variabili gia' presenti nell'ambiente prevalgono su .env.
param([string]$Profilo = 'smoke')
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Test-Path .env)) { throw 'Copia .env.example in .env e compilalo.' }
if (-not (Get-Command k6 -ErrorAction SilentlyContinue)) { throw 'k6 non trovato nel PATH (winget install k6).' }

foreach ($riga in Get-Content .env) {
    if ($riga -match '^\s*#' -or $riga -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { continue }
    $nome = $Matches[1]; $valore = $Matches[2].Trim().Trim("'").Trim('"')
    if (-not (Test-Path "Env:$nome")) { Set-Item "Env:$nome" $valore }
}
$env:PROFILO = $Profilo
# Ambiente esplicito e isolato: nessun valore predefinito, mai la demo condivisa (controllo prima di ogni richiesta).
if (-not $env:BASE_URL) { throw 'Manca BASE_URL: indica l''ambiente di collaudo ISOLATO nel .env. Nessuna richiesta inviata.' }
if ($env:BASE_URL.ToLower().Contains('demo.picus.strawberrypenguin.it')) {
    # Unica eccezione sulla demo: smoke di verifica in sola lettura, richiesto in modo esplicito.
    if ($env:DEMO_SOLO_SMOKE -ne '1' -or $Profilo -ne 'smoke' -or $env:SCRITTURE -eq '1' -or $env:ABILITA_RETTIFICHE -eq '1' -or $env:ACCOUNT_ESTESI -eq '1') {
        throw 'BASE_URL punta alla demo condivisa: prove di carico vietate. Sulla demo solo DEMO_SOLO_SMOKE=1 con il profilo smoke, senza SCRITTURE, ABILITA_RETTIFICHE e ACCOUNT_ESTESI. Nessuna richiesta inviata.'
    }
}

if ($Profilo -eq 'pulizia') { k6 run pulizia.js; exit $LASTEXITCODE }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$env:RISULTATI = "risultati/$stamp-$Profilo"
New-Item -ItemType Directory -Force $env:RISULTATI | Out-Null
$env:K6_WEB_DASHBOARD = 'true'
$env:K6_WEB_DASHBOARD_EXPORT = "$($env:RISULTATI)/andamento.html"

$sonda = $null
if ($env:BROWSER -eq '1' -and $Profilo -ne 'smoke') {
    $env:K6_WEB_DASHBOARD = 'false'
    $sonda = Start-Process k6 -ArgumentList 'run', '--summary-export', "$($env:RISULTATI)/browser.json", 'sonda-browser.js' `
        -RedirectStandardOutput "$($env:RISULTATI)/browser.log" -RedirectStandardError "$($env:RISULTATI)/browser.err" -PassThru -NoNewWindow
    $null = $sonda.Handle
    $env:K6_WEB_DASHBOARD = 'true'
}

k6 run main.js
$esito = $LASTEXITCODE
if ($sonda) {
    Write-Host 'Attendo la sonda browser...'
    $sonda.WaitForExit()
    $esitoSonda = $sonda.ExitCode
    if ($null -ne $esitoSonda -and $esitoSonda -ne 0) {
        Write-Host "Sonda browser: soglie non rispettate (codice $esitoSonda, vedi browser.log)."
        if ($esito -eq 0) {
            $esito = $esitoSonda
        }
    }
}
Write-Host "Risultati in $($env:RISULTATI)"
exit $esito
