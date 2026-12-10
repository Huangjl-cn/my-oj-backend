#!/usr/bin/env bash
# MyOJ 服务器端部署脚本：放好新版本 → 切换 → 检查，检查不过就切回上一版。
#
# 由 setup-server.sh 安装到 /opt/my-oj-deploy/deploy.sh（root 所有，部署账号改不了它）。
# GitHub Actions 用部署专用的 SSH 钥匙调用本脚本；这把钥匙在 authorized_keys 里被限定为只能执行本脚本，
# ssh 命令末尾写的内容（SSH_ORIGINAL_COMMAND）就是参数。也可以在服务器上手动执行，例如：
#   sudo -u deploy /opt/my-oj-deploy/deploy.sh status
#
# 命令：
#   frontend <提交号>           从标准输入读前端包（dist/ 和 nginx.conf 的 tar.gz），部署为新版本
#   backend <提交号>            从标准输入读后端包（my-oj.jar、Dockerfile、docker-compose.yml 的 tar.gz）。
#                               表结构由后端启动时的 Flyway 迁移负责，这里不执行 SQL；旧包里多带的 create_table.sql 不理会。
#                               compose 里新加的服务（还没有容器的）先起来、等它健康，再切换后端；已有的服务不碰
#   sandbox <提交号>            从标准输入读沙箱的离线部署包（jar、Java 8、oj-runner、SHA256SUMS 的 tar.gz），
#                               放进 /opt/oj-code-sandbox/releases、切换 current、重启 systemd 服务（只有这一条 sudo）
#   rollback frontend|backend|sandbox   切回上一个版本
#   status                      显示当前版本和最近的部署记录
#
# 沙箱仓库用自己的钥匙，authorized_keys 里写的是 deploy.sh --only sandbox：这把钥匙只能部署、回滚沙箱和看状态。
#
# 仓库是公开的，GitHub Actions 的日志所有人都能看到：脚本输出只写版本号和步骤，
# 不输出容器日志、配置内容和任何秘密；排查用的容器日志只写进服务器上的部署日志（.deploy/deploy.log）。

set -Eeuo pipefail
umask 022

readonly DEFAULT_CONFIG=/etc/my-oj-deploy.conf
readonly KEEP_RELEASES=5
readonly MAX_UPLOAD_BYTES=$((400 * 1024 * 1024))
readonly HEALTH_TIMEOUT_SECONDS=300
# compose 里新加的服务（Redis 这类）从拉镜像到健康最多等多久
readonly NEW_SERVICE_TIMEOUT_SECONDS=300
readonly LOCK_WAIT_SECONDS=900

readonly BACKEND_SERVICE=my-oj-backend
readonly BACKEND_CONTAINER=my-oj-backend
readonly FRONTEND_CONTAINER=my-oj-frontend
readonly BACKEND_IMAGE=my-oj-backend
# 容器里看到的前端目录（compose 把 oj-frontend/www 挂到这里，nginx 的 root 是它下面的 current）
readonly CONTAINER_WWW=/usr/share/nginx/www

LOG_FILE=""
WORK_DIR=""

log() {
    local line
    line="[$(date '+%F %T')] $*"
    printf '%s\n' "$line"
    if [[ -n $LOG_FILE ]]; then
        printf '%s\n' "$line" >>"$LOG_FILE"
    fi
}

fail() {
    log "失败：$*"
    exit 1
}

usage() {
    cat <<'EOF'
用法：
  deploy.sh frontend <提交号>    < 前端包.tar.gz
  deploy.sh backend <提交号>     < 后端包.tar.gz
  deploy.sh sandbox <提交号>     < 沙箱包.tar.gz
  deploy.sh rollback frontend|backend|sandbox
  deploy.sh status
EOF
    exit 2
}

# region 配置

config_file=$DEFAULT_CONFIG
# 测试时可以用环境变量换配置文件；通过 SSH 调用时不接受（sshd 默认也不让客户端传环境变量）
if [[ -z ${SSH_CONNECTION:-} && -n ${MY_OJ_DEPLOY_CONF:-} ]]; then
    config_file=$MY_OJ_DEPLOY_CONF
fi
[[ -r $config_file ]] || fail "找不到配置文件 $config_file（先在服务器上运行 setup-server.sh）"
MY_OJ_DIR=$(sed -n 's/^MY_OJ_DIR=//p' "$config_file" | tail -n 1)
[[ $MY_OJ_DIR == /* && -f $MY_OJ_DIR/docker-compose.yml ]] ||
    fail "配置文件里的 MY_OJ_DIR 不对：${MY_OJ_DIR:-（空）}"
readonly MY_OJ_DIR

readonly STATE_DIR=$MY_OJ_DIR/.deploy
readonly FRONTEND_STATE=$STATE_DIR/frontend
readonly BACKEND_STATE=$STATE_DIR/backend
readonly COMPOSE_FILE=$MY_OJ_DIR/docker-compose.yml
readonly WWW_DIR=$MY_OJ_DIR/oj-frontend/www
readonly RELEASES_DIR=$WWW_DIR/releases
readonly NGINX_CONF=$MY_OJ_DIR/oj-frontend/nginx.conf

# 沙箱：systemd 服务，装在 /opt/oj-code-sandbox（第一次由沙箱仓库的 install.sh 装好）。
# setup-server.sh 让部署账号能写 releases/ 和切换 current，并且只能 sudo 重启这个服务。
readonly SANDBOX_SERVICE=oj-code-sandbox
SANDBOX_DIR=$(sed -n 's/^SANDBOX_DIR=//p' "$config_file" | tail -n 1)
readonly SANDBOX_DIR=${SANDBOX_DIR:-/opt/oj-code-sandbox}
readonly SANDBOX_RELEASES=$SANDBOX_DIR/releases
readonly SANDBOX_STATE=$STATE_DIR/sandbox
SANDBOX_HEALTH_URL=$(sed -n 's/^SANDBOX_HEALTH_URL=//p' "$config_file" | tail -n 1)
readonly SANDBOX_HEALTH_URL=${SANDBOX_HEALTH_URL:-http://127.0.0.1:8100/health}
readonly SANDBOX_HEALTH_TIMEOUT_SECONDS=90

compose() {
    docker compose --project-directory "$MY_OJ_DIR" -f "$COMPOSE_FILE" "$@"
}

cleanup() {
    if [[ -n $WORK_DIR && -d $WORK_DIR ]]; then
        rm -rf -- "$WORK_DIR"
    fi
    rm -f -- "$WWW_DIR/.nginx-candidate.conf" "$WWW_DIR/.current.tmp" "$SANDBOX_DIR/.current.tmp" 2>/dev/null || true
}

trap cleanup EXIT
trap 'log "失败：脚本第 $LINENO 行的命令出错"' ERR

# endregion

# region 收包

# 从标准输入收部署包，解到 $1。只接受普通文件和目录，路径不能跳出目标目录。
receive_package() {
    local dest=$1 archive=$WORK_DIR/package.tar.gz size
    [[ ! -t 0 ]] || fail "没有从标准输入收到部署包"
    head -c $((MAX_UPLOAD_BYTES + 1)) >"$archive"
    size=$(stat -c %s "$archive")
    ((size > 0)) || fail "部署包是空的"
    ((size <= MAX_UPLOAD_BYTES)) || fail "部署包超过 $((MAX_UPLOAD_BYTES / 1024 / 1024)) MB"
    tar -tzf "$archive" >"$WORK_DIR/package.list" || fail "部署包不是有效的 tar.gz"
    if grep -qE '(^/|(^|/)\.\.(/|$))' "$WORK_DIR/package.list"; then
        fail "部署包里有不安全的路径"
    fi
    mkdir -p -- "$dest"
    tar -xzf "$archive" -C "$dest" --no-same-owner --no-same-permissions
    if [[ -n $(find "$dest" ! -type f ! -type d -print -quit) ]]; then
        fail "部署包里只能有普通文件和目录"
    fi
    log "收到部署包（$((size / 1024)) KB）"
}

# endregion

# region 前端

current_release() {
    local link
    link=$(readlink -- "$WWW_DIR/current" 2>/dev/null) || return 0
    printf '%s\n' "${link##*/}"
}

# 版本目录名是「时间-提交号」，按名字排序就是按时间排序
list_releases() {
    find "$RELEASES_DIR" -mindepth 1 -maxdepth 1 -type d ! -name '.*' -printf '%f\n' | sort
}

# 原子地把 current 指到 releases/$1（先建临时链接再改名，nginx 不会看到半成品）
switch_frontend() {
    ln -sfn -- "releases/$1" "$WWW_DIR/.current.tmp"
    mv -Tf -- "$WWW_DIR/.current.tmp" "$WWW_DIR/current"
}

frontend_ok() {
    docker exec "$FRONTEND_CONTAINER" test -f "$CONTAINER_WWW/current/index.html" &&
        docker exec "$FRONTEND_CONTAINER" wget -q -O /dev/null http://127.0.0.1/healthz
}

# 新 nginx.conf 和线上的不同时，先在运行中的容器里用 nginx -t 检查一遍
check_nginx_candidate() {
    local src=$1
    if cmp -s -- "$src" "$NGINX_CONF"; then
        return 0
    fi
    cp -- "$src" "$WWW_DIR/.nginx-candidate.conf"
    docker exec "$FRONTEND_CONTAINER" nginx -t -q -c "$CONTAINER_WWW/.nginx-candidate.conf"
}

# 把 $1 装成线上的 nginx.conf 并 reload，失败时恢复原来的内容。
# nginx.conf 是单文件挂载，必须原地写入：换成新文件（inode 变了）容器里就看不到了。
apply_nginx_conf() {
    local src=$1 backup=$WORK_DIR/nginx.conf.backup
    if cmp -s -- "$src" "$NGINX_CONF"; then
        return 0
    fi
    cp -- "$NGINX_CONF" "$backup"
    cat -- "$src" >"$NGINX_CONF"
    if docker exec "$FRONTEND_CONTAINER" nginx -t -q && docker exec "$FRONTEND_CONTAINER" nginx -s reload; then
        log "nginx.conf 已更新并生效"
        return 0
    fi
    cat -- "$backup" >"$NGINX_CONF"
    docker exec "$FRONTEND_CONTAINER" nginx -s reload || true
    log "nginx.conf 没能生效，已恢复原来的配置"
    return 1
}

# 把上一版本自己构建出来的 js/ 和 assets/ 文件补进新版本（新版本里没有同名文件时）。
# 用户开着旧页面再切路由，会去请求旧版本按需加载的文件，删掉就会加载失败。
# 只补上一版本「自己的」文件（它的构建清单里的），所以不会一代代累积下去。
carry_over_assets() {
    local previous=$1 target=$2 manifest path count=0
    [[ -n $previous ]] || return 0
    manifest=$FRONTEND_STATE/$previous.files
    if [[ ! -f $manifest || ! -d $RELEASES_DIR/$previous ]]; then
        return 0
    fi
    while IFS= read -r path; do
        case $path in
            js/* | assets/*) ;;
            *) continue ;;
        esac
        if [[ -e $target/$path || ! -f $RELEASES_DIR/$previous/$path ]]; then
            continue
        fi
        mkdir -p -- "$(dirname -- "$target/$path")"
        cp -p -- "$RELEASES_DIR/$previous/$path" "$target/$path"
        count=$((count + 1))
    done <"$manifest"
    log "从上一版本保留了 $count 个静态文件，开着旧页面的用户不受影响"
}

prune_frontend() {
    local current name total
    local -a releases
    current=$(current_release)
    mapfile -t releases < <(list_releases)
    total=${#releases[@]}
    if ((total <= KEEP_RELEASES)); then
        return 0
    fi
    for name in "${releases[@]:0:total-KEEP_RELEASES}"; do
        if [[ $name == "$current" ]]; then
            continue
        fi
        rm -rf -- "${RELEASES_DIR:?}/$name"
        rm -f -- "$FRONTEND_STATE/$name.files" "$FRONTEND_STATE/$name.nginx.conf"
        log "删除旧版本 $name"
    done
}

deploy_frontend() {
    local sha=$1 package=$WORK_DIR/package previous name staging
    receive_package "$package"
    [[ -f $package/dist/index.html ]] || fail "部署包里没有 dist/index.html"
    [[ -f $package/nginx.conf ]] || fail "部署包里没有 nginx.conf"
    check_nginx_candidate "$package/nginx.conf" ||
        fail "新的 nginx.conf 没有通过 nginx -t 检查，线上没有任何改动"

    previous=$(current_release)
    name="$(date '+%Y%m%d-%H%M%S')-$sha"
    rm -rf -- "$RELEASES_DIR"/.staging-*
    staging=$RELEASES_DIR/.staging-$name
    cp -a -- "$package/dist" "$staging"
    (cd -- "$staging" && find . \( -type f -o -type l \) -printf '%P\n' | sort) >"$FRONTEND_STATE/$name.files"
    cp -- "$package/nginx.conf" "$FRONTEND_STATE/$name.nginx.conf"
    carry_over_assets "$previous" "$staging"
    mv -T -- "$staging" "$RELEASES_DIR/$name"

    switch_frontend "$name"
    if ! apply_nginx_conf "$FRONTEND_STATE/$name.nginx.conf" || ! frontend_ok; then
        if [[ -n $previous ]]; then
            switch_frontend "$previous"
            if [[ -f $FRONTEND_STATE/$previous.nginx.conf ]]; then
                apply_nginx_conf "$FRONTEND_STATE/$previous.nginx.conf" || true
            fi
        fi
        fail "新版本切换后检查不通过，已切回 ${previous:-（没有上一版本）}"
    fi
    printf '%s deploy %s\n' "$(date '+%F %T')" "$name" >>"$FRONTEND_STATE/history"
    log "前端已切换到 $name（上一版本：${previous:-无}）"
    prune_frontend
}

rollback_frontend() {
    local current target="" name
    local -a releases
    current=$(current_release)
    mapfile -t releases < <(list_releases)
    for name in "${releases[@]}"; do
        if [[ $name == "$current" ]]; then
            break
        fi
        target=$name
    done
    [[ -n $target ]] || fail "没有比当前版本 ${current:-（无）} 更早的前端版本"
    switch_frontend "$target"
    if [[ -f $FRONTEND_STATE/$target.nginx.conf ]]; then
        apply_nginx_conf "$FRONTEND_STATE/$target.nginx.conf" || log "注意：nginx 仍在用当前的配置"
    fi
    frontend_ok || fail "切回 $target 后检查不通过"
    printf '%s rollback %s\n' "$(date '+%F %T')" "$target" >>"$FRONTEND_STATE/history"
    log "前端已切回 $target（原来是 $current）"
}

# endregion

# region 后端

backend_current() {
    cat -- "$BACKEND_STATE/current" 2>/dev/null || true
}

backend_state() {
    docker inspect -f '{{.State.Status}} {{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' \
        "$BACKEND_CONTAINER" 2>/dev/null || echo "missing none"
}

# 后端换了容器，IP 可能变；nginx 只在加载配置时解析 upstream 的地址，所以要 reload 一下
reload_nginx() {
    docker exec "$FRONTEND_CONTAINER" nginx -s reload >/dev/null 2>&1 ||
        log "注意：nginx reload 失败，如果网站报 502，请在服务器上执行 docker restart $FRONTEND_CONTAINER"
}

wait_backend_healthy() {
    local deadline=$((SECONDS + HEALTH_TIMEOUT_SECONDS)) state=missing health=none
    log "等后端启动并通过健康检查（最多 $HEALTH_TIMEOUT_SECONDS 秒）"
    while ((SECONDS < deadline)); do
        read -r state health < <(backend_state)
        case "$state/$health" in
            running/healthy)
                log "后端健康检查通过"
                return 0
                ;;
            running/none)
                log "后端容器没有配置健康检查，无法确认新版本是否正常"
                break
                ;;
            */unhealthy | exited/* | dead/* | restarting/* | missing/*)
                break
                ;;
        esac
        sleep 5
    done
    log "后端没有通过健康检查（容器状态：$state/$health）"
    if [[ -n $LOG_FILE ]]; then
        {
            printf -- '---- %s docker logs --tail 200 %s ----\n' "$(date '+%F %T')" "$BACKEND_CONTAINER"
            docker logs --tail 200 "$BACKEND_CONTAINER" 2>&1 || true
        } >>"$LOG_FILE"
        log "容器日志只写进了服务器上的 $LOG_FILE"
    fi
    return 1
}

switch_backend() {
    docker tag "$BACKEND_IMAGE:$1" "$BACKEND_IMAGE:current"
    compose up -d --no-deps --force-recreate "$BACKEND_SERVICE"
}

# 新的 compose 文件和线上的不同时，先校验再替换（旧文件备份在 .deploy/backend/）
update_compose_file() {
    local new=$1
    if cmp -s -- "$new" "$COMPOSE_FILE"; then
        return 0
    fi
    docker compose --project-directory "$MY_OJ_DIR" -f "$new" config -q ||
        fail "新的 docker-compose.yml 校验不通过（常见原因：服务器的 .env 缺少新加的变量），线上没有任何改动"
    cp -p -- "$COMPOSE_FILE" "$BACKEND_STATE/docker-compose.$(date '+%Y%m%d-%H%M%S').yml"
    cat -- "$new" >"$COMPOSE_FILE"
    find "$BACKEND_STATE" -maxdepth 1 -name 'docker-compose.*.yml' -printf '%f\n' | sort | head -n -10 |
        while IFS= read -r old; do rm -f -- "$BACKEND_STATE/$old"; done
    log "docker-compose.yml 已更新。新加的服务会先起来，再重建后端；已有的数据库、nginx 等的配置变化要在服务器上执行 docker compose up -d 才生效"
}

# compose 里有、但还没有容器的服务（新加的 Redis 这类）：切换后端之前先起来，等它健康（新后端可能离不开它）。
# 已经有容器的服务一律不碰，停着的也不碰（可能是有意停的）。起不来就删掉这次建的容器（数据卷留着），
# 后端不切换，下次部署再试
start_new_services() {
    local existing services service
    services=$(compose config --services) || fail "读不出 docker-compose.yml 里的服务"
    existing=$(compose ps -a --services) || fail "读不出现有的容器"
    # 服务名从 3 号描述符读：循环里的 docker 命令不会吃掉它
    while IFS= read -r service <&3; do
        if [[ -z $service || $service == "$BACKEND_SERVICE" ]] || grep -qxF -- "$service" <<<"$existing"; then
            continue
        fi
        log "compose 里新加了服务 $service，先把它起来（最多等 $NEW_SERVICE_TIMEOUT_SECONDS 秒）"
        if compose up -d --no-deps --wait --wait-timeout "$NEW_SERVICE_TIMEOUT_SECONDS" "$service" >/dev/null 2>&1; then
            log "$service 已经起来并通过健康检查"
            continue
        fi
        if [[ -n $LOG_FILE ]]; then
            {
                printf -- '---- %s %s 没有起来：docker compose logs --tail 100 ----\n' "$(date '+%F %T')" "$service"
                compose logs --no-color --tail 100 "$service" 2>&1 || true
            } >>"$LOG_FILE"
        fi
        compose rm -fs "$service" >/dev/null 2>&1 || true
        fail "新服务 $service 没有起来（容器日志只写进了服务器上的部署日志），后端没有切换，线上还是原来的版本"
    done 3<<<"$services"
}

prune_backend_images() {
    local current tag
    local -a keep
    current=$(backend_current)
    # 部署记录里最近的几个版本保留，其余由部署流程打的 my-oj-backend:<提交号> 镜像删掉
    mapfile -t keep < <(awk '{print $NF}' "$BACKEND_STATE/history" | tac | awk '!seen[$0]++' | head -n "$KEEP_RELEASES")
    is_kept() {
        local item
        for item in "${keep[@]}"; do
            if [[ $item == "$1" ]]; then
                return 0
            fi
        done
        return 1
    }
    while IFS= read -r tag; do
        # 只管提交号形式的标签；current、initial 和手动打的标签都不动
        if [[ ! $tag =~ ^[0-9a-f]{7,40}$ || $tag == "$current" ]] || is_kept "$tag"; then
            continue
        fi
        if docker rmi "$BACKEND_IMAGE:$tag" >/dev/null 2>&1; then
            log "删除旧镜像 $BACKEND_IMAGE:$tag"
        fi
    done < <(docker images "$BACKEND_IMAGE" --format '{{.Tag}}')
}

# 构建缓存里，已删掉的旧版本后端镜像留下的 jar 层（COPY my-oj.jar、不和任何镜像共享）以后永远用不上
# （每次部署的 jar 都是新的），每部署一次约多 130MB，Docker 自己要等磁盘快满才回收，所以部署完顺手删掉。
# 不碰：和现有镜像共享的缓存（就是镜像的层，删了不腾空间），沙箱镜像构建留下的中间层（重建沙箱镜像要用）。
# 这个版本的 buildx 过滤器认不了 private / shared（会变成 private==true，永远匹配不上），所以挑出 id 一条条删
backend_cache_ids() {
    # 每条记录之间空一行；按整条记录匹配，不依赖字段的先后
    awk 'BEGIN { RS = "" }
        /(^|\n)Shared:[ \t]+false(\n|$)/ && /COPY --chown=oj:oj my-oj\.jar/ {
            if (match($0, /(^|\n)ID:[ \t]+[A-Za-z0-9]+/)) {
                id = substr($0, RSTART, RLENGTH)
                sub(/^\n?ID:[ \t]+/, "", id)
                print id
            }
        }'
}

prune_backend_build_cache() {
    local id count=0
    docker buildx version >/dev/null 2>&1 || return 0
    while IFS= read -r id; do
        [[ -n $id ]] || continue
        if docker buildx prune -f --filter "id=$id" >/dev/null 2>&1; then
            count=$((count + 1))
        fi
    done < <(docker buildx du --verbose 2>/dev/null | backend_cache_ids)
    if ((count > 0)); then
        log "清理了 $count 条旧版本后端留下的构建缓存"
    fi
}

deploy_backend() {
    local sha=$1 package=$WORK_DIR/package context=$WORK_DIR/context previous file
    receive_package "$package"
    for file in my-oj.jar Dockerfile docker-compose.yml; do
        [[ -s $package/$file ]] || fail "部署包里没有 $file"
    done

    update_compose_file "$package/docker-compose.yml"

    mkdir -p -- "$context"
    cp -- "$package/my-oj.jar" "$package/Dockerfile" "$context/"
    log "构建镜像 $BACKEND_IMAGE:$sha"
    docker build -q -t "$BACKEND_IMAGE:$sha" "$context" >/dev/null
    # 手动部署用到的 Dockerfile 也同步一份
    cp -- "$package/Dockerfile" "$MY_OJ_DIR/oj-backend/Dockerfile"

    start_new_services

    previous=$(backend_current)
    log "切换后端到 $sha"
    switch_backend "$sha"
    if wait_backend_healthy; then
        reload_nginx
        printf '%s\n' "$sha" >"$BACKEND_STATE/current"
        printf '%s deploy %s\n' "$(date '+%F %T')" "$sha" >>"$BACKEND_STATE/history"
        log "后端已切换到 $sha（上一版本：${previous:-无}）"
        prune_backend_images
        prune_backend_build_cache
        return 0
    fi

    if [[ -n $previous ]] && docker image inspect "$BACKEND_IMAGE:$previous" >/dev/null 2>&1; then
        log "切回上一版本 $previous"
        switch_backend "$previous"
        if wait_backend_healthy; then
            reload_nginx
            log "已切回 $previous，线上恢复正常"
        else
            log "上一版本也没有起来，需要登录服务器排查"
        fi
    fi
    fail "后端新版本 $sha 部署失败"
}

rollback_backend() {
    local current target="" i j
    local -a entries
    current=$(backend_current)
    [[ -n $current ]] || fail "没有后端的部署记录"
    mapfile -t entries < <(awk '{print $NF}' "$BACKEND_STATE/history" 2>/dev/null)
    # 部署记录里，当前版本最后一次出现之前、镜像还在的那个版本
    for ((i = ${#entries[@]} - 1; i >= 0; i--)); do
        if [[ ${entries[i]} != "$current" ]]; then
            continue
        fi
        for ((j = i - 1; j >= 0; j--)); do
            if [[ ${entries[j]} != "$current" ]] && docker image inspect "$BACKEND_IMAGE:${entries[j]}" >/dev/null 2>&1; then
                target=${entries[j]}
                break
            fi
        done
        break
    done
    [[ -n $target ]] || fail "没有可以切回的后端旧版本"
    log "切回后端版本 $target"
    switch_backend "$target"
    wait_backend_healthy || fail "切回 $target 后没有通过健康检查"
    reload_nginx
    printf '%s\n' "$target" >"$BACKEND_STATE/current"
    log "后端已切回 $target（原来是 $current）"
}

# endregion

# region 沙箱

sandbox_current() {
    local link
    link=$(readlink -- "$SANDBOX_DIR/current" 2>/dev/null) || return 0
    printf '%s\n' "${link##*/}"
}

# 按放进来的时间排（install.sh 装的版本名是「jar 哈希-时间」，按名字排不出先后）
list_sandbox_releases() {
    find "$SANDBOX_RELEASES" -mindepth 1 -maxdepth 1 -type d ! -name '.*' -printf '%T@ %f\n' | sort -n | cut -d' ' -f2-
}

# 原子地把 current 指到 releases/$1
switch_sandbox() {
    ln -sfn -- "releases/$1" "$SANDBOX_DIR/.current.tmp"
    mv -Tf -- "$SANDBOX_DIR/.current.tmp" "$SANDBOX_DIR/current"
}

restart_sandbox() {
    sudo -n systemctl restart "$SANDBOX_SERVICE"
}

wait_sandbox_healthy() {
    local deadline=$((SECONDS + SANDBOX_HEALTH_TIMEOUT_SECONDS))
    log "等沙箱启动并通过健康检查（最多 $SANDBOX_HEALTH_TIMEOUT_SECONDS 秒）"
    sleep 3
    while ((SECONDS < deadline)); do
        if ! systemctl is-active --quiet "$SANDBOX_SERVICE"; then
            # 刚重启时可能还在 activating，等一会儿；failed 就不用等了
            if [[ $(systemctl is-active "$SANDBOX_SERVICE" 2>/dev/null || true) == failed ]]; then
                break
            fi
        elif [[ $(curl -fsS --max-time 3 "$SANDBOX_HEALTH_URL" 2>/dev/null || true) == ok ]]; then
            log "沙箱健康检查通过"
            return 0
        fi
        sleep 3
    done
    log "沙箱没有通过健康检查（服务状态：$(systemctl is-active "$SANDBOX_SERVICE" 2>/dev/null || true)）"
    if [[ -n $LOG_FILE ]]; then
        {
            printf -- '---- %s journalctl -u %s -n 200 ----\n' "$(date '+%F %T')" "$SANDBOX_SERVICE"
            journalctl -u "$SANDBOX_SERVICE" -n 200 --no-pager 2>&1 || true
        } >>"$LOG_FILE"
        log "服务日志只写进了服务器上的 $LOG_FILE（读不到时在服务器上用 journalctl -u $SANDBOX_SERVICE 看）"
    fi
    return 1
}

# 只删部署脚本放的旧版本；install.sh 装的属于 root，删不掉就留着
prune_sandbox() {
    local current name total
    local -a releases
    current=$(sandbox_current)
    mapfile -t releases < <(list_sandbox_releases)
    total=${#releases[@]}
    if ((total <= KEEP_RELEASES)); then
        return 0
    fi
    for name in "${releases[@]:0:total-KEEP_RELEASES}"; do
        if [[ $name == "$current" ]]; then
            continue
        fi
        if rm -rf -- "${SANDBOX_RELEASES:?}/$name" 2>/dev/null; then
            log "删除沙箱旧版本 $name"
        else
            log "沙箱旧版本 $name 删不掉（多半是 install.sh 装的，属于 root），需要时在服务器上手动删"
        fi
    done
}

deploy_sandbox() {
    local sha=$1 package=$WORK_DIR/package previous name staging
    local -a jars
    [[ -d $SANDBOX_RELEASES && -w $SANDBOX_RELEASES && -w $SANDBOX_DIR ]] ||
        fail "部署账号不能写 $SANDBOX_RELEASES（先在服务器上运行新版 setup-server.sh --sandbox）"
    sudo -n -l systemctl restart "$SANDBOX_SERVICE" >/dev/null 2>&1 ||
        fail "部署账号不能重启 $SANDBOX_SERVICE（先在服务器上运行新版 setup-server.sh --sandbox）"
    receive_package "$package"
    [[ -f $package/SHA256SUMS ]] || fail "部署包里没有 SHA256SUMS"
    (cd -- "$package" && sha256sum --check --strict --quiet SHA256SUMS) || fail "部署包的校验和对不上"
    mapfile -t jars < <(find "$package" -maxdepth 1 -type f -name '*.jar')
    ((${#jars[@]} == 1)) || fail "部署包里应该正好有一个 jar，实际 ${#jars[@]} 个"
    [[ -f $package/runtime/java8/bin/java ]] || fail "部署包里没有 Java 8（runtime/java8）"
    [[ -f $package/runner/oj-runner ]] || fail "部署包里没有 runner/oj-runner"

    previous=$(sandbox_current)
    name="$(date '+%Y%m%d-%H%M%S')-$sha"
    rm -rf -- "$SANDBOX_RELEASES"/.staging-*
    staging=$SANDBOX_RELEASES/.staging-$name
    mkdir -p -- "$staging/runner"
    cp -- "${jars[0]}" "$staging/oj-code-sandbox.jar"
    cp -a -- "$package/runtime" "$staging/runtime"
    cp -- "$package/runner/oj-runner" "$staging/runner/oj-runner"
    # 服务以 oj-sandbox 身份读这些文件；oj-runner 只读挂进运行容器，在容器里执行
    chmod -R a+rX -- "$staging"
    chmod 755 -- "$staging/runner/oj-runner" "$staging/runtime/java8/bin/java"
    mv -T -- "$staging" "$SANDBOX_RELEASES/$name"

    log "切换沙箱到 $name"
    switch_sandbox "$name"
    if restart_sandbox && wait_sandbox_healthy; then
        printf '%s deploy %s\n' "$(date '+%F %T')" "$name" >>"$SANDBOX_STATE/history"
        log "沙箱已切换到 $name（上一版本：${previous:-无}）"
        prune_sandbox
        return 0
    fi

    if [[ -n $previous && -d $SANDBOX_RELEASES/$previous ]]; then
        log "切回上一版本 $previous"
        switch_sandbox "$previous"
        if restart_sandbox && wait_sandbox_healthy; then
            log "已切回 $previous，判题恢复正常"
        else
            log "上一版本也没有起来，需要登录服务器排查"
        fi
    fi
    fail "沙箱新版本 $sha 部署失败"
}

rollback_sandbox() {
    local current target="" name
    local -a releases
    current=$(sandbox_current)
    mapfile -t releases < <(list_sandbox_releases)
    for name in "${releases[@]}"; do
        if [[ $name == "$current" ]]; then
            break
        fi
        target=$name
    done
    [[ -n $target ]] || fail "没有可以切回的沙箱旧版本"
    log "切回沙箱版本 $target"
    switch_sandbox "$target"
    restart_sandbox && wait_sandbox_healthy || fail "切回 $target 后没有通过健康检查"
    printf '%s rollback %s\n' "$(date '+%F %T')" "$target" >>"$SANDBOX_STATE/history"
    log "沙箱已切回 $target（原来是 $current）"
}

# endregion

show_status() {
    log "前端当前版本：$(current_release)"
    log "后端当前版本：$(backend_current)（容器状态：$(backend_state)）"
    log "沙箱当前版本：$(sandbox_current)（服务状态：$(systemctl is-active "$SANDBOX_SERVICE" 2>/dev/null || true)）"
    local file
    for file in "$FRONTEND_STATE/history" "$BACKEND_STATE/history" "$SANDBOX_STATE/history"; do
        if [[ -f $file ]]; then
            log "最近的记录（${file#"$STATE_DIR"/}）："
            tail -n 5 -- "$file"
        fi
    done
}

main() {
    local -a args
    local arg only=""
    # --only 只能写在 authorized_keys 的 command= 里（钥匙持有人改不了），不从 SSH_ORIGINAL_COMMAND 读
    if [[ ${1:-} == --only ]]; then
        only=${2:-}
        [[ $only == sandbox ]] || usage
        shift 2
    fi
    if [[ -n ${SSH_ORIGINAL_COMMAND+x} ]]; then
        read -r -a args <<<"$SSH_ORIGINAL_COMMAND"
    else
        args=("$@")
    fi
    ((${#args[@]} >= 1 && ${#args[@]} <= 2)) || usage
    for arg in "${args[@]}"; do
        [[ $arg =~ ^[a-z0-9-]{1,40}$ ]] || usage
    done
    if [[ -n $only && ${args[0]} != status && ${args[0]} != "$only" && "${args[*]}" != "rollback $only" ]]; then
        fail "这把钥匙只能部署和回滚 $only"
    fi
    [[ $(id -u) -ne 0 ]] || fail "不要用 root 执行，请用：sudo -u deploy $0 ${args[*]}"
    [[ -d $STATE_DIR ]] || fail "没有 $STATE_DIR（先在服务器上运行 setup-server.sh）"
    mkdir -p -- "$FRONTEND_STATE" "$BACKEND_STATE" "$SANDBOX_STATE"
    LOG_FILE=$STATE_DIR/deploy.log

    exec 9>>"$STATE_DIR/deploy.lock"
    flock -w "$LOCK_WAIT_SECONDS" 9 || fail "另一次部署 $((LOCK_WAIT_SECONDS / 60)) 分钟还没结束"
    WORK_DIR=$(mktemp -d "$STATE_DIR/work.XXXXXX")

    case "${args[0]}" in
        frontend | backend | sandbox)
            [[ ${#args[@]} -eq 2 && ${args[1]} =~ ^[0-9a-f]{7,40}$ ]] || usage
            log "开始部署 ${args[0]} ${args[1]}"
            "deploy_${args[0]}" "${args[1]}"
            ;;
        rollback)
            case "${args[1]:-}" in
                frontend) rollback_frontend ;;
                backend) rollback_backend ;;
                sandbox) rollback_sandbox ;;
                *) usage ;;
            esac
            ;;
        status)
            show_status
            ;;
        *)
            usage
            ;;
    esac
}

main "$@"
