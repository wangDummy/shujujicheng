#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""本地 mock 解密服务，便于联调 Flink UDF。

仅用于开发测试，密钥用固定算法派生，不代表生产安全实现。

用法:
  python mock_decrypt_api.py 18080
"""

from __future__ import print_function

import base64
import hashlib
import json
import os
import sys

try:
    from http.server import BaseHTTPRequestHandler, HTTPServer
except ImportError:  # py2
    from BaseHTTPServer import BaseHTTPRequestHandler, HTTPServer

# key -> AES bytes
KEY_STORE = {
    "k_20250101_aaa": hashlib.sha256(b"seed-20250101-aaa").digest()[:32],
    "k_20250108_bbb": hashlib.sha256(b"seed-20250108-bbb").digest()[:32],
    "k_20250115_ccc": hashlib.sha256(b"seed-20250115-ccc").digest()[:32],
}


def derive_key(key_id):
    if key_id in KEY_STORE:
        return KEY_STORE[key_id]
    # 未知 key：稳定派生，便于测试“缓存 miss 后 resolve”
    return hashlib.sha256(key_id.encode("utf-8")).digest()[:32]


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("[mock-kms] " + (fmt % args) + "\n")

    def _read_json(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            return json.loads(raw.decode("utf-8"))
        except Exception:
            return {}

    def _write_json(self, obj, status=200):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        if self.path.startswith("/health"):
            self._write_json({"code": 0, "message": "ok"})
        else:
            self._write_json({"code": 404, "message": "not found"}, 404)

    def do_POST(self):
        body = self._read_json()
        if self.path.endswith("/resolve") or self.path.endswith("/keys"):
            key = body.get("key") or body.get("keyId") or ""
            if not key:
                self._write_json({"code": 400, "message": "key required"}, 400)
                return
            material = derive_key(key)
            self._write_json({
                "code": 0,
                "data": {
                    "keyMaterial": base64.b64encode(material).decode("ascii"),
                    "algorithm": "AES",
                    "expiresInSeconds": 21600,
                },
            })
            return

        if self.path.endswith("/decrypt"):
            key = body.get("key") or ""
            cipher = body.get("ciphertext") or ""
            if not key or not cipher:
                self._write_json({"code": 400, "message": "key/ciphertext required"}, 400)
                return
            # mock：把密文当 base64，用 key 派生做 XOR “解密”，仅验证链路
            try:
                raw = base64.b64decode(cipher)
            except Exception:
                raw = cipher.encode("utf-8")
            material = derive_key(key)
            plain = bytes([b ^ material[i % len(material)] for i, b in enumerate(raw)])
            # 尽量输出可打印
            try:
                text = plain.decode("utf-8")
            except Exception:
                text = base64.b64encode(plain).decode("ascii")
            self._write_json({"code": 0, "data": {"plaintext": text}})
            return

        self._write_json({"code": 404, "message": "unknown path " + self.path}, 404)


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 18080
    server = HTTPServer(("127.0.0.1", port), Handler)
    print("mock decrypt api on http://127.0.0.1:%d" % port)
    print("  POST /api/v1/decrypt/resolve")
    print("  POST /api/v1/decrypt/decrypt")
    server.serve_forever()


if __name__ == "__main__":
    main()
