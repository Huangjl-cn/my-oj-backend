#!/usr/bin/env bash
# MyOJ 数据库备份：导出 → 压缩 → 本地留最近 3 份 → 传阿里云 OSS（只能写的子账号，桶里 30 天后自动删）。
#
# 由 setup-server.sh --backup 装到 /opt/my-oj-deploy/backup.sh（root 所有，旁边是上传用的 oss_put.py），
# systemd 定时任务 my-oj-backup.timer 每天凌晨以部署账号执行 `backup.sh run`。也可以手动执行：
#   sudo -u deploy /opt/my-oj-deploy/backup.sh run              备份一次
#   sudo -u deploy /opt/my-oj-deploy/backup.sh list             本地有哪些备份
#   sudo -u deploy /opt/my-oj-deploy/backup.sh verify [文件]    恢复演练：恢复进临时库 oj_db_verify，逐表核对行数后删掉
#   sudo -u deploy /opt/my-oj-deploy/backup.sh restore <文件> --yes
#        文件可以只写文件名（在备份目录里找），例如 oj_db-20261209-172611.sql.gz
#        用备份覆盖线上库：先把现在的库另存一份，停后端，删库重建再导入，最后启动后端
#
# 导出用 mysqldump --single-transaction（InnoDB 一致性快照，不锁表，网站照常用），在数据库容器里以 root 执行；
# root 密码用容器自己的环境变量 MYSQL_ROOT_PASSWORD，不经过本脚本。OSS 的 AccessKey 从 .env 读（OSS_BACKUP_*），
# 只作为环境变量交给上传程序，不出现在命令行、输出和日志里。日志：$MY_OJ_DIR/.deploy/backup.log。

set -Eeuo pipefail
umask 077

readonly DEFAULT_CONFIG=/etc/my-oj-deploy.conf
readonly DB_CONTAINER=my-oj-db
readonly BACKEND_CONTAINER=my-oj-backend
readonly DB_NAME=oj_db
readonly VERIFY_DB=oj_db_verify
readonly KEEP_LOCAL=3
readonly OSS_PREFIX=mysql/
SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
readonly SCRIPT_DIR START_DIR=$PWD
# sudo -u / runuser 不换目录：在 /root 这类部署账号进不去的目录里执行时，GNU find 会报
# 「Failed to restore initial working directory」并返回 1，pipefail 下整条命令就算失败了。所以先换到 /
cd /

LOG_FILE=""

log() {
    local line
    line="[$(date '+%F %T')] $*"
    printf '%s\n' "$line"
    if [[ -n $LOG_FILE ]]; then
        printf '%s\n' "$line" >>"$LOG_FILE" 2>/dev/null || true
    fi
}

fail() {
    log "失败：$*"
    exit 1
}

# set -e 让脚本在没预料到的地方停下时，至少说一句停在哪
trap 'log "失败：脚本第 $LINENO 行的命令出错"' ERR

usage() {
    cat <<'EOF'
用法：
  backup.sh run                    备份一次
  backup.sh list                   本地有哪些备份
  backup.sh verify [文件]          恢复演练（默认最新一份）
  backup.sh restore <文件> --yes   用备份覆盖线上库
EOF
    exit 2
}

# region 配置

config_file=$DEFAULT_CONFIG
# 测试时可以用环境变量换配置文件；通过 SSH 调用时不接受
if [[ -z ${SSH_CONNECTION:-} && -n ${MY_OJ_DEPLOY_CONF:-} ]]; then
    config_file=$MY_OJ_DEPLOY_CONF
fi
[[ -r $config_file ]] || fail "找不到配置文件 $config_file（先在服务器上运行 setup-server.sh）"
MY_OJ_DIR=$(sed -n 's/^MY_OJ_DIR=//p' "$config_file" | tail -n 1)
[[ $MY_OJ_DIR == /* && -f $MY_OJ_DIR/.env ]] || fail "配置文件里的 MY_OJ_DIR 不对：${MY_OJ_DIR:-（空）}"
readonly MY_OJ_DIR
readonly ENV_FILE=$MY_OJ_DIR/.env
readonly BACKUP_DIR=$MY_OJ_DIR/backups
readonly STATE_DIR=$MY_OJ_DIR/.deploy
if [[ -d $STATE_DIR && -w $STATE_DIR ]]; then
    LOG_FILE=$STATE_DIR/backup.log
fi

# 数据库命令在容器里执行。测试时可以换成在本机直接执行（BACKUP_DB_EXEC=env，PATH 里放假的 mysqldump / mysql）
DB_EXEC=(docker exec -i "$DB_CONTAINER")
TESTING=false
if [[ -z ${SSH_CONNECTION:-} && -n ${BACKUP_DB_EXEC:-} ]]; then
    read -r -a DB_EXEC <<<"$BACKUP_DB_EXEC"
    TESTING=true
fi
readonly DB_EXEC TESTING

# 容器里的 shell 先把 root 密码放进 MYSQL_PWD（mysql 客户端读它），命令行上就没有密码
# shellcheck disable=SC2016
readonly AS_ROOT='MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; export MYSQL_PWD;'

# 读 .env 里的一个值（不 source 整个文件，免得把所有秘密带进环境）
env_value() {
    local value
    value=$(sed -n "s/^[[:space:]]*$1=//p" "$ENV_FILE" | tail -n 1)
    value=${value%$'\r'}
    if [[ $value == \"*\" || $value == \'*\' ]]; then
        value=${value:1:${#value}-2}
    fi
    printf '%s' "$value"
}

# endregion

# region 数据库

db_sh() {
    "${DB_EXEC[@]}" sh -c "$1"
}

# sql <库，可以为空> <SQL>：以 root 执行，SQL 从标准输入进去，输出不带表头
sql() {
    printf '%s\n' "$2" | db_sh "$AS_ROOT exec mysql -uroot -N -B --default-character-set=utf8mb4 $1"
}

check_db_running() {
    $TESTING && return 0
    [[ $(docker inspect -f '{{.State.Running}}' "$DB_CONTAINER" 2>/dev/null || true) == true ]] ||
        fail "数据库容器 $DB_CONTAINER 没在运行"
}

# 导出到一个 .gz 文件：先写临时文件，检查压缩完整、导出带结束标记，再改名
dump_to() {
    local target=$1 tmp
    tmp="$(dirname -- "$target")/.$(basename -- "$target").part"
    rm -f -- "$tmp"
    if ! db_sh "$AS_ROOT exec mysqldump -uroot --single-transaction --quick --routines --triggers --events \
            --hex-blob --no-tablespaces --set-gtid-purged=OFF --default-character-set=utf8mb4 $DB_NAME" |
        nice -n 10 gzip -6 >"$tmp"; then
        rm -f -- "$tmp"
        fail "导出失败（看上面 mysqldump 的报错）"
    fi
    if ! gzip -t -- "$tmp" 2>/dev/null; then
        rm -f -- "$tmp"
        fail "压缩文件损坏"
    fi
    if ! gzip -dc -- "$tmp" | tail -n 1 | grep -q '^-- Dump completed'; then
        rm -f -- "$tmp"
        fail "导出不完整（文件末尾没有 mysqldump 的结束标记）"
    fi
    mv -f -- "$tmp" "$target"
}

# endregion

# 备份文件：绝对路径；相对路径按执行时所在的目录；只写文件名时也在备份目录里找
backup_file() {
    local file=$1
    if [[ -z $file || $file == /* ]]; then
        printf '%s' "$file"
    elif [[ -f $START_DIR/$file ]]; then
        printf '%s' "$START_DIR/$file"
    else
        printf '%s' "$BACKUP_DIR/$file"
    fi
}

lock() {
    mkdir -p -- "$BACKUP_DIR"
    exec 9>"$BACKUP_DIR/.lock"
    flock -n 9 || fail "已经有一个备份、演练或恢复在进行"
}

human() {
    numfmt --to=iec-i --suffix=B "$1" 2>/dev/null || printf '%s 字节' "$1"
}

newest_backup() {
    find "$BACKUP_DIR" -maxdepth 1 -type f -name "$DB_NAME-*.sql.gz" -printf '%T@ %p\n' 2>/dev/null |
        sort -rn | head -n 1 | cut -d' ' -f2-
}

# 本地只留最近的几份（OSS 上的由桶的生命周期规则删）
prune_local() {
    local old
    find "$BACKUP_DIR" -maxdepth 1 -type f -name "$DB_NAME-*.sql.gz" -printf '%T@ %p\n' |
        sort -rn | tail -n +$((KEEP_LOCAL + 1)) | cut -d' ' -f2- |
        while IFS= read -r old; do
            rm -f -- "$old"
            log "删除本地旧备份 $(basename -- "$old")"
        done
}

upload() {
    local file=$1 key=$2 bucket endpoint id secret
    bucket=$(env_value OSS_BACKUP_BUCKET)
    endpoint=$(env_value OSS_BACKUP_ENDPOINT)
    id=$(env_value OSS_BACKUP_ACCESS_KEY_ID)
    secret=$(env_value OSS_BACKUP_ACCESS_KEY_SECRET)
    if [[ -z $bucket || -z $endpoint || -z $id || -z $secret ]]; then
        fail "没配 OSS（.env 里缺 OSS_BACKUP_*，见 deploy/.env.example），这次的备份只留在本地：$file"
    fi
    log "上传到 OSS：$bucket/$key"
    if ! OSS_BACKUP_BUCKET=$bucket OSS_BACKUP_ENDPOINT=$endpoint \
        OSS_BACKUP_ACCESS_KEY_ID=$id OSS_BACKUP_ACCESS_KEY_SECRET=$secret \
        OSS_BACKUP_SCHEME=$(env_value OSS_BACKUP_SCHEME) OSS_BACKUP_CONNECT=$(env_value OSS_BACKUP_CONNECT) \
        python3 "$SCRIPT_DIR/oss_put.py" "$file" "$key"; then
        fail "传 OSS 失败，这次的备份只留在本地：$file"
    fi
}

run_backup() {
    local started name final size
    started=$(date +%s)
    lock
    check_db_running
    name="$DB_NAME-$(date '+%Y%m%d-%H%M%S').sql.gz"
    final=$BACKUP_DIR/$name
    log "导出 $DB_NAME"
    dump_to "$final"
    size=$(stat -c %s -- "$final")
    log "导出完成：$name（$(human "$size")）"
    prune_local
    upload "$final" "$OSS_PREFIX$name"
    log "备份完成：$name，$(human "$size")，用时 $(($(date +%s) - started)) 秒，已传到 OSS"
}

list_backups() {
    local found=false line
    while IFS= read -r line; do
        found=true
        printf '%s\n' "$line"
    done < <(find "$BACKUP_DIR" -maxdepth 1 -type f -name "$DB_NAME-*.sql.gz" \
        -printf '%TY-%Tm-%Td %TH:%TM  %s  %f\n' 2>/dev/null | sort -r |
        while read -r day time bytes file; do printf '%s %s  %8s  %s\n' "$day" "$time" "$(human "$bytes")" "$file"; done)
    $found || printf '本地还没有备份（%s）\n' "$BACKUP_DIR"
}

# 恢复演练：备份恢复进临时库，和线上逐表比行数（备份之后新增的数据当然不在备份里），最后删掉临时库
verify_backup() {
    local file live restored counts tables=0 backup_rows=0 live_rows=0 line name in_backup in_live query
    file=$(backup_file "${1:-}")
    lock
    check_db_running
    [[ -n $file ]] || file=$(newest_backup)
    [[ -n $file && -f $file ]] || fail "找不到备份文件${file:+：$file}"
    log "恢复演练：$(basename -- "$file") → 临时库 $VERIFY_DB"
    sql "" "DROP DATABASE IF EXISTS $VERIFY_DB; CREATE DATABASE $VERIFY_DB CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
    trap 'sql "" "DROP DATABASE IF EXISTS $VERIFY_DB;" >/dev/null 2>&1 || true' EXIT
    gzip -dc -- "$file" | db_sh "$AS_ROOT exec mysql -uroot --default-character-set=utf8mb4 $VERIFY_DB" ||
        fail "恢复失败（看上面的报错）"

    live=$(sql "" "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = '$DB_NAME' AND TABLE_TYPE = 'BASE TABLE' ORDER BY 1;")
    restored=$(sql "" "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = '$VERIFY_DB' AND TABLE_TYPE = 'BASE TABLE' ORDER BY 1;")
    if [[ $live != "$restored" ]]; then
        log "备份里的表和线上不一致："
        diff <(printf '%s\n' "$restored") <(printf '%s\n' "$live") | sed -n 's/^</    只在备份里：/p; s/^>/    只在线上：/p' || true
        fail "恢复演练没通过"
    fi
    query=""
    while IFS= read -r name; do
        [[ -n $name ]] || continue
        [[ $name =~ ^[A-Za-z0-9_]+$ ]] || fail "表名不认识：$name"
        query+="${query:+ UNION ALL }SELECT '$name', (SELECT COUNT(*) FROM \`$VERIFY_DB\`.\`$name\`), (SELECT COUNT(*) FROM \`$DB_NAME\`.\`$name\`)"
    done <<<"$restored"
    [[ -n $query ]] || fail "备份里一张表都没有"
    counts=$(sql "" "$query;")
    printf '    %-32s %12s %12s\n' 表 备份里 线上现在
    while IFS=$'\t' read -r name in_backup in_live; do
        [[ -n $name ]] || continue
        tables=$((tables + 1))
        backup_rows=$((backup_rows + in_backup))
        live_rows=$((live_rows + in_live))
        printf '    %-32s %12s %12s\n' "$name" "$in_backup" "$in_live"
    done <<<"$counts"
    log "恢复演练通过：$tables 张表，备份里 $backup_rows 行（线上现在 $live_rows 行，备份之后新增的不在备份里）"
    sql "" "DROP DATABASE IF EXISTS $VERIFY_DB;"
    trap - EXIT
}

# 用备份覆盖线上库。先另存现在的库，出了问题还能用它再恢复一次
restore_backup() {
    local file confirm=${2:-} safety
    file=$(backup_file "${1:-}")
    [[ -n $file && -f $file ]] || fail "找不到备份文件：${file:-（没给）}"
    [[ $confirm == --yes ]] || fail "这会用备份覆盖线上库 $DB_NAME，备份之后的数据都会丢。确认后加 --yes 再执行"
    lock
    check_db_running
    safety=$BACKUP_DIR/$DB_NAME-$(date '+%Y%m%d-%H%M%S')-pre-restore.sql.gz
    log "先把现在的库另存为 $(basename -- "$safety")"
    dump_to "$safety"
    log "停后端（恢复期间网站不可用）"
    $TESTING || docker stop "$BACKEND_CONTAINER" >/dev/null
    sql "" "DROP DATABASE $DB_NAME; CREATE DATABASE $DB_NAME CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;"
    if ! gzip -dc -- "$file" | db_sh "$AS_ROOT exec mysql -uroot --default-character-set=utf8mb4 $DB_NAME"; then
        fail "导入失败，后端还停着。恢复前另存的那份是 $safety，可以用它再恢复一次"
    fi
    log "启动后端（启动时 Flyway 会补上备份之后加的表结构变更）"
    $TESTING || docker start "$BACKEND_CONTAINER" >/dev/null
    log "恢复完成：$(basename -- "$file")"
}

case ${1:-} in
    run) run_backup ;;
    list) list_backups ;;
    verify) verify_backup "${2:-}" ;;
    restore) restore_backup "${2:-}" "${3:-}" ;;
    *) usage ;;
esac
