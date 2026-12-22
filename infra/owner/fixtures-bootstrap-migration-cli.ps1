#Requires -Version 7.4

foreach ($mode in 'exact local prompt','unexpected overwrite prompt','closed input at prompt','no prompt on empty source','initialized remote manager serial') {
    Test-Case "bootstrap migration pinned CLI $mode" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-migration-cli-')
        $server = $null
        try {
            $root = (New-Item -ItemType Directory -Path (Join-Path $directory.FullName 'terraform')).FullName
            $binary = (Get-Command terraform -CommandType Application | Select-Object -First 1).Source
            $version = & $binary "-chdir=$root" version -json 2>$null
            if ($LASTEXITCODE -or (Read-OwnerJson $version).terraform_version -cne '1.14.9') { throw 'Pinned Terraform required.' }
            $config = Join-Path $root 'backend.tf'
            $source = Join-Path $root 'source.tfstate'
            $destination = Join-Path $root 'destination.tfstate'
            $recovery = Join-Path $directory.FullName 'recovery.tfstate'
            $local = "terraform {`n  backend `"local`" { path = `"source.tfstate`" }`n}`n"
            [IO.File]::WriteAllText($config,$local)
            & $binary "-chdir=$root" init '-input=false' '-no-color' '-lockfile=readonly' *> $null
            if ($LASTEXITCODE) { throw 'Migration fixture source initialization failed.' }
            $lineage = '00000000-0000-4000-8000-000000000001'
            $body = '{"version":4,"terraform_version":"1.14.9","serial":3,"lineage":"' + $lineage +
                '","outputs":{"name":{"value":"example","type":"string"}},"resources":[]}'
            if ($mode -cne 'no prompt on empty source') {
                [IO.File]::WriteAllText($source,$body)
                [IO.File]::Copy($source,$recovery)
            }

            $kind = 'local'
            if ($mode -ceq 'initialized remote manager serial') {
                # Only loopback; model the empty payload Azure StateMgr persists before prompting.
                $worker = Join-Path $directory.FullName 'state-server.cjs'
                [IO.File]::WriteAllText($destination,'{"version":4,"serial":1,"lineage":"00000000-0000-4000-8000-000000000002","outputs":{},"resources":[]}')
                [IO.File]::WriteAllText($worker,@'
const http = require('node:http');
const fs = require('node:fs');
const [file, log] = process.argv.slice(2);
const server = http.createServer((request, response) => {
  fs.appendFileSync(log, request.method + ' ' + request.url + '\n');
  if (request.url !== '/fixture') {
    response.writeHead(404).end();
  } else if (request.method === 'GET') {
    response.writeHead(200, {'Content-Type': 'application/json'}).end(fs.readFileSync(file));
  } else if (request.method === 'POST') {
    const chunks = [];
    request.on('data', chunk => chunks.push(chunk));
    request.on('end', () => {
      fs.writeFileSync(file, Buffer.concat(chunks));
      response.writeHead(200).end();
    });
  } else {
    response.writeHead(405).end();
  }
});
server.listen(0, '127.0.0.1', () => console.log(server.address().port));
'@)
                $log = Join-Path $directory.FullName 'requests.log'
                $info = [Diagnostics.ProcessStartInfo]::new((Get-Command node -CommandType Application | Select-Object -First 1).Source)
                $info.UseShellExecute = $false
                $info.RedirectStandardOutput = $info.RedirectStandardError = $true
                foreach ($argument in $worker,$destination,$log) { $info.ArgumentList.Add($argument) }
                $server = [Diagnostics.Process]::Start($info)
                $port = $server.StandardOutput.ReadLineAsync().WaitAsync([TimeSpan]::FromSeconds(10)).GetAwaiter().GetResult()
                if ($port -cnotmatch '\A[0-9]+\z') { throw 'Migration fixture loopback transport unavailable.' }
                $kind = 'http'
                [IO.File]::WriteAllText($config,"terraform {`n  backend `"http`" { address = `"http://127.0.0.1:$port/fixture`" }`n}`n")
            }
            else { [IO.File]::WriteAllText($config,$local.Replace('source.tfstate','destination.tfstate')) }
            if ($mode -ceq 'unexpected overwrite prompt') { [IO.File]::WriteAllText($destination,$body.Replace('example','occupied')) }
            $priorDestination = if (Test-Path -LiteralPath $destination) { [IO.File]::ReadAllText($destination) }
            $info = Get-BootstrapMigrationProcessInfo $root
            $result = Invoke-TerraformMigrationPrompt $info $kind { $mode -cne 'closed input at prompt' } 20000
            if ($mode -cne 'no prompt on empty source' -and
                ([IO.File]::ReadAllText($source) -cne $body -or [IO.File]::ReadAllText($recovery) -cne $body)) {
                throw 'Source or independent recovery copy changed.'
            }
            if ($mode -cin 'exact local prompt','initialized remote manager serial') {
                $migrated = Read-OwnerState ([IO.File]::ReadAllText($destination))
                $expectedSerial = if ($kind -ceq 'http') { 4L } else { 3L }
                if ($result.Exit -ne 0 -or $result.Answers -ne 1 -or $result.Prompts -ne 1 -or $migrated.lineage -cne $lineage -or
                    $migrated.serial -ne $expectedSerial -or !(Test-OwnerJsonEqual $migrated.outputs (Read-OwnerState $body).outputs) -or
                    $migrated.resources.Count) { throw 'Pinned CLI migration did not produce the exact expected state.' }
                if ($kind -ceq 'http') {
                    $requests = [IO.File]::ReadAllLines($log)
                    if ($requests[0] -cne 'GET /fixture' -or @($requests | Where-Object { $_ -ceq 'POST /fixture' }).Count -ne 1 -or
                        @($requests | Where-Object { $_ -cnotin 'GET /fixture','POST /fixture' }).Count) {
                        throw 'Remote-state experiment did not read an initialized destination and write once.'
                    }
                }
            }
            else {
                $finalDestination = if (Test-Path -LiteralPath $destination) { [IO.File]::ReadAllText($destination) }
                $exit = if ($mode -ceq 'no prompt on empty source') { 0 } else { 1 }
                $prompts = if ($mode -ceq 'no prompt on empty source') { 0 } else { 1 }
                if ($result.Exit -ne $exit -or $result.Prompts -ne $prompts -or $result.Answers -or $finalDestination -cne $priorDestination) {
                    throw 'Migration fixture accepted an unexpected or missing confirmation.'
                }
            }
        }
        finally {
            if ($server) {
                if (!$server.HasExited) { $server.Kill($true); $server.WaitForExit() }
                $server.Dispose()
            }
            $directory.Delete($true)
        }
    }
}

foreach ($mode in 'malformed prompt','repeated prompt','confirmation failure normal shutdown','confirmation failure hung child') {
    Test-Case "bootstrap migration prompt reader $mode" {
        $directory = [IO.Directory]::CreateTempSubdirectory('denz-migration-prompt-')
        try {
            $worker = Join-Path $directory.FullName 'prompt.cjs'
            [IO.File]::WriteAllText($worker,@'
const readline = require('node:readline');
const fs = require('node:fs');
const exact = 'Do you want to copy existing state to the new backend?\n' +
  '  Pre-existing state was found while migrating the previous "local" backend to the\n' +
  '  newly configured "azurerm" backend. No existing state was found in the newly\n' +
  '  configured "azurerm" backend. Do you want to copy this state to the new "azurerm"\n' +
  '  backend? Enter "yes" to copy and "no" to start with an empty state.\n\n' +
  '  Enter a value: ';
const mode = process.argv[2];
const malformed = mode === 'malformed prompt';
const failedConfirmation = mode.startsWith('confirmation failure');
const marker = process.argv[3];
const input = readline.createInterface({ input: process.stdin });
let answers = 0;
input.on('line', line => {
  if (line !== 'yes') process.exitCode = 1;
  answers++;
  if (failedConfirmation) fs.appendFileSync(marker, 'answer\n');
  process.stdout.write('\n' + exact);
});
input.on('close', () => {
  if (answers !== (malformed || failedConfirmation ? 0 : 1)) process.exitCode = 1;
  if (failedConfirmation) {
    fs.appendFileSync(marker, 'eof\n');
    if (mode.endsWith('hung child')) setInterval(() => {}, 1000);
    else setTimeout(() => fs.appendFileSync(marker, 'normal exit\n'), 150);
  }
});
if (failedConfirmation) fs.writeFileSync(marker, `${process.pid}\n`);
process.stdout.write(malformed ? exact.replace('No existing state', 'Existing state') : exact);
'@)
            $node = (Get-Command node -CommandType Application | Select-Object -First 1).Source
            $info = [Diagnostics.ProcessStartInfo]::new($node)
            $info.ArgumentList.Add($worker)
            $info.ArgumentList.Add($mode)
            if ($mode -clike 'confirmation failure*') {
                $marker = Join-Path $directory.FullName 'child-events'
                $info.ArgumentList.Add($marker)
                $seen = @{ Callback = 0 }
                $clock = [Diagnostics.Stopwatch]::StartNew()
                $failure = try {
                    $null = Invoke-TerraformMigrationPrompt $info azurerm { $seen.Callback++; throw 'fixture-private unavailable confirmation evidence' } 20000
                    $null
                } catch { $_.Exception.GetBaseException() }
                $events = [IO.File]::ReadAllLines($marker)
                $child = Get-Process -Id ([int]$events[0]) -ErrorAction SilentlyContinue
                if ($seen.Callback -ne 1 -or !$failure -or "$failure" -match 'fixture-private' -or $child -or
                    $clock.Elapsed.TotalSeconds -ge 20 -or $events[1] -cne 'eof') { throw 'Callback failure did not close input and stop the child.' }
                if ($mode -ceq 'confirmation failure normal shutdown') {
                    if ($failure.Message -cne 'Migration confirmation evidence is unverified.' -or
                        (($events | Select-Object -Skip 1) -join ',') -cne 'eof,normal exit') { throw 'The child was not allowed a bounded normal shutdown without an answer.' }
                }
                elseif ($failure -isnot [OperationCanceledException] -or $events.Count -ne 2) {
                    throw 'The hung child did not stop after its bounded shutdown grace, or it received an answer.'
                }
                return
            }
            $result = Invoke-TerraformMigrationPrompt $info azurerm { $true } 10000
            $answered = [int]($mode -ceq 'repeated prompt')
            if ($result.Exit -ne 0 -or $result.Answers -ne $answered -or $result.Prompts -ne ($answered + 1)) {
                throw 'The prompt reader accepted changed output or gave a second response.'
            }
        }
        finally { $directory.Delete($true) }
    }
}
