#!/usr/bin/env bash
# BillHub 恢复脚本：把 backups/ 下的备份（.sql.gz 或 .sql）导入 PostgreSQL，会先清空 public schema 再导入。
# 用法：bash scripts/restore.sh backups/billhub_YYYYmmdd_HHMMSS.sql.gz [-y]
# 建议：先 docker compose stop backend frontend，恢复完成后再 docker compose up -d。
set -euo pipefail

cd "$(dirname "$0")/.."

FILE=""
ASSUME_YES=0
for arg in "$@"; do
  case "$arg" in
    -y|--yes) ASSUME_YES=1 ;;
    -h|--help)
      sed -n '2,4p' "$0"
      exit 0
      ;;
    *)
      if [ -n "$FILE" ]; then
        echo "只能指定一个备份文件" >&2
        exit 2
      fi
      FILE="$arg"
      ;;
  esac
done

if [ -z "$FILE" ] || [ ! -f "$FILE" ]; then
  echo "用法：bash scripts/restore.sh backups/billhub_YYYYmmdd_HHMMSS.sql.gz [-y]" >&2
  ls -1t backups/billhub_* 2>/dev/null | head -5 || true
  exit 2
fi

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
  echo "postgres 容器未运行。请先在项目根目录执行：docker compose up -d postgres" >&2
  exit 1
fi

echo "将把 $FILE 导入数据库 ${DB_NAME}（用户 ${DB_USER}），会先清空现有 public schema 的全部对象。"
if [ "$ASSUME_YES" -ne 1 ]; then
  printf "确认继续？[y/N] "
  read -r ans
  case "$ans" in
    y|Y|yes|YES) ;;
    *) echo "已取消"; exit 0 ;;
  esac
fi

docker compose exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 \
  -c "DROP SCHEMA public CASCADE; CREATE SCHEMA public;"

case "$FILE" in
  *.gz) gunzip -c "$FILE" | docker compose exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 >/dev/null ;;
  *)    cat "$FILE" | docker compose exec -T postgres psql -U "$DB_USER" -d "$DB_NAME" -v ON_ERROR_STOP=1 >/dev/null ;;
esac

echo "恢复完成。请重新启动服务：docker compose up -d"
