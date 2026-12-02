"""Run via smoke.sh in a disposable Ubuntu VM after installing the .deb."""
import hashlib
import http.client
import importlib.util
import json
import os
import ssl
import subprocess
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlsplit

from cryptography import x509
from cryptography.hazmat.primitives import serialization
from gi.repository import GLib

spec = importlib.util.spec_from_file_location("bwdacc_linux", "/usr/lib/bwdacc-desktop/desktop.py")
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
Gtk = ui.Gtk


class ComfyFixture(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_GET(self):
        payload = {"/system_stats": {"system": {"comfyui_version": "fixture"}, "devices": []},
                   "/object_info": {"LoadImage": {}}, "/queue": {"queue_running": [], "queue_pending": []}}
        self.send_response(200 if self.path in payload else 404)
        self.end_headers()
        self.wfile.write(json.dumps(payload.get(self.path, {})).encode())


server = ThreadingHTTPServer(("127.0.0.1", 0), ComfyFixture)
threading.Thread(target=server.serve_forever, daemon=True).start()
app = ui.Desktop()
app.register(None)
app.activate()
pool = ThreadPoolExecutor(1)


def until(condition, timeout=25):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        GLib.MainContext.default().iteration(False)
        if app.fatal:
            raise AssertionError(app.status.get_text())
        if condition():
            return
        time.sleep(.012)
    raise AssertionError("Timeout: " + app.status.get_text() + " " + app.error.get_text())


def request(path, pin, payload=None, token=None):
    # The Android client authenticates the self-signed certificate by its SPKI pin.
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    conn = http.client.HTTPSConnection("10.77.0.1", 8190, context=context, timeout=12)
    try:
        conn.connect()
        public = x509.load_der_x509_certificate(conn.sock.getpeercert(binary_form=True)).public_key()
        der = public.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
        assert hashlib.sha256(der).hexdigest() == pin
        headers = {"Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        conn.request("POST" if payload else "GET", path, json.dumps(payload).encode() if payload else None, headers)
        response = conn.getresponse()
        return response.status, json.loads(response.read())
    finally:
        conn.close()


until(lambda: not app.busy)
assert app.network.set_active_id("10.77.0.1")
app.url.set_text(f"http://127.0.0.1:{server.server_port}")
app.toggle.clicked()
until(lambda: app.reachable)
seen = []
render_qr = app.show_qr


def qr(event):
    render_qr(event)
    assert app.invite.get_content_area().get_children()[0].get_pixbuf().get_width() >= 200
    seen.append(parse_qs(urlsplit(event["uri"]).query))


app.show_qr = qr
for accept in (False, True):
    count = len(seen)
    app.pair.clicked()
    until(lambda: len(seen) > count)
    code = seen[-1]
    pin, ticket = code["pin"][0], code["ticket"][0]
    assert code["endpoint"] == ["https://10.77.0.1:8190"]
    before = {"ticket": ticket, "name": "Fixture phone"}
    pairing = pool.submit(request, "/bwdacc/pair", pin, before)
    until(lambda: bool(app.dialogs))
    next(iter(app.dialogs.values())).response(Gtk.ResponseType.YES if accept else Gtk.ResponseType.NO)
    until(pairing.done)
    status, answer = pairing.result()
    assert status == (200 if accept else 403)
until(lambda: bool(app.known_devices))
token = answer["token"]
assert request("/queue", pin, token=token) == (200, {"queue_running": [], "queue_pending": []})
assert request("/queue", pin)[0] == 401
assert request("/bwdacc/pair", pin, before)[0] == 403
app.window.destroy()
assert app.proc.wait(timeout=12) == 0

proc = subprocess.Popen(["/usr/lib/bwdacc-desktop/bwdacc-connector"], stdin=subprocess.PIPE,
                        stdout=subprocess.PIPE, text=True)
def state():
    event = json.loads(proc.stdout.readline())
    assert event["kind"] == "state", event.get("message")
    return event

assert state()["engine"]
assert request("/bwdacc/status", pin, token=token)[1]["paired"]
proc.stdin.write(json.dumps({"op":"revoke", "id":answer["deviceId"]})+"\n")
proc.stdin.flush()
assert not state()["devices"]
assert request("/queue", pin, token=token)[0] == 401
proc.stdin.write('{"op":"disconnect"}\n')
proc.stdin.flush()
assert not state()["enabled"]
proc.stdin.close()
assert proc.wait(timeout=12) == 0
for file in (Path(os.environ["XDG_STATE_HOME"])/"bwdacc-desktop"/"pairing").iterdir():
    assert file.stat().st_mode & 0o077 == 0
    assert token.encode() not in file.read_bytes()
pool.shutdown()
server.shutdown()
print("PASS: installed GTK app, private network, QR, both approval choices, pinned HTTPS, authenticated proxy, restart, revocation and disconnect.")
