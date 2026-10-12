param([switch]$SkipBuild)
$ErrorActionPreference='Stop'
$taskRoot=Split-Path $PSScriptRoot -Parent
Set-Location $taskRoot
if (!(Test-Path .env)) { & "$PSScriptRoot/initialize.ps1" }
$taskVars=@{}
Get-Content .env | ForEach-Object { if ($_ -match '^([A-Z_]+)=(.*)$') { $taskVars[$matches[1]]=$matches[2];[Environment]::SetEnvironmentVariable($matches[1],$matches[2],'Process') } }
$taskPort=if($taskVars['BACKEND_PORT']){$taskVars['BACKEND_PORT']}else{'8080'}
[Environment]::SetEnvironmentVariable('SERVER_PORT',$taskPort,'Process')
[Environment]::SetEnvironmentVariable('API_TARGET',"http://127.0.0.1:$taskPort",'Process')
New-Item -ItemType Directory -Path .runtime -Force | Out-Null
docker compose --env-file .env -f infra/compose.yml up -d minio
if($LASTEXITCODE -ne 0){throw 'MinIO 启动失败'}
if(!$SkipBuild){mvn -B -f backend/pom.xml package;if($LASTEXITCODE -ne 0){throw '后端构建失败'}}
if(!(Test-Path frontend/node_modules)){npm --prefix frontend ci;if($LASTEXITCODE -ne 0){throw '前端依赖安装失败'}}
$taskProcesses=@{}
if($SkipBuild){docker compose --env-file .env -f infra/compose.yml up -d --no-build backend}
else{docker compose --env-file .env -f infra/compose.yml up -d --build backend}
if($LASTEXITCODE -ne 0){throw '后端容器启动失败'}
if(!(Get-NetTCPConnection -LocalPort 5173 -State Listen -ErrorAction SilentlyContinue)){
  $taskNode=Start-Process -FilePath (Get-Command node).Source -ArgumentList @("`"$taskRoot/frontend/node_modules/vite/bin/vite.js`"",'--host','0.0.0.0') -WorkingDirectory "$taskRoot/frontend" -WindowStyle Hidden -RedirectStandardOutput "$taskRoot/.runtime/frontend.log" -RedirectStandardError "$taskRoot/.runtime/frontend-error.log" -PassThru
  $taskProcesses['frontend']=$taskNode.Id
}
if($taskProcesses.Count -gt 0){$taskProcesses|ConvertTo-Json|Set-Content .runtime/processes.json}
Write-Host "前台 http://localhost:5173 | 后台 http://localhost:5173/admin | API http://localhost:$taskPort"
Write-Host '管理员密码请查看 .env 的 ADMIN_PASSWORD。日志位于 .runtime。'
