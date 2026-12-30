<#
House Voice for Alexa: creates your private Alexa skill, with no developer console screens.

Run it in PowerShell from the folder you downloaded:
    powershell -ExecutionPolicy Bypass -File .\setup\create-skill.ps1

It needs Node.js (https://nodejs.org, the LTS version). It runs Amazon's own Alexa Skills Kit
command-line tool (ask-cli, pinned to version 2.30.7) through npx, so nothing is installed for good.

What it does, in order:
  1. Opens Amazon's sign-in page in your normal web browser. You sign in yourself.
  2. Asks for the address shown in the House Voice app on your hub.
  3. Creates the skill "House Voice" in your Amazon developer account, in development only.
  4. Loads the skill's words (English: AU, GB, US, CA, IN), sets the address, turns on testing.
  5. Prints the Skill ID for you to paste into the House Voice app.
  6. Removes the Amazon sign-in it stored on this computer (unless you pass -KeepSignIn).
#>
param(
    [string]$AskProfile = 'house-voice',
    [string]$Endpoint = '',
    [string]$SkillName = 'House Voice',
    [switch]$SkipSignIn,
    [switch]$KeepSignIn
)
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $PSScriptRoot
$AskPkg = 'ask-cli@2.30.7'

function Invoke-Ask {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$AskArgs)
    # Windows PowerShell 5.1 turns any text Amazon's tool writes to stderr (even a warning) into a
    # stopping error when ErrorActionPreference is Stop, so relax it for this call and judge by exit code.
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { $out = & npx --yes -p $AskPkg ask @AskArgs --profile $AskProfile 2>&1 | ForEach-Object { "$_" } | Out-String }
    finally { $ErrorActionPreference = $prev }
    if ($LASTEXITCODE -ne 0) { throw "Amazon's tool failed: ask $($AskArgs[0..1] -join ' ')`n$out" }
    return $out
}
function Get-Json([string]$text) {
    $start = $text.IndexOf('{')
    if ($start -lt 0) { throw "Expected JSON from Amazon's tool, got:`n$text" }
    return ($text.Substring($start) | ConvertFrom-Json)
}
function Wait-Status([string]$sid, [string]$resource, [scriptblock]$pick) {
    $deadline = (Get-Date).AddMinutes(3)
    do {
        Start-Sleep -Seconds 3
        $s = Get-Json (Invoke-Ask smapi get-skill-status --skill-id $sid --resource $resource)
        $status = & $pick $s
    } while ($status -eq 'IN_PROGRESS' -and (Get-Date) -lt $deadline)
    if ($status -ne 'SUCCEEDED') { throw "Amazon reported '$status' for $resource." }
}

if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
    Write-Host 'Node.js is not installed. Install the LTS version from https://nodejs.org, open a new PowerShell window and run this again.' -ForegroundColor Red
    exit 1
}

Write-Host ''
Write-Host 'House Voice for Alexa: skill setup' -ForegroundColor Cyan
Write-Host '-----------------------------------'

# 1. Sign in
if (-not $SkipSignIn) {
    Write-Host ''
    Write-Host 'Step 1 of 5. Sign in to Amazon.' -ForegroundColor Cyan
    Write-Host 'Your web browser will open at Amazon. Sign in with the SAME Amazon account as your Alexa app,'
    Write-Host 'and press Allow. Then come back to this window.'
    Write-Host 'When it asks "Do you want to link your AWS account", type n and press Enter.'
    Write-Host '(The first run downloads Amazon''s tool, which can take a minute.)'
    Write-Host ''
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { & npx --yes -p $AskPkg ask configure --profile $AskProfile } finally { $ErrorActionPreference = $prev }
    if ($LASTEXITCODE -ne 0) { Write-Host 'Sign-in did not finish. Run this again.' -ForegroundColor Red; exit 1 }
}

# 2. The hub's address
Write-Host ''
Write-Host 'Step 2 of 5. Paste the address from your hub.' -ForegroundColor Cyan
Write-Host 'On the hub: Apps, House Voice. Copy the long address in the box at the top'
Write-Host '(it starts https://cloud.hubitat.com/api/ and contains access_token=).'
$endpoint = $Endpoint.Trim()
if ($endpoint) { $ok = $true } else { $ok = $false }
while (-not $ok) {
    $endpoint = (Read-Host 'Address').Trim()
    $ok = $endpoint -match '^https://cloud\.hubitat\.com/api/[0-9a-fA-F-]{36}/apps/\d+/alexa\?access_token=[0-9a-fA-F-]{36}$'
    if (-not $ok) { Write-Host 'That is not the House Voice address. Copy the whole box and paste it again.' -ForegroundColor Yellow }
}
if ($endpoint -notmatch '^https://cloud\.hubitat\.com/api/[0-9a-fA-F-]{36}/apps/\d+/alexa\?access_token=[0-9a-fA-F-]{36}$') { throw 'The -Endpoint value is not a House Voice address.' }

# 3. Create the skill
Write-Host ''
Write-Host 'Step 3 of 5. Creating the skill in your Amazon developer account...' -ForegroundColor Cyan
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("house-voice-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
    $manifest = Get-Content (Join-Path $here 'skill\skill.json') -Raw | ConvertFrom-Json
    $manifest.manifest.apis.custom.endpoint.uri = $endpoint
    foreach ($loc in $manifest.manifest.publishingInformation.locales.PSObject.Properties) { $loc.Value.name = $SkillName }
    $mfile = Join-Path $tmp 'skill.json'
    [IO.File]::WriteAllText($mfile, ($manifest | ConvertTo-Json -Depth 20), (New-Object Text.UTF8Encoding $false))
    $created = Get-Json (Invoke-Ask smapi create-skill-for-vendor --manifest "file:$mfile")
    $sid = $created.skillId
    if (-not $sid) { throw 'Amazon did not return a Skill ID.' }
    Wait-Status $sid 'manifest' { param($s) $s.manifest.lastUpdateRequest.status }
    Write-Host 'Skill created.'

    # 4. Words, testing
    Write-Host ''
    Write-Host 'Step 4 of 5. Loading the skill''s words and turning on testing...' -ForegroundColor Cyan
    $model = Join-Path $here 'skill\interactionModels\model.json'
    $locales = @($manifest.manifest.publishingInformation.locales.PSObject.Properties.Name)
    foreach ($l in $locales) {
        Invoke-Ask smapi set-interaction-model --skill-id $sid --stage development --locale $l --interaction-model "file:$model" | Out-Null
    }
    Wait-Status $sid 'interactionModel' { param($s)
        $all = @($s.interactionModel.PSObject.Properties | ForEach-Object { $_.Value.lastUpdateRequest.status })
        if ($all -contains 'FAILED') { 'FAILED' } elseif ($all -contains 'IN_PROGRESS') { 'IN_PROGRESS' } else { 'SUCCEEDED' } }
    Invoke-Ask smapi set-skill-enablement --skill-id $sid --stage development | Out-Null
    Write-Host "Words loaded for $($locales -join ', '). Testing is on."

    # 5. Skill ID
    Write-Host ''
    Write-Host 'Step 5 of 5. Paste this Skill ID into the House Voice app on your hub, then press Done:' -ForegroundColor Cyan
    Write-Host ''
    Write-Host "    $sid" -ForegroundColor Green
    Write-Host ''
}
finally {
    Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
    if (-not $KeepSignIn) {
        $cfg = Join-Path $HOME '.ask\cli_config'
        if (Test-Path $cfg) {
            $c = Get-Content $cfg -Raw | ConvertFrom-Json
            if ($c.profiles.PSObject.Properties.Name -contains $AskProfile) {
                $c.profiles.PSObject.Properties.Remove($AskProfile)
                if (@($c.profiles.PSObject.Properties).Count -eq 0) { Remove-Item $cfg -Force }
                else { [IO.File]::WriteAllText($cfg, ($c | ConvertTo-Json -Depth 20), (New-Object Text.UTF8Encoding $false)) }
                Write-Host "Removed the Amazon sign-in this script stored on this computer (profile '$AskProfile')."
            }
        }
    }
}
Write-Host 'Done. Next: section 3 of the guide (link Hubitat''s skill and make one routine per speaker).'
