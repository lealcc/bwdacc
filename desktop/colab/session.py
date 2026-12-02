"""An interactive bwdacc session on a private Colab runtime."""
import base64
import hashlib
import hmac
import http.client
import json
from pathlib import Path
import re
import secrets
import shutil
import threading
import time
from urllib.parse import unquote_plus, urlsplit
import uuid


class Session:
    def __init__(self, content, port, approve, inbox=None):
        self.id = uuid.uuid4().hex
        self.root = Path(content) / ("bwdacc-" + self.id)
        self.root.mkdir(mode=0o700)
        self.port = port
        self.mailbox = None
        self.inbox = inbox
        self.read_error = ""
        self.approve = approve
        self.stop = threading.Event()
        self.lock = threading.Lock()
        self.pack_name = "MOSS Image SFT"
        self.profile = "16"
        self.installed = ["moss_t2i_api"]
        self.device_hash = None
        self.thread = None
        self.renew()
        (self.root / "session").write_text(self.id, encoding="ascii")

    def renew(self):
        with self.lock:
            self.ticket = secrets.token_urlsafe(32)
            self.expires = int(time.time()) + 600
            if self.mailbox:
                return f"bwdacc://colab?v=3&session={self.id}&ticket={self.ticket}&expires={self.expires}&file={self.mailbox}"
            return ""

    def pair(self, ticket, device):
        with self.lock:
            if not self.ticket or time.time() > self.expires or not hmac.compare_digest(self.ticket, ticket):
                return 403, {}
            self.ticket = ""
        name = "".join(c for c in device if c.isprintable())[:64]
        if not self.approve(name) or self.stop.is_set():
            return 403, {}
        token = secrets.token_urlsafe(32)
        with self.lock:
            self.device_hash = hashlib.sha256(token.encode()).digest()
        return 200, {"token": token, "profile": self.profile, "installed": self.installed, "pack": self.pack_name}

    def allowed(self, method, target):
        if not target.startswith("/") or target.startswith("//") or len(target) > 8192:
            return False
        url = urlsplit(target)
        path = unquote_plus(url.path)
        if url.scheme or url.netloc or url.fragment or "\\" in path or ".." in path or any(ord(c) < 32 for c in target):
            return False
        if method == "GET":
            return (path in {"/system_stats", "/queue", "/object_info", "/view", "/momentos/loras/metadata", "/rgthree/api/loras/info"}
                    or re.fullmatch(r"/history/[a-zA-Z0-9_-]{1,128}|/object_info/[a-zA-Z0-9_ ().-]{1,160}", path) is not None)
        return method == "POST" and path in {"/prompt", "/upload/image"}

    def dispatch(self, key, req):
        response = self.root / (key + ".out")
        method, path = req.get("method"), req.get("path", "")
        if method == "POST" and path == "/pair":
            code, result = self.pair(req.get("ticket", ""), req.get("device", "Android"))
            response.write_text(json.dumps(result))
            return code
        supplied = hashlib.sha256(req.get("token", "").encode()).digest()
        if not self.device_hash or not hmac.compare_digest(self.device_hash, supplied):
            return 403
        transfer = req.get("transfer")
        if transfer is not None:
            if method != "POST" or path not in ("/upload/image", "/bwdacc/chunk") or not isinstance(transfer, str) or not re.fullmatch(r"[a-f0-9]{32}", transfer):
                return 400
            partial = self.root / (transfer + ".part")
            offset = req.get("offset")
            size = partial.stat().st_size if partial.exists() else 0
            if not isinstance(offset, int) or offset != size:
                return 409
            if path == "/bwdacc/chunk":
                incoming = self.root / (key + ".body")
                if not incoming.exists() or not 0 < incoming.stat().st_size <= 1024 * 1024 or size + incoming.stat().st_size > 256 * 1024**2:
                    return 413
                if not partial.exists() and len(list(self.root.glob("*.part"))) >= 4:
                    return 429
                with incoming.open("rb") as chunk, partial.open("ab") as dest:
                    shutil.copyfileobj(chunk, dest)
                return 200
            if not size:
                return 400
            partial.replace(self.root / (key + ".body"))
        if not self.allowed(method, path):
            return 404
        content_type = req.get("type", "")
        if len(content_type) > 200 or "\r" in content_type or "\n" in content_type:
            return 400
        src = self.root / (key + ".body")
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=90)
        try:
            if method == "POST":
                limit = 10_000_000 if path == "/prompt" else 512 * 1024 * 1024
                if not src.is_file() or src.stat().st_size > limit:
                    return 413
                with src.open("rb") as stream:
                    conn.request(method, path, stream, {"Content-Type": content_type, "Content-Length": str(src.stat().st_size)})
                    answer = conn.getresponse()
            else:
                conn.request(method, path)
                answer = conn.getresponse()
            if 300 <= answer.status < 400:
                return 502
            with response.open("wb") as output:
                shutil.copyfileobj(answer, output, 65536)
            return answer.status
        finally:
            conn.close()

    def accept_envelope(self, envelope):
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        if envelope.get("bwdacc") != 2 or envelope.get("session") != self.id:
            raise ValueError("Arquivo de outra sessão.")
        key = envelope.get("id", "")
        if not re.fullmatch("[a-f0-9]{32}", key):
            raise ValueError("Pedido sem identificador.")
        if (self.root / (key + ".done")).exists():
            return
        pending_pair = envelope.get("pair") is True
        with self.lock:
            secret = hashlib.sha256(self.ticket.encode()).digest() if pending_pair and self.ticket else self.device_hash
        if not secret:
            return
        wire = base64.b64decode(envelope["payload"], validate=True)
        aad = (self.id + "/" + key).encode("ascii")
        from cryptography.exceptions import InvalidTag
        try:
            req = json.loads(AESGCM(secret).decrypt(wire[:12], wire[12:], aad))
        except InvalidTag:
            return
        now = int(time.time())
        if not now - 120 <= req.get("issued", 0) <= now + 15 or pending_pair != (req.get("path") == "/pair"):
            return
        body = req.pop("body", None)
        if body is not None:
            (self.root / (key + ".body")).write_bytes(base64.b64decode(body, validate=True))
        try:
            status = self.dispatch(key, req)
        except Exception:
            status = 502
        finally:
            (self.root / (key + ".body")).unlink(missing_ok=True)
        out = self.root / (key + ".out")
        if not out.exists() or status == 502:
            out.write_text("{}")
        done = self.root / (key + ".tmp")
        done.write_text(json.dumps({"status": status}))
        done.replace(self.root / (key + ".done"))

    def serve(self):
        last_sweep = 0
        pause = 2
        while not self.stop.wait(pause):
            try:
                self.inbox.receive(self)
                self.read_error = ""
                pause = 2
            except Exception as exc:
                code = getattr(exc, "code", None)
                self.read_error = ("Autorização do arquivo expirou. Renove o acesso ao Drive."
                                   if code in (401, 403) else "Aguardando o arquivo privado no Drive.")
                pause = min(30, pause * 2)
            if time.monotonic() - last_sweep > 60:
                last_sweep = time.monotonic()
                for file in self.root.iterdir():
                    if file.name != "session" and file.is_file() and time.time() - file.stat().st_mtime > 900:
                        file.unlink(missing_ok=True)

    def start(self):
        self.thread = threading.Thread(target=self.serve, daemon=True)
        self.thread.start()

    def close(self):
        self.stop.set()
        if self.thread:
            self.thread.join(100)
        if self.root.is_dir() and (not self.thread or not self.thread.is_alive()):
            shutil.rmtree(self.root)
