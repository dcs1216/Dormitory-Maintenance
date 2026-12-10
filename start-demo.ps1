$ErrorActionPreference = 'Stop'

$env:DM_USERS = @'
1|resident|測試住民 A|resident1@example.test|DemoResident123!
3|resident|測試住民 B|resident2@example.test|DemoResident123!
4|resident|測試住民 C|resident3@example.test|DemoResident123!
2|manager|測試管理員 A|manager1@example.test|DemoManager123!
5|manager|測試管理員 B|manager2@example.test|DemoManager123!
'@

$env:DM_LOCATIONS = @'
room|A101
common|交誼廳
'@

Push-Location -LiteralPath $PSScriptRoot
try {
    $sources = (Get-ChildItem -LiteralPath src -Filter '*.java' -File).FullName
    javac --add-modules jdk.httpserver -encoding UTF-8 -d out $sources
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }

    java --add-modules jdk.httpserver -cp out DormitoryMaintenanceSystem
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
