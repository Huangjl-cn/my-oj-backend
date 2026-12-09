# 数据库备份

每天凌晨把线上库 `oj_db` 导出一份：服务器上留最近 3 份，同时传到阿里云 OSS 的单独私有桶，桶里 30 天后自动删除。

| | |
|---|---|
| 导出 | 在数据库容器里以 root 执行 `mysqldump --single-transaction`（InnoDB 一致性快照，不锁表），gzip 压缩；检查压缩完整、文件末尾有 mysqldump 的结束标记 |
| 本地 | `$MY_OJ_DIR/backups/oj_db-<日期>-<时间>.sql.gz`，目录只有 root 和部署账号能读，留最近 3 份 |
| OSS | 桶里的 `mysql/` 下，走北京内网地址；只能写的子账号上传，带 `x-oss-forbid-overwrite`（不覆盖同名文件），上传后核对 ETag 和本地 MD5 |
| 定时 | systemd `my-oj-backup.timer`：每天 3:30 前后（随机推迟最多 15 分钟），关机错过的开机后补上；以部署账号执行 |
| 脚本 | `deploy/server/backup.sh`（导出、演练、恢复）+ `deploy/server/oss_put.py`（只用 Python 标准库的 OSS 上传，V1 签名），由 `setup-server.sh --backup` 装到 `/opt/my-oj-deploy/` |

秘密：root 密码用容器自己的 `MYSQL_ROOT_PASSWORD`，不经过脚本；OSS 的 AccessKey 在服务器的 `.env`（`OSS_BACKUP_*`），只作为环境变量交给上传程序，不出现在命令行、输出和日志里。

## 第一次配置

### 1. 阿里云控制台

1. **对象存储 OSS → 创建 Bucket**：名称如 `myoj-backup`（全网唯一），地域和服务器相同（华北2 北京），标准存储、本地冗余，读写权限**私有**，打开「阻止公共访问」，不开版本控制。
2. **桶 → 数据管理 → 生命周期 → 创建规则**：按前缀匹配，前缀 `mysql/`；文件执行策略选「指定天数」，生命周期管理规则写「最后一次修改时间 30 天后」，下拉框选「数据删除（删除后不可恢复）」（前几项是换存储类型，不是删除）；碎片执行策略保持默认。
3. **访问控制 RAM → 用户 → 创建用户**：如 `myoj-backup-writer`，只勾「使用永久 AccessKey 访问」，不开控制台登录；记下 AccessKey（Secret 只显示一次）。
4. **RAM → 权限策略 → 创建**（脚本编辑），把桶名换成实际的：

   ```json
   {
     "Version": "1",
     "Statement": [
       { "Effect": "Allow", "Action": ["oss:PutObject"], "Resource": ["acs:oss:*:*:myoj-backup/mysql/*"] }
     ]
   }
   ```

   给这个用户加上这条策略。它只能往 `mysql/` 下放文件，不能列出、读取、删除：服务器被攻破也删不掉历史备份。不要给 `AliyunOSSFullAccess`。

### 2. 服务器

在 `/opt/my-oj/.env`（`MY_OJ_DIR` 下）加上 `OSS_BACKUP_BUCKET`、`OSS_BACKUP_ENDPOINT`（`oss-cn-beijing-internal.aliyuncs.com`）、`OSS_BACKUP_ACCESS_KEY_ID`、`OSS_BACKUP_ACCESS_KEY_SECRET`，再在服务器上的后端仓库目录执行：

```bash
git pull
sudo bash deploy/server/setup-server.sh --backup
```

它会更新 `deploy.sh`、装上 `backup.sh` 和定时任务、马上备份一次，并问你要不要做恢复演练。

## 日常

```bash
sudo -u deploy /opt/my-oj-deploy/backup.sh list               # 本地的备份
sudo -u deploy /opt/my-oj-deploy/backup.sh run                # 手动备份一次
sudo -u deploy /opt/my-oj-deploy/backup.sh verify [文件]      # 恢复演练（默认最新一份）
journalctl -u my-oj-backup.service -n 20                      # 最近几次的输出
systemctl list-timers my-oj-backup.timer                      # 下次什么时候跑
```

**恢复演练**：把备份导入临时库 `oj_db_verify`，核对表和线上一致、逐表列出行数，然后删掉临时库。数据库会忙 1～3 分钟，挑人少的时候做；建议每月一次。

## 出事时恢复

```bash
sudo -u deploy /opt/my-oj-deploy/backup.sh restore oj_db-<日期>-<时间>.sql.gz --yes   # 只写文件名就在 backups/ 里找
```

依次：把现在的库另存为 `…-pre-restore.sql.gz` → 停后端 → 删掉 `oj_db` 重建并导入备份 → 启动后端（Flyway 补上备份之后加的表结构变更）。期间网站不可用。备份之后写入的数据会丢。

更早的备份从 OSS 控制台下载（用主账号或有读权限的账号，写入账号读不了），放进 `backups/` 后用同样的命令。导入失败时后端保持停止，可以用 pre-restore 那份再恢复一次。

## 磁盘

后端镜像在服务器上构建，每部署一次，构建缓存里就多一层已删版本的 jar（约 130MB，以后永远用不上）。`deploy.sh` 部署完按 id 删掉这类缓存（不和任何镜像共享、描述是 `COPY … my-oj.jar` 的记录）。**不要**用 `docker image prune -a`、`docker system prune -a`：判题用的沙箱镜像平时没有容器在跑，会被当成没用的删掉，判题就挂了，C++ 镜像重新构建要很久；后端的基础镜像删了，下次部署要重新拉。
