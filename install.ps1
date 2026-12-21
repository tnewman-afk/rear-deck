<#
  Installs Rear Deck on a connected phone, with the rear ChatGPT screen ready to use.
  -Check  only reports what is and isn't in place; it changes nothing.
#>
param([switch]$Check)

$TestedChatGpt = '1.2026.349'
$ChatGpt = 'com.openai.chatgpt'
$Shizuku = 'moe.shizuku.privileged.api'

function Say($mark, $text) { Write-Host "  [$mark] $text" }

$adb = (Get-Command adb -ErrorAction SilentlyContinue).Source
if (-not $adb) { $adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" }
if (-not (Test-Path $adb)) {
    Write-Host 'adb was not found. Install Android platform-tools: https://developer.android.com/tools/releases/platform-tools'
    exit 1
}

$phones = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" })
if ($phones.Count -ne 1) {
    Write-Host "Connect exactly one phone with USB debugging allowed (found $($phones.Count))."
    exit 1
}

function Get-AppVersion($package) {
    $line = & $adb shell "dumpsys package $package | grep versionName=" | Select-Object -First 1
    if ("$line" -match 'versionName=(\S+)') { $Matches[1] }
}
# Opens the app's own store page on the phone, or its web page if there is no store.
function Open-Store($package, $web) {
    $said = "$(& $adb shell "am start -a android.intent.action.VIEW -d 'market://details?id=$package'")"
    if ($said -match 'Error|unable') { & $adb shell "am start -a android.intent.action.VIEW -d '$web'" | Out-Null }
}

$apk = Get-ChildItem "$PSScriptRoot\dist\RearDeck-*.apk" | Sort-Object { [version]($_.BaseName -replace '^RearDeck-', '') } | Select-Object -Last 1
$bundled = $apk.BaseName -replace '^RearDeck-', ''

Write-Host "`nRear Deck $bundled"
$device = "$(& $adb shell getprop ro.product.device)".Trim()
if ($device -eq 'popsicle') { Say 'ok' 'Xiaomi 17 Pro Max' }
else { Say '!!' "This phone is '$device'. Rear Deck is measured for the 17 Pro Max (popsicle) and untested on others." }

$have = Get-AppVersion 'app.reardeck'
if ($Check) { Say $(if ($have -eq $bundled) { 'ok' } else { '  ' }) "Rear Deck on the phone: $(if ($have) { $have } else { 'not installed' })" }
else {
    Write-Host '  Installing. If the phone asks about installing via USB, tap Install.'
    $result = "$(cmd /c "`"$adb`" install -r `"$($apk.FullName)`" 2>&1")"
    if ($result -notmatch 'Success') {
        Say '!!' "Rear Deck was not installed: $result"
        if ($result -match 'INSTALL_FAILED_UPDATE_INCOMPATIBLE') { Say '  ' 'A copy signed with another key is installed. Uninstall it on the phone first; its settings are lost.' }
        exit 1
    }
    Say 'ok' "Rear Deck $bundled installed"
}

$missing = $false
if (Get-AppVersion $Shizuku) { Say 'ok' 'Shizuku is installed' }
else { $missing = $true; Say '!!' 'Shizuku is missing: https://shizuku.rikka.app/download/' }

$chat = Get-AppVersion $ChatGpt
if (-not $chat) { $missing = $true; Say '!!' 'ChatGPT is missing. Install the official app, then sign in on the front screen.' }
elseif ($chat -eq $TestedChatGpt) { Say 'ok' "ChatGPT $chat, the version this was tested on" }
else { Say '  ' "ChatGPT $chat. Tested on $TestedChatGpt; other versions usually work." }

if (-not $Check) {
    if (-not (Get-AppVersion $Shizuku)) { Open-Store $Shizuku 'https://shizuku.rikka.app/download/' }
    elseif (-not $chat) { Open-Store $ChatGpt "https://play.google.com/store/apps/details?id=$ChatGpt" }
    else { & $adb shell 'am start -n app.reardeck/.ui.SettingsActivity' | Out-Null }
    if ($missing) { Write-Host "`nThe phone is showing the page for what is missing. Run this again afterwards." }
    else { Write-Host "`nFollow the setup steps on the phone, then swipe up on the rear and open ChatGPT." }
}
