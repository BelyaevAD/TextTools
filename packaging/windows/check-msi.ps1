# Fails (exit 1) when the MSI lacks the guarded JpKeepUser* custom actions from main.wxs,
# which means jpackage used its stock template or an upgrade/uninstall would overwrite user data.
param([Parameter(Mandatory = $true)][string]$Msi)
$ErrorActionPreference = 'Stop'
$installer = New-Object -ComObject WindowsInstaller.Installer
$db = $installer.OpenDatabase((Resolve-Path -LiteralPath $Msi).Path, 0)

$actionView = $db.OpenView('SELECT `Action`, `Target` FROM `CustomAction`')
$actionView.Execute()
$actions = @{}
while ($record = $actionView.Fetch()) {
    $name = $record.StringData(1)
    if ($name -like 'JpKeepUser*') {
        $actions[$name] = $record.StringData(2)
    }
}
$actionView.Close()

$expected = @('JpKeepUserDb', 'JpKeepUserFiles', 'JpKeepUserSecrets', 'JpKeepUserWindows')
if ($actions.Count -ne $expected.Count) {
    [Console]::Error.WriteLine("MSI $Msi has $($actions.Count) JpKeepUser* custom actions (expected $($expected.Count)): built from the stock jpackage template.")
    exit 1
}
foreach ($name in $expected) {
    if (-not $actions.ContainsKey($name)) {
        [Console]::Error.WriteLine("MSI $Msi is missing custom action ${name}: built from the stock jpackage template.")
        exit 1
    }
}
$filesTarget = $actions['JpKeepUserFiles']
if ($filesTarget -notlike '*if not exist*' -or $filesTarget -like '*texttools.db-wal*') {
    [Console]::Error.WriteLine("MSI $Msi has unguarded or stale JpKeepUserFiles target: $filesTarget")
    exit 1
}

$seqView = $db.OpenView('SELECT `Action`, `Condition` FROM `InstallExecuteSequence`')
$seqView.Execute()
$seqActions = @{}
while ($record = $seqView.Fetch()) {
    $name = $record.StringData(1)
    if ($name -like 'JpKeepUser*') {
        $condition = $record.StringData(2)
        if ($condition -cne 'NOT Installed') {
            $seqView.Close()
            [Console]::Error.WriteLine("MSI $Msi InstallExecuteSequence action $name condition is '$condition' (expected 'NOT Installed').")
            exit 1
        }
        $seqActions[$name] = $condition
    }
}
$seqView.Close()

foreach ($name in $expected) {
    if (-not $seqActions.ContainsKey($name)) {
        [Console]::Error.WriteLine("MSI $Msi InstallExecuteSequence is missing action ${name}.")
        exit 1
    }
}

Write-Host "check-msi: $($actions.Count) guarded JpKeepUser* actions in $Msi"
exit 0
