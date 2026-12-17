# Run with PowerShell from a checkout with JDK 21 and port 2350 free.
param([switch]$Browser)
$ErrorActionPreference = 'Stop'
$root = Resolve-Path "$PSScriptRoot/../.."
$work = New-Item -ItemType Directory -Path (Join-Path $env:TEMP "library-qa-$([guid]::NewGuid())")
$base = 'http://127.0.0.1:2350'
$script:checks = 0
$script:failures = 0
function Test-Result($name, $ok) {
    $script:checks++
    if ($ok) { "PASS $name" | Out-Host }
    else { $script:failures++; "FAIL $name" | Out-Host }
}
function Start-TestServer {
    $script:server = Start-Process java -ArgumentList '-cp classes LibraryServer' -WorkingDirectory $work.FullName -WindowStyle Hidden -PassThru -RedirectStandardError "$work/server.err"
    for ($i=0; $i -lt 50; $i++) {
        Start-Sleep -Milliseconds 200
        if ($server.HasExited) { throw (Get-Content "$work/server.err" -Raw) }
        try { Invoke-RestMethod "$base/api/categories" -TimeoutSec 2 | Out-Null; return } catch { }
    }
    throw 'Server did not start'
}
function Invoke-Library($path, $token='', $form=$null, $reject=$false) {
    $headers = @{}
    if ($token) { $headers.Authorization = "Bearer $token" }
    $method = if ($null -eq $form) { 'GET' } else { 'POST' }
    try {
        $result = Invoke-RestMethod "$base/api/$path" -Method $method -Body $form -Headers $headers -TimeoutSec 10
    } catch {
        if (!$reject -or [int]$_.Exception.Response.StatusCode -notin 400,401,403,404,409) { throw }
        $result = $_.ErrorDetails.Message | ConvertFrom-Json
    }
    Test-Result "$method $path reject=$reject" (($result.success -eq (!$reject)) -and (!$reject -or $result.message))
    return $result
}
$oldUser = $env:OLS_STAFF_USERNAME
$oldPassword = $env:OLS_STAFF_PASSWORD
$server = $null
Push-Location $work.FullName
try {
    if ([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains 2350) { throw 'Port 2350 in use' }
    $env:OLS_STAFF_USERNAME = 'tester'
    $env:OLS_STAFF_PASSWORD = [guid]::NewGuid().ToString()
    New-Item -ItemType Directory src | Out-Null
    Copy-Item "$root/src/web" src -Recurse
    javac -encoding UTF-8 -d classes "$root/src/java/*.java" "$root/src/test/CoreClassesTest.java"
    if ($LASTEXITCODE) { throw 'Compile failed' }
    java -cp classes CoreClassesTest
    if ($LASTEXITCODE) { throw 'Core tests failed' }
    Start-TestServer
    $id = '20261001'
    $reg = @{studentId=$id;fullName='Test Reader';phone='1234567';agreeTerms='false'}
    Invoke-Library register '' $reg $true | Out-Null
    $reg.agreeTerms='true'
    foreach ($invalid in @(
        @{studentId=''}, @{studentId='2026100'}, @{studentId='202610011'}, @{studentId='20261abc'},
        @{fullName=''}, @{fullName='Reader'}, @{fullName='Test 123'}, @{fullName='T Reader'},
        @{phone=''}, @{phone='123456'}, @{phone='1234567x'}
    )) {
        $copy = $reg.Clone()
        foreach ($key in $invalid.Keys) { $copy[$key] = $invalid[$key] }
        Invoke-Library register '' $copy $true | Out-Null
    }
    Invoke-Library register '' $reg | Out-Null
    Invoke-Library register '' $reg $true | Out-Null
    Invoke-Library login '' @{studentId='20269999'} $true | Out-Null
    $a = (Invoke-Library login '' @{studentId=$id}).token
    $reg.studentId='20261002'
    $b = (Invoke-Library register '' $reg).token
    Invoke-Library staff/overview $a $null $true | Out-Null
    $staff = (Invoke-Library staff/login '' @{username='tester';password=$env:OLS_STAFF_PASSWORD}).token
    Invoke-Library staff/logout $staff @{} | Out-Null
    Invoke-Library staff/overview $staff $null $true | Out-Null
    $staff = (Invoke-Library staff/login '' @{username='tester';password=$env:OLS_STAFF_PASSWORD}).token
    $book = (Invoke-Library books).books | Where-Object bookId -eq B002
    foreach ($field in 'title','author','category') {
        $key = if ($field -eq 'category') {'category'} else {'search'}
        $rows = (Invoke-Library "books?$key=$([uri]::EscapeDataString($book.$field))").books
        Test-Result "filter $field" ($rows.bookId -contains 'B002' -and @($rows | Where-Object {$_.$field -ne $book.$field}).Count -eq 0)
    }
    Test-Result 'no matches' ((Invoke-Library 'books?search=NoSuchTitle998877').count -eq 0)
    $item = @{bookId='B002'}
    $loan = Invoke-Library borrow $a $item
    $record = @{recordId=$loan.recordId}
    Invoke-Library borrow $b $item $true | Out-Null
    $hold = Invoke-Library reserve $b $item
    Test-Result 'waitlist' ($hold.status -eq 'WAITING' -and $hold.queuePosition -eq 1)
    $pickup = @{reservationId=$hold.reservationId}
    Invoke-Library borrow-reserved $b $pickup $true | Out-Null
    Invoke-Library extend $a $record | Out-Null
    Invoke-Library extend $a $record $true | Out-Null
    $receipt = "receipt?id=$($loan.receiptNo)"
    Invoke-Library $receipt $b $null $true | Out-Null
    Test-Result 'receipt book' ((Invoke-Library $receipt $a).receipt.bookId -eq 'B002')
    Invoke-Library return $b $record $true | Out-Null
    Invoke-Library return $a $record | Out-Null
    Invoke-Library return $a $record $true | Out-Null
    Test-Result 'inspection queue' ((Invoke-Library staff/overview $staff).pendingReturns.recordId -contains $loan.recordId)
    $record.damageCategory='minor'
    Test-Result 'inspection fee' ((Invoke-Library staff/confirm-return $staff $record).totalPenalty -eq 50)
    Invoke-Library borrow $a @{bookId='B001'} $true | Out-Null
    Invoke-Library reserve $a @{bookId='B001'} $true | Out-Null
    Test-Result 'penalty visible' ((Invoke-Library penalties $a).penalties.Count -gt 0)
    Invoke-Library staff/settle-penalty $staff @{type='damage';relatedId=$loan.recordId} | Out-Null
    Test-Result 'promotion' ((Invoke-Library reservations $b).reservations[0].status -eq 'ACTIVE')
    Invoke-Library borrow-reserved $b $pickup | Out-Null
    Invoke-Library borrow $a @{bookId='B001'} | Out-Null
    Invoke-Library borrow $a @{bookId='B003'} | Out-Null
    Invoke-Library borrow $a @{bookId='B004'} $true | Out-Null
    $cancel = Invoke-Library reserve $a @{bookId='B004'}
    Invoke-Library cancel-reservation $a @{reservationId=$cancel.reservationId} | Out-Null
    Invoke-Library logout $b @{} | Out-Null
    Invoke-Library profile $b $null $true | Out-Null
    Stop-Process -InputObject $server
    $server.WaitForExit()
    Start-TestServer
    Invoke-Library profile $a $null $true | Out-Null
    Invoke-Library staff/overview $staff $null $true | Out-Null
    $a = (Invoke-Library login '' @{studentId=$id}).token
    Test-Result 'restored loans' ((Invoke-Library borrowed $a).borrowed.Count -eq 2)
    Test-Result 'restored history' ((Invoke-Library history $a).history.recordId -contains $loan.recordId)
    Test-Result 'restored receipts' ((Invoke-Library receipts $a).receipts.receiptNo -contains $loan.receiptNo)
    if ($Browser) {
        # Submit the real forms inside same-origin frames in a disposable Chrome profile.
        $page = @'
<!doctype html><iframe src="/" width="390" height="800"></iframe><iframe src="/staff.html" width="1200" height="800"></iframe>
<output id="status">waiting</output><script>
onload=()=>{
 const student=frames[0].document,staff=frames[1].document;
 const a=student.querySelector('#loginForm'),b=staff.querySelector('#staffLoginForm');
 a.elements.studentId.value='20261001'; b.elements.username.value='tester'; b.elements.password.value=location.hash.slice(1);
 a.requestSubmit();b.requestSubmit();
 const timer=setInterval(()=>{
 document.querySelector('output').textContent='catalog '+student.querySelectorAll('[data-action="reserve"]').length+' rows '+staff.querySelector('#borrowingRows').textContent.slice(0,100);
 if(student.querySelector('[data-action="reserve"]') && staff.querySelector('#borrowingRows').textContent.includes('20261001')){
 document.querySelector('output').textContent='Both views loaded';clearInterval(timer);
 }
 },300);
};
</script>
'@
        $page | Set-Content src/web/qa.html
        $chrome = "$env:ProgramFiles\Google\Chrome\Application\chrome.exe"
        $flags = "--headless --disable-gpu --no-first-run --user-data-dir=`"$work/profile`" --virtual-time-budget=12000 --dump-dom $base/qa.html#$env:OLS_STAFF_PASSWORD"
        Start-Process $chrome -WindowStyle Hidden -ArgumentList $flags -RedirectStandardOutput "$work/dom.txt" -RedirectStandardError "$work/chrome.log" -Wait
        $dom = Get-Content "$work/dom.txt"
        $dom | Select-String '<output' | Out-Host
        Test-Result 'Chrome student catalog and staff records' (($dom -join '') -match '>Both views loaded</output>')
    }
    "$checks checks, $failures failures"
    if ($failures) { throw 'Full flow failed' }
} finally {
    if ($server -and !$server.HasExited) { Stop-Process -InputObject $server; $server.WaitForExit() }
    $env:OLS_STAFF_USERNAME = $oldUser
    $env:OLS_STAFF_PASSWORD = $oldPassword
    Pop-Location
    Write-Host "Isolated test files: $work"
}
