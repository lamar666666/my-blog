$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path $PSScriptRoot -Parent
Set-Location $taskRoot
function New-LocalSecret { [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(18)).ToLowerInvariant() }
if (!(Test-Path -LiteralPath '.env')) {
    $taskEnv = @"
PG_HOST=project-postgres
PG_PORT=5432
PG_DATABASE=island_blog
PG_USER=island_blog
PG_PASSWORD=$(New-LocalSecret)
REDIS_HOST=project-redis
REDIS_PORT=6379
MINIO_ROOT_USER=island_storage
MINIO_ROOT_PASSWORD=$(New-LocalSecret)
MINIO_ENDPOINT=http://minio:9000
ADMIN_USERNAME=admin
ADMIN_PASSWORD=$(New-LocalSecret)
BACKEND_PORT=8080
"@
    [IO.File]::WriteAllText((Join-Path $taskRoot '.env'), $taskEnv, [Text.UTF8Encoding]::new($false))
}
$taskValues = @{}
Get-Content -LiteralPath '.env' | ForEach-Object { if ($_ -match '^([A-Z_]+)=(.*)$') { $taskValues[$matches[1]]=$matches[2] } }
# 旧 .env 只有 MYSQL_* 时补齐 PG_* 配置块。
if (!$taskValues['PG_PASSWORD']) {
    $taskPass = if ($taskValues['MYSQL_PASSWORD']) { $taskValues['MYSQL_PASSWORD'] } else { New-LocalSecret }
    $taskDb = if ($taskValues['MYSQL_DATABASE']) { $taskValues['MYSQL_DATABASE'] } else { 'island_blog' }
    $taskUser = if ($taskValues['MYSQL_USER']) { $taskValues['MYSQL_USER'] } else { 'island_blog' }
    [IO.File]::AppendAllText((Join-Path $taskRoot '.env'), "PG_HOST=project-postgres`nPG_PORT=5432`nPG_DATABASE=$taskDb`nPG_USER=$taskUser`nPG_PASSWORD=$taskPass`n", [Text.UTF8Encoding]::new($false))
    Get-Content -LiteralPath '.env' | ForEach-Object { if ($_ -match '^([A-Z_]+)=(.*)$') { $taskValues[$matches[1]]=$matches[2] } }
}

# 本地共享容器约定与 project-mysql/project-redis 一致：单实例 paradedb（postgres + pgvector + pg_search）。
docker inspect project-postgres *> $null
if ($LASTEXITCODE -ne 0) {
    $taskPgRoot = New-LocalSecret
    docker run -d --name project-postgres --restart unless-stopped `
        --network ${env:EXTERNAL_DOCKER_NETWORK:-project_default} `
        -e POSTGRES_PASSWORD=$taskPgRoot -e TZ=Asia/Shanghai `
        -v project_postgres_data:/var/lib/postgresql/data `
        paradedb/paradedb:0.26.1-pg17
    if ($LASTEXITCODE -ne 0) { throw '创建 project-postgres 容器失败。' }
    Write-Host '已创建 project-postgres 容器，等待就绪...'
    for ($i = 0; $i -lt 30; $i++) {
        docker exec project-postgres pg_isready -U postgres *> $null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 2
    }
}
$taskPgRoot = (docker inspect project-postgres | ConvertFrom-Json).Config.Env |
    Where-Object { $_ -like 'POSTGRES_PASSWORD=*' } | ForEach-Object { $_ -replace '^POSTGRES_PASSWORD=', '' } | Select-Object -First 1
if (!$taskPgRoot) { throw '无法自动获取 project-postgres 超级用户密码，请手动创建 .env 中的数据库用户。' }
foreach ($taskKey in @('PG_DATABASE','PG_USER')) { if ($taskValues[$taskKey] -notmatch '^[a-zA-Z0-9_]+$') { throw "Invalid $taskKey" } }
if ($taskValues['PG_PASSWORD'] -notmatch '^[a-zA-Z0-9_-]{12,}$') { throw 'PG_PASSWORD 必须为至少 12 位字母、数字、下划线或短横线。' }

$taskDb = $taskValues['PG_DATABASE']; $taskUser = $taskValues['PG_USER']; $taskPass = $taskValues['PG_PASSWORD']
docker exec -i -e "PGPASSWORD=$taskPgRoot" project-postgres psql -U postgres -v ON_ERROR_STOP=1 @"
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$taskUser') THEN
    CREATE ROLE "$taskUser" LOGIN PASSWORD '$taskPass';
  ELSE
    ALTER ROLE "$taskUser" WITH LOGIN PASSWORD '$taskPass';
  END IF;
END \$\$;
SELECT 'CREATE DATABASE "$taskDb" OWNER "$taskUser"'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = '$taskDb')\gexec
GRANT ALL PRIVILEGES ON DATABASE "$taskDb" TO "$taskUser";
"@
if ($LASTEXITCODE -ne 0) { throw '创建博客数据库失败。' }
docker compose --env-file .env -f infra/compose.yml up -d minio
if ($LASTEXITCODE -ne 0) { throw 'MinIO 启动失败。' }
Write-Host '博客数据库和 MinIO 已准备好。本地凭据保存在 .env。'
