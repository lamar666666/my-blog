$ErrorActionPreference='Stop'
$taskRoot=Split-Path $PSScriptRoot -Parent
$taskPidFile=Join-Path $taskRoot '.runtime/processes.json'
if(Test-Path -LiteralPath $taskPidFile){
  $taskPids=Get-Content -LiteralPath $taskPidFile -Raw|ConvertFrom-Json
  foreach($taskProperty in $taskPids.PSObject.Properties){
    $taskProcess=Get-CimInstance Win32_Process -Filter "ProcessId = $($taskProperty.Value)" -ErrorAction SilentlyContinue
    if($taskProcess -and ($taskProcess.CommandLine -like '*island-blog-0.0.1-SNAPSHOT.jar*' -or $taskProcess.CommandLine -like "*$taskRoot*frontend*node_modules*vite*")){Stop-Process -Id $taskProcess.ProcessId}
  }
}
docker compose --env-file "$taskRoot/.env" -f "$taskRoot/infra/compose.yml" stop backend
Write-Host '已停止本项目的开发进程。MySQL、Redis、MinIO 数据仍保留。'
