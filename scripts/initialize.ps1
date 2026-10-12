$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path $PSScriptRoot -Parent
Set-Location $taskRoot
if (!(Test-Path -LiteralPath '.env')) {
    function New-LocalSecret { [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(18)).ToLowerInvariant() }
    $taskEnv = @"
MYSQL_HOST=project-mysql
MYSQL_PORT=3306
MYSQL_DATABASE=island_blog
MYSQL_USER=island_blog
MYSQL_PASSWORD=$(New-LocalSecret)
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
$taskMysql = docker inspect project-mysql | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw '未找到 project-mysql 容器，请启动本地 MySQL。' }
$taskRootPassword = ($taskMysql.Config.Env | Where-Object { $_ -like 'MYSQL_ROOT_PASSWORD=*' }) -replace '^MYSQL_ROOT_PASSWORD=', ''
if (!$taskRootPassword) { throw '无法自动获取本地 MySQL 初始化信息，请手动创建 .env 中的数据库用户。' }
# Restrict interpolation to known safe generated values and identifiers.
foreach ($taskKey in @('MYSQL_DATABASE','MYSQL_USER')) { if ($taskValues[$taskKey] -notmatch '^[a-zA-Z0-9_]+$') { throw "Invalid $taskKey" } }
if ($taskValues['MYSQL_PASSWORD'] -notmatch '^[a-zA-Z0-9_-]{12,}$') { throw 'MYSQL_PASSWORD 必须为至少 12 位字母、数字、下划线或短横线。' }
$taskSql = "CREATE DATABASE IF NOT EXISTS ``$($taskValues['MYSQL_DATABASE'])`` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE USER IF NOT EXISTS '$($taskValues['MYSQL_USER'])'@'%' IDENTIFIED BY '$($taskValues['MYSQL_PASSWORD'])'; GRANT ALL PRIVILEGES ON ``$($taskValues['MYSQL_DATABASE'])``.* TO '$($taskValues['MYSQL_USER'])'@'%';"
$taskSql | docker exec -i -e "MYSQL_PWD=$taskRootPassword" project-mysql mysql -u root
if ($LASTEXITCODE -ne 0) { throw '创建博客数据库失败。' }
docker compose --env-file .env -f infra/compose.yml up -d minio
if ($LASTEXITCODE -ne 0) { throw 'MinIO 启动失败。' }
Write-Host '博客数据库和 MinIO 已准备好。本地凭据保存在 .env。'
