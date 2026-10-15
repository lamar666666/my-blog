param([string]$ApiBase='http://127.0.0.1:5173/api',[switch]$UpdateExisting,[string]$Manifest='articles.json',[switch]$DryRun)
$ErrorActionPreference='Stop'
$taskRoot=Split-Path $PSScriptRoot -Parent
$taskApi=$ApiBase.TrimEnd('/')
$taskUri=[Uri]$taskApi
if($taskUri.Scheme -ne 'https' -and $taskUri.Host -notin @('localhost','127.0.0.1','::1')){throw '远程导入必须使用 HTTPS。'}
$taskVars=@{}
$taskEnv=Join-Path $taskRoot '.env'
if(Test-Path -LiteralPath $taskEnv){Get-Content -LiteralPath $taskEnv|ForEach-Object{if($_ -match '^([A-Z_]+)=(.*)$'){$taskVars[$matches[1]]=$matches[2]}}}
$taskUsername=if($env:ADMIN_USERNAME){$env:ADMIN_USERNAME}else{$taskVars['ADMIN_USERNAME']}
$taskPassword=if($env:ADMIN_PASSWORD){$env:ADMIN_PASSWORD}else{$taskVars['ADMIN_PASSWORD']}

$taskContentRoot=Join-Path $taskRoot 'content/curated'
if($Manifest -notmatch '^[a-z0-9-]+\.json$'){throw 'Invalid content manifest filename.'}
$taskArticles=Get-Content -LiteralPath (Join-Path $taskContentRoot $Manifest) -Raw|ConvertFrom-Json
# Validate the entire batch before publishing anything.
$taskInputs=@()
$taskBatchSlugs=[Collections.Generic.HashSet[string]]::new()
foreach($taskArticle in $taskArticles){
  if($taskArticle.slug -notmatch '^[a-z0-9]+(-[a-z0-9]+)*$' -or !$taskBatchSlugs.Add($taskArticle.slug)){throw '文章地址格式错误或重复。'}
  if($taskArticle.file -notmatch '^[a-z0-9-]+\.md$'){throw '正文文件名无效。'}
  $taskBody=Get-Content -LiteralPath (Join-Path $taskContentRoot $taskArticle.file) -Raw
  if([string]::IsNullOrWhiteSpace($taskBody) -or $taskBody.Length -gt 200000){throw '正文为空或超出限制。'}
  $taskInputs+=@{title=$taskArticle.title;slug=$taskArticle.slug;excerpt=$taskArticle.excerpt;content=$taskBody;category=$taskArticle.category;tags=$taskArticle.tags;cover=$taskArticle.cover;published=$true;featured=[bool]$taskArticle.featured}
}
if($DryRun){Write-Host ('Validated articles: '+$taskInputs.Count);return}
if(!$taskUsername -or !$taskPassword){throw 'Administrator credentials are required.'}
$taskToken=Invoke-RestMethod "$taskApi/auth/csrf" -SessionVariable taskSession -TimeoutSec 20
$taskHeaders=@{};$taskHeaders[$taskToken.headerName]=$taskToken.token
$taskAuthenticated=$false;$taskCreated=0;$taskSkipped=0;$taskUpdated=0
try{
  Invoke-RestMethod "$taskApi/auth/login" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes((@{username=$taskUsername;password=$taskPassword}|ConvertTo-Json))) -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 20|Out-Null
  $taskAuthenticated=$true
  $taskExisting=[Collections.Generic.Dictionary[string,long]]::new()
  $taskPage=1
  do{
    $taskResult=Invoke-RestMethod "$taskApi/admin/articles?page=$taskPage&size=30" -WebSession $taskSession -TimeoutSec 20
    foreach($taskArticle in $taskResult.items){$taskExisting[$taskArticle.slug]=[long]$taskArticle.id}
    $taskPage++
  }while(($taskPage-1)*30 -lt $taskResult.total)
  foreach($taskInput in $taskInputs){
    if($taskExisting.ContainsKey($taskInput.slug)){
      if(!$UpdateExisting){Write-Host "跳过已有文章：$($taskInput.title)";$taskSkipped++;continue}
      $taskId=$taskExisting[$taskInput.slug]
      $taskCurrent=Invoke-RestMethod "$taskApi/admin/articles/$taskId" -WebSession $taskSession -TimeoutSec 20
      $taskInput.published=[bool]$taskCurrent.published;$taskInput.featured=[bool]$taskCurrent.featured
      Invoke-RestMethod "$taskApi/admin/articles/$taskId" -Method Put -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes(($taskInput|ConvertTo-Json -Depth 4))) -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 30|Out-Null
      $taskUpdated++;Write-Host "已更新：$($taskInput.title)";continue
    }
    $taskCreatedArticle=Invoke-RestMethod "$taskApi/admin/articles" -Method Post -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes(($taskInput|ConvertTo-Json -Depth 4))) -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 30
    $taskExisting[$taskInput.slug]=[long]$taskCreatedArticle.id;$taskCreated++;Write-Host "已发布：$($taskInput.title)"
  }
  Write-Host "导入完成：新增 $taskCreated 篇，更新 $taskUpdated 篇，跳过 $taskSkipped 篇。"
}finally{
  if($taskAuthenticated){try{Invoke-RestMethod "$taskApi/auth/logout" -Method Post -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 10|Out-Null}catch{Write-Warning '导入会话退出失败，请等待会话过期。'}}
}
