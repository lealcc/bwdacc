"""Receive encrypted requests from the Drive reader. Account credentials stay in its origin."""
import hmac
import queue
import re

class DriveInbox:
    def __init__(self, session, nonce, on_ready):
        self.session = session
        self.nonce = nonce
        self.on_ready = on_ready
        self.queue = queue.Queue(maxsize=2)
        self.last = None

    def message(self, nonce, kind, value):
        if self.session.stop.is_set() or not isinstance(nonce, str) or not hmac.compare_digest(nonce, self.nonce):
            raise ValueError("Sessão encerrada ou convite inválido.")
        if kind == "bwdacc-mailbox":
            if not isinstance(value, str) or not re.fullmatch(r"[a-zA-Z0-9_-]{10,160}", value):
                raise ValueError("Arquivo inválido.")
            if self.session.mailbox != value:
                if self.session.mailbox:
                    raise ValueError("O arquivo da sessão mudou.")
                self.session.mailbox = value
                self.on_ready()
            return
        if kind != "bwdacc-request" or not self.session.mailbox or not isinstance(value, dict):
            raise ValueError("Pedido inválido.")
        key = value.get("id", "")
        if (value.get("session") != self.session.id or value.get("bwdacc") != 2 or
                not isinstance(key, str) or not re.fullmatch(r"[a-f0-9]{32}", key) or
                not isinstance(value.get("payload"), str) or len(value["payload"]) > 3 * 1024 * 1024):
            raise ValueError("Pedido inválido.")
        if self.last != key:
            self.queue.put_nowait(value)
            self.last = key

    def receive(self, session):
        try:
            request = self.queue.get_nowait()
        except queue.Empty:
            return
        session.accept_envelope(request)
