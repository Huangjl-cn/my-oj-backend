#!/usr/bin/env bash
# deploy.sh 部署后端的测试：假的 docker 命令只记下调用、按状态文件回答，不连任何真东西。
# 主要看 compose 里新加的服务（Redis 这类）：切换后端之前先起来；起不来就不切换；已有的服务不碰。
# 用法：bash deploy/server/tests/deploy-test.sh（要 bash、flock、tar、gzip）
set -u
HERE=$(cd -- "$(dirname -- "$0")" && pwd)
REPO=$(cd -- "$HERE/.." && pwd)
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
pass=0; failn=0
ok() { if "$@"; then pass=$((pass+1)); echo "PASS $NAME"; else failn=$((failn+1)); echo "FAIL $NAME"; fi; }

mkdir -p "$T/my-oj/.deploy" "$T/my-oj/oj-backend" "$T/bin" "$T/state" "$T/pkg"
cat >"$T/conf" <<CONF
MY_OJ_DIR=$T/my-oj
SANDBOX_DIR=$T/sandbox
CONF

compose_file() {
    # 参数：服务名……（compose 里只放服务名，假 docker 只认 services 下两格缩进的键）
    printf 'name: my-oj\nservices:\n'
    local s
    for s in "$@"; do printf '  %s:\n    image: %s\n' "$s" "$s"; done
    printf 'volumes:\n  my-oj-db-data:\n'
}
compose_file my-oj-db my-oj-backend my-oj-frontend >"$T/my-oj/docker-compose.yml"
printf 'my-oj-db\nmy-oj-backend\nmy-oj-frontend\n' >"$T/state/containers"

# 假 docker：调用记进 calls；compose ps -a --services 读 state/containers；
# FAKE_UP_FAIL 里的服务 up 失败；FAKE_CONFIG_FAIL=1 时 compose config -q 失败（.env 缺变量）
cat >"$T/bin/docker" <<'STUB'
#!/usr/bin/env bash
state=$FAKE_STATE
echo "docker $*" >>"$state/calls"
if [[ $1 == compose ]]; then
    shift
    file=""
    while [[ $1 == --project-directory || $1 == -f ]]; do
        [[ $1 == -f ]] && file=$2
        shift 2
    done
    case "$1" in
        config)
            if [[ $2 == -q ]]; then [[ ${FAKE_CONFIG_FAIL:-0} == 1 ]] && exit 1; exit 0; fi
            awk '/^services:/ { s = 1; next } /^[^ ]/ { s = 0 } s && /^  [a-z0-9-]+:$/ { gsub(/[ :]/, ""); print }' "$file"
            ;;
        ps) cat "$state/containers" ;;
        up)
            svc=${*: -1}
            if [[ " ${FAKE_UP_FAIL:-} " == *" $svc "* ]]; then
                grep -qx "$svc" "$state/containers" || echo "$svc" >>"$state/containers"
                exit 1
            fi
            grep -qx "$svc" "$state/containers" || echo "$svc" >>"$state/containers"
            ;;
        rm)
            svc=${*: -1}
            grep -vx "$svc" "$state/containers" >"$state/containers.new"; mv "$state/containers.new" "$state/containers"
            ;;
        logs) echo "FAKE-CONTAINER-LOG secret=should-not-be-public" ;;
    esac
    exit 0
fi
case "$1" in
    inspect) echo "running healthy" ;;
    images) : ;;
    buildx) exit 1 ;;
esac
exit 0
STUB
chmod +x "$T/bin/docker"

make_package() {
    rm -rf "$T/pkg" && mkdir -p "$T/pkg"
    echo jar >"$T/pkg/my-oj.jar"
    echo 'FROM scratch' >"$T/pkg/Dockerfile"
    compose_file "$@" >"$T/pkg/docker-compose.yml"
    tar -czf "$T/package.tar.gz" -C "$T/pkg" my-oj.jar Dockerfile docker-compose.yml
}

unset SSH_CONNECTION SSH_ORIGINAL_COMMAND
export MY_OJ_DEPLOY_CONF=$T/conf FAKE_STATE=$T/state PATH="$T/bin:$PATH"
D="$REPO/deploy.sh"
line_of() { grep -n -- "$1" "$T/state/calls" | head -n 1 | cut -d: -f1; }

make_package my-oj-db my-oj-redis my-oj-backend my-oj-frontend
: >"$T/state/calls"
NAME="新加的服务先起来、等健康，再切换后端"
out=$(bash "$D" backend abc1234 <"$T/package.tar.gz" 2>&1); rc=$?
redis_up=$(line_of 'up -d --no-deps --wait --wait-timeout [0-9]* my-oj-redis')
backend_up=$(line_of 'up -d --no-deps --force-recreate my-oj-backend')
ok test $rc -eq 0 -a -n "$redis_up" -a -n "$backend_up" -a "${redis_up:-0}" -lt "${backend_up:-0}"
NAME="已有的服务（数据库、nginx）不碰"
ok test -z "$(grep -E 'compose .* (up|rm|restart|stop).* my-oj-(db|frontend)$' "$T/state/calls")"
NAME="线上的 compose 文件换成了新的，后端记成新版本"
ok test -n "$(grep -x '  my-oj-redis:' "$T/my-oj/docker-compose.yml")" -a "$(cat "$T/my-oj/.deploy/backend/current")" = abc1234

: >"$T/state/calls"
NAME="再部署一次：服务都有容器了，不再起任何服务"
out=$(bash "$D" backend abc5678 <"$T/package.tar.gz" 2>&1); rc=$?
ok test $rc -eq 0 -a -z "$(grep -- '--wait' "$T/state/calls")" -a -n "$(line_of 'force-recreate my-oj-backend')"

make_package my-oj-db my-oj-redis my-oj-backend my-oj-frontend my-oj-extra
: >"$T/state/calls"
NAME="新服务起不来：删掉这次建的容器，后端不切换，部署失败"
out=$(FAKE_UP_FAIL=my-oj-extra bash "$D" backend abc9999 <"$T/package.tar.gz" 2>&1); rc=$?
ok test $rc -ne 0 -a -z "$(line_of 'force-recreate my-oj-backend')" -a -n "$(line_of 'rm -fs my-oj-extra')" \
    -a "$(cat "$T/my-oj/.deploy/backend/current")" = abc5678 -a -z "$(grep -x my-oj-extra "$T/state/containers")"
NAME="新服务起不来：输出说清楚，容器日志只进服务器上的部署日志"
ok test -n "$(grep '新服务 my-oj-extra 没有起来' <<<"$out")" -a -z "$(grep FAKE-CONTAINER-LOG <<<"$out")" \
    -a -n "$(grep FAKE-CONTAINER-LOG "$T/my-oj/.deploy/deploy.log")"

: >"$T/state/calls"
NAME="下次部署再试：这次起来了就切换后端"
out=$(bash "$D" backend abc9999 <"$T/package.tar.gz" 2>&1); rc=$?
ok test $rc -eq 0 -a -n "$(line_of 'wait-timeout [0-9]* my-oj-extra')" -a "$(cat "$T/my-oj/.deploy/backend/current")" = abc9999

make_package my-oj-db my-oj-redis my-oj-backend my-oj-frontend my-oj-new
: >"$T/state/calls"
NAME=".env 缺变量（compose 校验不过）：什么都不动"
before=$(cat "$T/my-oj/docker-compose.yml")
out=$(FAKE_CONFIG_FAIL=1 bash "$D" backend abcdef0 <"$T/package.tar.gz" 2>&1); rc=$?
ok test $rc -ne 0 -a -n "$(grep '线上没有任何改动' <<<"$out")" -a "$before" = "$(cat "$T/my-oj/docker-compose.yml")" \
    -a -z "$(grep -E 'compose .* up ' "$T/state/calls")" -a -z "$(grep 'docker build' "$T/state/calls")"

echo "passed $pass, failed $failn"
[ "$failn" -eq 0 ]
