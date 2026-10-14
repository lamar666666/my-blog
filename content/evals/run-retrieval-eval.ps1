param([string]$JavaHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
if ($JavaHome) { $env:JAVA_HOME = $JavaHome }
$evalDir = Join-Path $repoRoot '.runtime/rag-eval'
New-Item -ItemType Directory -Force -Path $evalDir | Out-Null
$xmlRoot = [System.Security.SecurityElement]::Escape($repoRoot.Replace('\','/'))
$pomText = Get-Content -LiteralPath (Join-Path $repoRoot 'backend/pom.xml') -Raw
$buildPaths = "<directory>$xmlRoot/.runtime/rag-eval/target</directory><sourceDirectory>$xmlRoot/backend/src/main/java</sourceDirectory><testSourceDirectory>$xmlRoot/backend/src/test/java</testSourceDirectory><resources><resource><directory>$xmlRoot/backend/src/main/resources</directory></resource></resources><testResources><testResource><directory>$xmlRoot/backend/src/test/resources</directory></testResource></testResources>"
$pomText = $pomText.Replace('<build>', '<build>' + $buildPaths)
$compiler = '<plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-compiler-plugin</artifactId><configuration><testIncludes><testInclude>**/embedding/*.java</testInclude></testIncludes></configuration></plugin>'
$pomText = $pomText.Replace('<plugins>', '<plugins>' + $compiler)
$pomPath = Join-Path $evalDir 'pom.xml'
Set-Content -LiteralPath $pomPath -Value $pomText -Encoding utf8
& mvn -f $pomPath '-Dtest=RetrievalEvaluationTest,RetrievalQualityTest,RetrievalFusionTest,VectorCandidateOrderTest' "-DrepoRoot=$repoRoot" test
if ($LASTEXITCODE -ne 0) { throw "Retrieval evaluation failed with exit code $LASTEXITCODE" }
Write-Host "Report: $(Join-Path $repoRoot '.runtime/rag-eval-report.json')"
