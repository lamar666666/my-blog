param([string]$JavaHome, [switch]$Live)
$ErrorActionPreference='Stop'
$taskRoot=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$taskOutput=Join-Path $taskRoot '.runtime/assistant-eval'
New-Item -ItemType Directory -Path $taskOutput -Force | Out-Null
if($JavaHome){$env:JAVA_HOME=$JavaHome;$env:PATH=(Join-Path $JavaHome 'bin')+';'+$env:PATH}
if($Live -and [string]::IsNullOrWhiteSpace($env:AI_API_KEY)){throw '真实模型评测需要在进程环境配置 AI_API_KEY；请勿将密钥写进脚本。'}
$taskBackend=(Join-Path $taskRoot 'backend').Replace('\','/')
$taskBuild='<build><directory>'+$taskOutput.Replace('\','/')+'/target</directory><sourceDirectory>'+$taskBackend+'/src/main/java</sourceDirectory><testSourceDirectory>'+$taskBackend+'/src/test/java</testSourceDirectory><resources><resource><directory>'+$taskBackend+'/src/main/resources</directory></resource></resources><testResources><testResource><directory>'+$taskBackend+'/src/test/resources</directory></testResource></testResources><plugins>'
$taskPom=(Get-Content (Join-Path $taskRoot 'backend/pom.xml') -Raw).Replace('<build><plugins>',$taskBuild)
$taskPom | Set-Content (Join-Path $taskOutput 'pom.xml') -Encoding utf8
$taskPrevious=$env:AI_EVAL_LIVE
try{
  $env:AI_EVAL_LIVE=if($Live){'true'}else{'false'}
  Push-Location $taskRoot
  try{mvn -B -f (Join-Path $taskOutput 'pom.xml') '-Dtest=AssistantEvaluationTest' test;if($LASTEXITCODE -ne 0){throw '评测未通过，请查看 .runtime/assistant-eval 中的报告。'}}finally{Pop-Location}
}finally{$env:AI_EVAL_LIVE=$taskPrevious}
