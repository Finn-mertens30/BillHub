#!/usr/bin/env bash
# BillHub 备份脚本：用 pg_dump 导出 PostgreSQL（docker compose 里的 postgres 服务），gzip 压缩保存到 backups/。
# 用法：bash scripts/backup.sh [--keep N]     # 默认保留最近 14 份；--keep 指定保留份数
# 说明：在项目根目录（或任意目录）执行均可，脚本会自动切到项目根目录并读取 .env 里的数据库账号。
set -euo pipefail

cd "$(dirname "$0")/.."

KEEP=14
while [ $# -gt 0 ]; do
  case "$1" in
    --keep)
      KEEP="${2:-}"
      shift 2 || { echo "--keep 需要一个数字" >&2; exit 2; }
      ;;
    -h|--help)
      sed -n '2,4p' "$0"
      exit 0
      ;;
    *)
      echo "未知参数: $1（用法：bash scripts/backup.sh [--keep N]）" >&2
      exit 2
      ;;
  esac
done
case "$KEEP" in
  ''|*[!0-9]*|0)
    echo "--keep 需要是正整数" >&2
    exit 2
    ;;
esac

if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
fi
DB_USER="${POSTGRES_USER:-billhub}"
DB_NAME="${POSTGRES_DB:-billhub}"

if ! RUNNING="$(docker compose ps --status running --services 2>/dev/null)" \
  || ! printf '%s\n' "$RUNNING" | grep -qx 'postgres'; then
  echo "postgres 容器未运行。请先在项目根目录执行：docker compose up -d" >&2
  exit 1
fi

mkdir -p backups
STAMP="$(date +%Y%m%d_%H%M%S)"
OUT="backups/billhub_${STAMP}.sql.gz"

if ! docker compose exec -T postgres pg_dump -U "$DB_USER" -d "$DB_NAME" --no-owner --no-privileges | gzip > "$OUT"; then
  rm -f "$OUT"
  echo "备份失败：pg_dump 执行出错（检查 .env 里的 POSTGRES_USER / POSTGRES_DB 与容器状态）" >&2
  exit 1
fi
if [ ! -s "$OUT" ]; then
  rm -f "$OUT"
  echo "备份失败：$OUT 为空" >&2
  exit 1
fi

# 只保留最近 KEEP 份
ls -1t backups/billhub_*.sql.gz 2>/dev/null | tail -n +$((KEEP + 1)) | xargs -r rm -f

COUNT="$(ls -1 backups/billhub_*.sql.gz 2>/dev/null | wc -l | tr -d ' ')"
echo "备份完成：$OUT（$(du -h "$OUT" | cut -f1)），backups/ 下现有 ${COUNT} 份，保留最近 ${KEEP} 份"
