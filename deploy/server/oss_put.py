#!/usr/bin/env python3
"""把一个文件传到阿里云 OSS（只用标准库，服务器不用装 ossutil）。备份脚本 backup.sh 调用它。

用法：oss_put.py <本地文件> <对象名>
环境变量：
  OSS_BACKUP_BUCKET、OSS_BACKUP_ENDPOINT（例如 oss-cn-beijing-internal.aliyuncs.com）
  OSS_BACKUP_ACCESS_KEY_ID、OSS_BACKUP_ACCESS_KEY_SECRET（只能往备份桶写文件的子账号）
  OSS_BACKUP_SCHEME、OSS_BACKUP_CONNECT（只给测试用：scheme 为 http 时连 CONNECT 写的 host:port 上的假服务器，
  Host 头照旧是 <桶>.<endpoint>；线上不设，走 https）

用 OSS 的 V1 签名（Authorization: OSS <AccessKeyId>:<Signature>）上传；带 x-oss-forbid-overwrite，
不覆盖已有的同名文件；成功后核对返回的 ETag 和本地 MD5 一致。秘密只从环境变量读，不出现在命令行和输出里。
退出码：0 成功；1 失败（原因写在标准错误）。
"""
import base64
import email.utils
import hashlib
import hmac
import http.client
import os
import re
import sys
import time

CONTENT_TYPE = "application/gzip"
ATTEMPTS = 3
RETRY_SECONDS = (10, 30)


def string_to_sign(content_md5: str, date: str, bucket: str, key: str) -> str:
    """V1 签名的待签字符串：方法、MD5、类型、日期、x-oss- 头（按名字排序，小写）、资源"""
    oss_headers = "x-oss-forbid-overwrite:true\n"
    return f"PUT\n{content_md5}\n{CONTENT_TYPE}\n{date}\n{oss_headers}/{bucket}/{key}"


def sign(secret: str, text: str) -> str:
    digest = hmac.new(secret.encode("utf-8"), text.encode("utf-8"), hashlib.sha1).digest()
    return base64.b64encode(digest).decode("ascii")


def file_md5(path: str):
    md5 = hashlib.md5()
    with open(path, "rb") as file:
        for block in iter(lambda: file.read(1024 * 1024), b""):
            md5.update(block)
    return md5


def error_code(body: bytes) -> str:
    """OSS 的错误是 XML，只取 <Code>，不把整段回显（里面可能带请求的签名信息）"""
    match = re.search(rb"<Code>([^<]{1,64})</Code>", body)
    return match.group(1).decode("ascii", "replace") if match else ""


def put_once(path: str, key: str, env: dict) -> None:
    bucket, endpoint = env["OSS_BACKUP_BUCKET"], env["OSS_BACKUP_ENDPOINT"]
    md5 = file_md5(path)
    content_md5 = base64.b64encode(md5.digest()).decode("ascii")
    date = email.utils.formatdate(usegmt=True)
    signature = sign(env["OSS_BACKUP_ACCESS_KEY_SECRET"], string_to_sign(content_md5, date, bucket, key))
    headers = {
        "Date": date,
        "Content-Type": CONTENT_TYPE,
        "Content-MD5": content_md5,
        "Content-Length": str(os.path.getsize(path)),
        "x-oss-forbid-overwrite": "true",
        "Authorization": f"OSS {env['OSS_BACKUP_ACCESS_KEY_ID']}:{signature}",
    }
    host = f"{bucket}.{endpoint}"
    headers["Host"] = host
    if (env.get("OSS_BACKUP_SCHEME") or "https") == "http":
        connection = http.client.HTTPConnection(env.get("OSS_BACKUP_CONNECT") or host, timeout=300)
    else:
        connection = http.client.HTTPSConnection(host, timeout=300)
    try:
        with open(path, "rb") as body:
            connection.request("PUT", "/" + key, body=body, headers=headers)
            response = connection.getresponse()
            payload = response.read()
    finally:
        connection.close()
    if response.status != 200:
        code = error_code(payload)
        raise RuntimeError(f"HTTP {response.status}{' ' + code if code else ''}")
    etag = (response.getheader("ETag") or "").strip('"').lower()
    if etag != md5.hexdigest():
        raise RuntimeError("上传后的校验值和本地文件对不上")


def main(argv: list) -> int:
    if len(argv) != 3:
        print("用法：oss_put.py <本地文件> <对象名>", file=sys.stderr)
        return 1
    path, key = argv[1], argv[2]
    names = ("OSS_BACKUP_BUCKET", "OSS_BACKUP_ENDPOINT", "OSS_BACKUP_ACCESS_KEY_ID", "OSS_BACKUP_ACCESS_KEY_SECRET")
    missing = [name for name in names if not os.environ.get(name)]
    if missing:
        print("没配 OSS：.env 里缺少 " + " ".join(missing), file=sys.stderr)
        return 1
    if not re.fullmatch(r"[A-Za-z0-9._/-]{1,512}", key) or key.startswith("/"):
        print("对象名不合法", file=sys.stderr)
        return 1
    if not os.path.isfile(path):
        print("找不到要上传的文件", file=sys.stderr)
        return 1
    last = ""
    for attempt in range(ATTEMPTS):
        try:
            put_once(path, key, os.environ)
            return 0
        except (OSError, http.client.HTTPException, RuntimeError) as error:
            last = str(error) or error.__class__.__name__
            # 文件已存在、没权限、签名不对这类，重试也没用
            if any(code in last for code in ("FileAlreadyExists", "AccessDenied", "SignatureDoesNotMatch",
                                               "InvalidAccessKeyId", "NoSuchBucket")):
                break
            if attempt < ATTEMPTS - 1:
                time.sleep(RETRY_SECONDS[attempt])
    print(f"上传失败：{last}", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
