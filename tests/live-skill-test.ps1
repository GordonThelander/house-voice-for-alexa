<#
House Voice for Alexa: live test of the setup script (Windows PowerShell or PowerShell 7).

What it does, in your own Amazon developer account:
  1. Runs setup\create-skill.ps1 to create a throwaway skill called "House Voice Test".
  2. Asks Amazon's skill simulator to "open house voice" on it.
  3. Deletes that test skill again, by the ID the script returned, after checking its name.

What it proves: the setup script works on your computer, and Amazon reaches your hub.
Because the test skill's ID is not the one in your House Voice app, the hub refuses the
request: in the hub's Logs, House Voice shows "refused a request (wrong or missing skill ID)"
at the time this script prints. Alexa's simulator then reports "There was a problem with the
requested skill's response". Both are the expected result.

Usage, from the unzipped folder:
  powershell -ExecutionPolicy Bypass -File .\tests\live-skill-test.ps1
It asks for the address from your House Voice app and does not print it.
Skill IDs and the access token are masked in everything it prints.
#>
param(
    [string]$AskProfile = 'house-voice-test',
    [string]$Endpoint = '',        # leave empty to be asked (the address is then not shown on screen)
    [switch]$UseExistingSignIn     # use a profile already signed in with ask configure, and keep it
)
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $PSScriptRoot
$Ask = @('--yes', '-p', 'ask-cli@2.30.7', 'ask')

function Hide([string]$t) {
    $t = $t -replace 'amzn1\.ask\.skill\.[0-9a-fA-F-]+', 'amzn1.ask.skill.<hidden>'
    $t = $t -replace 'access_token=[0-9a-fA-F-]+', 'access_token=<hidden>'
    $t = $t -replace '/api/[0-9a-fA-F-]{36}/', '/api/<hub>/'
    $t = $t -replace 'amzn1\.ask\.(account|device|person)\.[A-Za-z0-9_-]+', 'amzn1.ask.$1.<hidden>'
    $t = $t -replace 'amzn1\.echo-api\.session\.[0-9a-fA-F-]+', 'amzn1.echo-api.session.<hidden>'
    return $t
}
function AskJson([string[]]$a) {
    $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    try { $o = & npx @Ask @a --profile $AskProfile 2>&1 | ForEach-Object { "$_" } | Out-String } finally { $ErrorActionPreference = $prev }
    $i = $o.IndexOf('{'); if ($i -lt 0) { throw "Amazon's tool gave no answer: $(Hide $o)" }
    return ($o.Substring($i) | ConvertFrom-Json)
}

$e = $Endpoint
if (-not $e) {
    $sec = Read-Host -AsSecureString 'Paste the address from your House Voice app, then press Enter'
    $e = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec))
}
$extra = @('-KeepSignIn'); if ($UseExistingSignIn) { $extra += '-SkipSignIn' }

$sid = $null
try {
    Write-Host "`nCreating the test skill (you will be asked to sign in to Amazon)..."
    $run = & powershell -NoProfile -ExecutionPolicy Bypass -File "$here\setup\create-skill.ps1" -AskProfile $AskProfile @extra -SkillName 'House Voice Test' -Endpoint $e *>&1 | Out-String
    Write-Host (Hide $run)
    $sid = ([regex]::Match($run, 'amzn1\.ask\.skill\.[0-9a-fA-F-]+')).Value
    if (-not $sid) { throw 'The setup script did not return a skill ID.' }
    if ($run -notmatch 'Testing is on') { throw 'The setup script stopped before it finished (see its output above).' }

    $at = Get-Date
    Write-Host "Asking Alexa's simulator to 'open house voice' at $($at.ToString('HH:mm:ss'))..."
    $sim = AskJson @('smapi', 'simulate-skill', '--skill-id', $sid, '--stage', 'development', '--input-content', 'open house voice', '--device-locale', 'en-US', '--session-mode', 'FORCE_NEW_SESSION')
    $deadline = (Get-Date).AddSeconds(60)
    do { Start-Sleep 2; $g = AskJson @('smapi', 'get-skill-simulation', '--skill-id', $sid, '--stage', 'development', '--simulation-id', $sim.id) } while ($g.status -eq 'IN_PROGRESS' -and (Get-Date) -lt $deadline)
    $calls = @($g.result.skillExecutionInfo.invocations).Count
    $said = ($g.result.alexaExecutionInfo.alexaResponses | ForEach-Object { $_.content.caption }) -join ' '
    Write-Host "Simulator: $($g.status). Requests sent to your hub: $calls. Alexa said: $said"
    Write-Host "Now check the hub: Logs, House Voice, a line 'refused a request (wrong or missing skill ID)' at about $($at.ToString('HH:mm:ss'))."
}
finally {
    if ($sid) {
        $name = (AskJson @('smapi', 'get-skill-manifest', '-s', $sid, '-g', 'development')).manifest.publishingInformation.locales.'en-US'.name
        if ($name -eq 'House Voice Test') {
            $prev = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
            try { & npx @Ask smapi delete-skill -s $sid --profile $AskProfile 2>&1 | Out-Null } finally { $ErrorActionPreference = $prev }
            Write-Host 'Test skill deleted.'
        } else { Write-Host "Not deleted: the skill's name is '$name', not 'House Voice Test'. Delete it yourself in the developer console." }
    }
    $e = $null; $sec = $null; $Endpoint = $null
    $cfg = Join-Path $HOME '.ask\cli_config'
    if (-not $UseExistingSignIn -and (Test-Path $cfg)) {
        $j = Get-Content $cfg -Raw | ConvertFrom-Json
        if ($j.profiles.PSObject.Properties.Name -contains $AskProfile) {
            $j.profiles.PSObject.Properties.Remove($AskProfile)
            if (@($j.profiles.PSObject.Properties).Count -eq 0) { Remove-Item $cfg } else { [IO.File]::WriteAllText($cfg, ($j | ConvertTo-Json -Depth 20), (New-Object Text.UTF8Encoding $false)) }
            Write-Host 'Amazon sign-in removed from this computer.'
        }
    }
}
