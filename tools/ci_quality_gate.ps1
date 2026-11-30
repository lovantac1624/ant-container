# Windows PowerShell: full quality gate with the same build/test checks as CI.
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
function Run-Checked([string] $Exe, [string[]] $Argv) {
    & $Exe @Argv
    if ($LASTEXITCODE -ne 0) {
        throw "Quality gate failed: $Exe $($Argv -join ' ') (exit $LASTEXITCODE)"
    }
}
Run-Checked 'python' @('-m','unittest','discover','-s','tools/tests','-p','test_*.py','-v')
Run-Checked 'python' @('tools/run_all_tests.py')
Run-Checked 'python' @('tools/security_audit.py')
Run-Checked '.\gradlew.bat' @(
    '-I','tools/build-debug.init.gradle',
    ':container:assembleDebug',':Bcore:assembleDebug',
    ':compiler:build',':black-reflection:build',
    ':container:testDebugUnitTest',':Bcore:testDebugUnitTest',
    ':container:jacocoTestReport',':Bcore:jacocoTestReport',
    ':container:lintDebug',':Bcore:lintDebug','--stacktrace'
)
Run-Checked 'python' @('tools/verify_coverage.py')
Run-Checked 'python' @('tools/security_audit.py','--require-merged')
Run-Checked 'python' @('tools/check_elf_alignment.py','container/build/outputs/apk/debug/container-debug.apk','--allow-4k','libadb.so')
Write-Host 'ALL LOCAL QUALITY GATES PASSED'
