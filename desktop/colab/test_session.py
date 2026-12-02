import base64
import hashlib
import json
import secrets
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import tempfile
import threading
import time
import unittest
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit
from session import Session
from drive_inbox import DriveInbox
from unittest.mock import Mock, patch


class Fixture(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"image-result" if self.path.startswith("/view?") else b"{}")

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        self.server.received.append((self.path, body))
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b'{"prompt_id":"test"}')


class ColabFilesTest(unittest.TestCase):
    def test_bound_reader_and_mailbox(self):
        with tempfile.TemporaryDirectory() as tmp:
            session = Session(tmp, 0, lambda _: True)
            self.assertEqual(session.renew(), "")
            nonce = secrets.token_hex(16)
            ready = Mock()
            inbox = DriveInbox(session, nonce, ready)
            file = "private_file_123"
            with self.assertRaises(ValueError):
                inbox.message("wrong", "bwdacc-mailbox", file)
            inbox.message(nonce, "bwdacc-mailbox", file)
            inbox.message(nonce, "bwdacc-mailbox", file)
            ready.assert_called_once()
            with self.assertRaises(ValueError):
                inbox.message(nonce, "bwdacc-mailbox", "other_private_file")
            invitation = parse_qs(urlsplit(session.renew()).query)
            self.assertEqual(invitation["v"], ["3"])
            self.assertEqual(invitation["file"], [file])
            packet = {"bwdacc":2,"session":session.id,"id":"e"*32,"payload":"ciphertext"}
            with self.assertRaises(ValueError):
                inbox.message(nonce,"bwdacc-request",dict(packet, session="f"*32))
            inbox.message(nonce, "bwdacc-request", packet)
            inbox.message(nonce, "bwdacc-request", packet)
            with patch.object(session, "accept_envelope") as accept:
                inbox.receive(session)
                inbox.receive(session)
                accept.assert_called_once_with(packet)
            session.close()
            with self.assertRaises(ValueError):
                inbox.message(nonce,"bwdacc-request",packet)

    def test_pair_submit_read_and_revoke(self):
        with tempfile.TemporaryDirectory() as tmp, ThreadingHTTPServer(("127.0.0.1",0),Fixture) as server:
            server.received = []
            threading.Thread(target=server.serve_forever,daemon=True).start()
            session = Session(tmp,server.server_port,lambda name: name=="Test Android")

            session.mailbox = "private_test_file"
            self.addCleanup(server.shutdown)
            def request(method,path,body=None,key=None,**fields):
                key=key or uuid.uuid4().hex
                secret=fields.get("ticket" if path == "/pair" else "token", "")
                req={"method":method,"path":path,"issued":int(time.time()),**fields}
                if body is not None:
                    req["body"]=base64.b64encode(body).decode()
                iv=secrets.token_bytes(12)
                blob=iv+AESGCM(hashlib.sha256(secret.encode()).digest()).encrypt(
                    iv,json.dumps(req).encode(),(session.id+"/"+key).encode())
                session.accept_envelope({"id":key,"session":session.id,"bwdacc":2,"pair":path=="/pair",
                                         "payload":base64.b64encode(blob).decode()})
                done=session.root / (key+".done")
                if not done.exists():
                    return 403,b""
                return json.loads(done.read_text())["status"], (session.root / (key+".out")).read_bytes()
            def pair(name):
                invite=parse_qs(urlsplit(session.renew()).query)
                ticket=invite["ticket"][0]
                result=request("POST","/pair",ticket=ticket,device=name)
                self.assertEqual(request("POST","/pair",ticket=ticket,device=name)[0],403)
                return result
            try:
                self.assertEqual(pair("other")[0],403)
                status,data=pair("Test Android")
                self.assertEqual(status,200)
                token=json.loads(data)["token"]
                self.assertEqual(request("GET","/queue",token="wrong")[0],403)
                self.assertEqual(request("GET","/notebook",token=token)[0],404)
                rid=uuid.uuid4().hex
                self.assertEqual(request("POST","/prompt",b'{"prompt":{}}',rid,token=token)[0],200)
                self.assertEqual(request("POST","/prompt",b'{"prompt":{}}',rid,token=token)[0],200)
                self.assertEqual(request("GET","/view?filename=result.png",token=token),(200,b"image-result"))
                self.assertEqual(server.received,[("/prompt",b'{"prompt":{}}')])
                transfer = uuid.uuid4().hex
                chunk = b"r" * (1024 * 1024)
                fields = {"token": token, "transfer": transfer}
                self.assertEqual(request("POST","/bwdacc/chunk",chunk,offset=0,**fields)[0],200)
                self.assertEqual(request("POST","/bwdacc/chunk",b"bad",offset=1,**fields)[0],409)
                self.assertEqual(request("POST","/bwdacc/chunk",b"end",offset=len(chunk),**fields)[0],200)
                self.assertEqual(request("POST","/upload/image",offset=len(chunk)+3,**fields)[0],200)
                self.assertEqual(server.received[-1], ("/upload/image",chunk+b"end"))
                self.assertFalse((session.root/(transfer+".part")).exists())
                self.assertEqual(request("POST","/prompt",b"past",token=token,issued=0)[0],403)
                pair("Test Android")
                self.assertEqual(request("GET","/queue",token=token)[0],403)
                invite=parse_qs(urlsplit(session.renew()).query)
                session.expires=0
                self.assertEqual(request("POST","/pair",ticket=invite["ticket"][0],device="Test Android")[0],403)
            finally:
                session.close()
                server.shutdown()
            self.assertFalse(session.root.exists())


if __name__=="__main__":
    unittest.main()
