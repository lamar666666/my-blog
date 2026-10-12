param([string]$ApiBase='http://127.0.0.1:5173/api')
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
if(!$taskUsername -or !$taskPassword){throw '请在 .env 或环境变量中设置管理员凭据。'}
$taskContentRoot=Join-Path $taskRoot 'content/curated'
$taskArticles=Get-Content -LiteralPath (Join-Path $taskContentRoot 'articles.json') -Raw|ConvertFrom-Json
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
$taskToken=Invoke-RestMethod "$taskApi/auth/csrf" -SessionVariable taskSession -TimeoutSec 20
$taskHeaders=@{};$taskHeaders[$taskToken.headerName]=$taskToken.token
$taskAuthenticated=$false;$taskCreated=0;$taskSkipped=0
try{
  Invoke-RestMethod "$taskApi/auth/login" -Method Post -ContentType 'application/json' -Body (@{username=$taskUsername;password=$taskPassword}|ConvertTo-Json) -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 20|Out-Null
  $taskAuthenticated=$true
  $taskExisting=[Collections.Generic.HashSet[string]]::new()
  $taskPage=1
  do{
    $taskResult=Invoke-RestMethod "$taskApi/admin/articles?page=$taskPage&size=30" -WebSession $taskSession -TimeoutSec 20
    foreach($taskArticle in $taskResult.items){[void]$taskExisting.Add($taskArticle.slug)}
    $taskPage++
  }while(($taskPage-1)*30 -lt $taskResult.total)
  foreach($taskInput in $taskInputs){
    if($taskExisting.Contains($taskInput.slug)){Write-Host "跳过已有文章：$($taskInput.title)";$taskSkipped++;continue}
    Invoke-RestMethod "$taskApi/admin/articles" -Method Post -ContentType 'application/json' -Body ($taskInput|ConvertTo-Json -Depth 4) -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 30|Out-Null
    [void]$taskExisting.Add($taskInput.slug);$taskCreated++;Write-Host "已发布：$($taskInput.title)"
  }
  Write-Host "导入完成：新增 $taskCreated 篇，跳过 $taskSkipped 篇。"
}finally{
  if($taskAuthenticated){try{Invoke-RestMethod "$taskApi/auth/logout" -Method Post -Headers $taskHeaders -WebSession $taskSession -TimeoutSec 10|Out-Null}catch{Write-Warning '导入会话退出失败，请等待会话过期。'}}
}
