"""测试用的假 OSS：只认 PUT，按 V1 规则自己重算签名（和 oss_put.py 分开写），核对 MD5，禁止覆盖时同名返回 409。
用法：python3 fake_oss.py <端口> <密钥> <存放目录>
"""
import base64
import hashlib
import hmac
import os
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

PORT, SECRET, STORE = int(sys.argv[1]), sys.argv[2], sys.argv[3]
BUCKET, ENDPOINT, AK = "myoj-backup", "oss-cn-beijing-internal.aliyuncs.com", "test-ak"


def xml_error(code):
    return f"<?xml version=\"1.0\"?><Error><Code>{code}</Code><Message>x</Message></Error>".encode()


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, status, body=b"", etag=None):
        self.send_response(status)
        if etag:
            self.send_header("ETag", f'"{etag.upper()}"')
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_PUT(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length)
        if self.headers.get("Host") != f"{BUCKET}.{ENDPOINT}":
            return self.reply(400, xml_error("InvalidHost"))
        oss_headers = sorted((k.lower(), v.strip()) for k, v in self.headers.items() if k.lower().startswith("x-oss-"))
        canonical = "".join(f"{k}:{v}\n" for k, v in oss_headers)
        text = "\n".join([
            "PUT",
            self.headers.get("Content-MD5", ""),
            self.headers.get("Content-Type", ""),
            self.headers.get("Date", ""),
        ]) + "\n" + canonical + f"/{BUCKET}{self.path}"
        expected = base64.b64encode(hmac.new(SECRET.encode(), text.encode(), hashlib.sha1).digest()).decode()
        if self.headers.get("Authorization") != f"OSS {AK}:{expected}":
            return self.reply(403, xml_error("SignatureDoesNotMatch"))
        md5 = hashlib.md5(body)
        if base64.b64encode(md5.digest()).decode() != self.headers.get("Content-MD5"):
            return self.reply(400, xml_error("InvalidDigest"))
        target = os.path.join(STORE, self.path.lstrip("/").replace("/", "__"))
        if os.path.exists(target) and self.headers.get("x-oss-forbid-overwrite") == "true":
            return self.reply(409, xml_error("FileAlreadyExists"))
        with open(target, "wb") as file:
            file.write(body)
        self.reply(200, etag=md5.hexdigest())


HTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
