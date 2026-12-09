#!/usr/bin/env bash
# backup.sh + oss_put.py 的端到端测试：假的 mysqldump / mysql、假 OSS（tests/fake_oss.py），不连任何真东西。
# 用法：bash deploy/server/tests/backup-test.sh（要 bash、python3、gzip、flock）
set -u
HERE=$(cd -- "$(dirname -- "$0")" && pwd)
REPO=$(cd -- "$HERE/.." && pwd)
T=$(mktemp -d)
PORT=18$((RANDOM % 900 + 100))
pass=0; failn=0
ok() { if "$@"; then pass=$((pass+1)); echo "PASS $NAME"; else failn=$((failn+1)); echo "FAIL $NAME"; fi; }

mkdir -p "$T/my-oj/.deploy" "$T/bin" "$T/oss"
cat >"$T/conf" <<CONF
MY_OJ_DIR=$T/my-oj
CONF
write_env() {
    cat >"$T/my-oj/.env" <<ENV
MYSQL_ROOT_PASSWORD=should-not-be-needed
OSS_BACKUP_BUCKET=myoj-backup
OSS_BACKUP_ENDPOINT=oss-cn-beijing-internal.aliyuncs.com
OSS_BACKUP_ACCESS_KEY_ID=test-ak
OSS_BACKUP_ACCESS_KEY_SECRET="$1"
OSS_BACKUP_SCHEME=http
OSS_BACKUP_CONNECT=127.0.0.1:$PORT
ENV
}
# 假 mysqldump：DUMP_MODE=ok / fail / truncated
cat >"$T/bin/mysqldump" <<'STUB'
#!/bin/sh
case ${DUMP_MODE:-ok} in
  fail) echo "mysqldump: Got error: 2002 (fake)" >&2; exit 2 ;;
  truncated) printf -- '-- MySQL dump\nCREATE TABLE question (id bigint);\n' ;;
  *) printf -- '-- MySQL dump\nCREATE TABLE question (id bigint);\nINSERT INTO question VALUES (1),(2);\n-- Dump completed on 2026-12-09 12:00:00\n' ;;
esac
STUB
# 假 mysql：按输入内容回答恢复演练要问的几种查询
cat >"$T/bin/mysql" <<'STUB'
#!/bin/sh
input=$(cat)
case $input in
  *"information_schema.TABLES"*) printf 'question\nuser\n' ;;
  *"UNION ALL"*) printf 'question\t2\t5\nuser\t3\t4\n' ;;
  *) : ;;
esac
STUB
chmod +x "$T/bin/mysqldump" "$T/bin/mysql"

python3 "$HERE/fake_oss.py" "$PORT" good-secret "$T/oss" &
OSS_PID=$!
trap 'kill $OSS_PID 2>/dev/null; rm -rf "$T"' EXIT
sleep 0.7

unset SSH_CONNECTION
export MY_OJ_DEPLOY_CONF=$T/conf BACKUP_DB_EXEC=env PATH="$T/bin:$PATH"
B="$REPO/backup.sh"

write_env good-secret
NAME="备份一次：导出、本地文件、传到假 OSS"
out=$(bash "$B" run 2>&1); rc=$?
ok test $rc -eq 0
NAME="本地有一份 .sql.gz，内容完整，权限 600"
f=$(ls "$T/my-oj/backups"/oj_db-*.sql.gz 2>/dev/null | head -1)
ok test -n "$f" -a "$(gzip -dc "$f" | tail -n1 | cut -c1-17)" = "-- Dump completed" -a "$(stat -c %a "$f")" = 600
NAME="OSS 上收到同一个文件（mysql/ 前缀）"
ok cmp -s "$f" "$T/oss/mysql__$(basename "$f")"
NAME="输出和日志里没有密钥"
ok bash -c "! grep -q 'good-secret' <<<\"$out\" && ! grep -q 'good-secret' \"$T/my-oj/.deploy/backup.log\""

NAME="连跑几次只留最近 3 份"
for i in 1 2 3; do sleep 1.1; bash "$B" run >/dev/null 2>&1; done
ok test "$(ls "$T/my-oj/backups"/oj_db-*.sql.gz | wc -l)" -eq 3

NAME="同名文件不覆盖（forbid-overwrite → FileAlreadyExists，立刻失败不重试）"
latest=$(ls -t "$T/my-oj/backups"/oj_db-*.sql.gz | head -1)
start=$(date +%s)
out=$(OSS_BACKUP_BUCKET=myoj-backup OSS_BACKUP_ENDPOINT=oss-cn-beijing-internal.aliyuncs.com OSS_BACKUP_ACCESS_KEY_ID=test-ak \
  OSS_BACKUP_ACCESS_KEY_SECRET=good-secret OSS_BACKUP_SCHEME=http OSS_BACKUP_CONNECT=127.0.0.1:$PORT \
  python3 "$REPO/oss_put.py" "$latest" "mysql/$(basename "$latest")" 2>&1); rc=$?
ok test $rc -ne 0 -a $(( $(date +%s) - start )) -lt 5 -a -n "$(grep FileAlreadyExists <<<"$out")"

NAME="密钥不对：签名不符，立刻失败，本地备份留着"
write_env wrong-secret
sleep 1.1; before=$(ls "$T/my-oj/backups" | wc -l)
start=$(date +%s); out=$(bash "$B" run 2>&1); rc=$?
ok test $rc -ne 0 -a $(( $(date +%s) - start )) -lt 8 -a -n "$(grep SignatureDoesNotMatch <<<"$out")" -a -n "$(grep '只留在本地' <<<"$out")"
NAME="密钥不对时也不把密钥打出来"
ok bash -c "! grep -q 'wrong-secret' <<<\"$out\""

NAME="没配 OSS：说清楚缺什么，本地照样备份"
printf 'MYSQL_ROOT_PASSWORD=x\n' >"$T/my-oj/.env"
sleep 1.1; out=$(bash "$B" run 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '没配 OSS' <<<"$out")"

write_env good-secret
NAME="mysqldump 失败：报错，不留半截文件"
sleep 1.1; out=$(DUMP_MODE=fail bash "$B" run 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '导出失败' <<<"$out")" -a -z "$(ls -A "$T/my-oj/backups" | grep '\.part$')"
NAME="导出被截断（没有结束标记）：报错，不当成备份"
before=$(ls "$T/my-oj/backups"/oj_db-*.sql.gz | wc -l)
sleep 1.1; out=$(DUMP_MODE=truncated bash "$B" run 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '导出不完整' <<<"$out")" -a "$(ls "$T/my-oj/backups"/oj_db-*.sql.gz | wc -l)" -eq "$before"

NAME="list 列出本地备份"
out=$(bash "$B" list 2>&1)
ok test "$(grep -c 'oj_db-' <<<"$out")" -eq 3

NAME="恢复演练：逐表列出行数并通过"
out=$(bash "$B" verify 2>&1); rc=$?
ok test $rc -eq 0 -a -n "$(grep '恢复演练通过：2 张表，备份里 5 行' <<<"$out")"

NAME="恢复不带 --yes 不动手"
out=$(bash "$B" restore "$latest" 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '确认后加 --yes' <<<"$out")"

NAME="恢复带 --yes：先另存一份 pre-restore，再导入"
out=$(bash "$B" restore "$latest" --yes 2>&1); rc=$?
ok test $rc -eq 0 -a -n "$(ls "$T/my-oj/backups" | grep pre-restore)" -a -n "$(grep '恢复完成' <<<"$out")"

NAME="恢复时只写文件名：在备份目录里找"
out=$(bash "$B" restore "$(basename "$latest")" --yes 2>&1); rc=$?
ok test $rc -eq 0 -a -n "$(grep '恢复完成' <<<"$out")"

# sudo -u / runuser 不换目录：在执行账号进不去的目录（比如 /root）里执行。
# GNU find 在这种目录里会报「Failed to restore initial working directory」并返回 1（bfs 不会，这一项在 GNU find 上才有意义）
NAME="在进不去的目录里执行：恢复演练照样通过"
mkdir -p "$T/locked"
out=$(cd "$T/locked" && chmod 000 . && bash "$B" verify 2>&1); rc=$?
chmod 755 "$T/locked"
ok test $rc -eq 0 -a -n "$(grep '恢复演练通过' <<<"$out")"

NAME="没预料到的错误：说出停在第几行，不悄悄退出"
mkdir -p "$T/badbin"
printf '#!/bin/sh\nexit 3\n' >"$T/badbin/sort"; chmod +x "$T/badbin/sort"
out=$(PATH="$T/badbin:$PATH" bash "$B" verify 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '失败：脚本第 [0-9]* 行的命令出错' <<<"$out")"

NAME="同时只能跑一个（锁）"
exec 8>"$T/my-oj/backups/.lock"; flock -n 8
out=$(bash "$B" run 2>&1); rc=$?
exec 8>&-
ok test $rc -ne 0 -a -n "$(grep '已经有一个' <<<"$out")"

echo "passed $pass, failed $failn"
[ "$failn" -eq 0 ]
