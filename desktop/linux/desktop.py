#!/usr/bin/python3
"""Native desktop UI for the bwdacc Linux connector."""
import json
import queue
import subprocess
import threading
import time
from pathlib import Path

import gi
import qrcode

gi.require_version("Gtk", "3.0")
gi.require_version("Gdk", "3.0")
from gi.repository import Gdk, GdkPixbuf, Gio, GLib, Gtk


def label(text, style=None):
    widget = Gtk.Label(label=text, xalign=0, wrap=True)
    if style:
        widget.get_style_context().add_class(style)
    return widget


class Desktop(Gtk.Application):
    def __init__(self):
        super().__init__(application_id="com.github.lealcc.bwdacc", flags=Gio.ApplicationFlags.FLAGS_NONE)
        self.window = self.proc = self.invite = None
        self.dialogs = {}
        self.messages = queue.Queue()
        self.busy = True
        self.enabled = False
        self.reachable = False
        self.fatal = False
        self.saved_url = None
        self.known_networks = self.known_devices = None
        self.expiry = 0
        self.next_poll = 0

    def do_activate(self):
        if self.window:
            self.window.present()
            return
        css = Gtk.CssProvider()
        css.load_from_data(b"""
            window.background { background: #18181d; color: #f5f3f7; }
            .brand { font: bold 30px Sans; }
            .muted { color: #c1bdc9; }
            .title { font-weight: bold; font-size: 16px; }
            .panel { background: #242429; border: 1px solid #39383f; border-radius: 12px; padding: 14px; }
            .primary { background: #d6c2fb; color: #221b2d; }
            button, entry { border-radius: 8px; }
        """)
        Gtk.StyleContext.add_provider_for_screen(Gdk.Screen.get_default(), css, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        self.window = Gtk.ApplicationWindow(application=self, title="bwdacc Desktop")
        self.window.set_default_size(570, 455)
        self.window.connect("destroy", self.closed)
        scroll = Gtk.ScrolledWindow()
        scroll.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        self.window.add(scroll)
        root = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10, margin=16)
        scroll.add(root)
        header = Gtk.Box(spacing=12)
        header.pack_start(label("bwdacc", "brand"), False, False, 0)
        header.pack_start(label("Desktop", "muted"), False, False, 0)
        root.pack_start(header, False, False, 0)
        panel = self.panel(root, "Conectar ao ComfyUI")
        panel.add(label("Abra o ComfyUI neste computador e escolha a rede do celular.", "muted"))
        fields = Gtk.Grid(column_spacing=14, row_spacing=6)
        panel.add(fields)
        self.url = Gtk.Entry(text="http://127.0.0.1:8188", hexpand=True)
        self.network = Gtk.ComboBoxText(hexpand=True)
        for index, (title, widget) in enumerate([("EndereÃƒÂ§o do ComfyUI", self.url), ("Rede privada", self.network)]):
            heading = label(title)
            heading.set_mnemonic_widget(widget)
            fields.attach(heading, index, 0, 1, 1)
            fields.attach(widget, index, 1, 1, 1)
        actions = Gtk.Box(spacing=8)
        self.toggle = Gtk.Button(label="Conectar")
        self.toggle.get_style_context().add_class("primary")
        self.toggle.connect("clicked", self.toggle_connection)
        self.pair = Gtk.Button(label="Parear celular")
        self.pair.connect("clicked", lambda *_: self.send("invite"))
        actions.add(self.toggle)
        actions.add(self.pair)
        panel.add(actions)
        self.status = label("Abrindo chaveiro da sessÃƒÂ£oÃ¢â‚¬Â¦", "muted")
        panel.add(self.status)
        self.error = label("")
        self.error.set_no_show_all(True)
        panel.add(self.error)
        self.devices = self.panel(root, "Celulares pareados")
        self.device_rows = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        self.devices.add(self.device_rows)
        self.controls()
        self.window.show_all()
        try:
            self.proc = subprocess.Popen([str(Path(__file__).resolve().with_name("bwdacc-connector"))], stdin=subprocess.PIPE,
                                         stdout=subprocess.PIPE, text=True, bufsize=1)
        except OSError as ex:
            self.failure(str(ex))
            return
        self.reader = threading.Thread(target=self.read_host, daemon=True)
        self.reader.start()
        GLib.timeout_add(150, self.tick)

    def panel(self, parent, title):
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        box.get_style_context().add_class("panel")
        parent.pack_start(box, False, False, 0)
        box.add(label(title, "title"))
        return box

    def controls(self):
        can_change = not self.busy and not self.fatal
        self.toggle.set_sensitive(can_change and (self.enabled or self.network.get_active_id() is not None))
        self.pair.set_sensitive(can_change and self.reachable)
        self.network.set_sensitive(can_change and not self.enabled)
        self.url.set_sensitive(can_change and not self.enabled)

    def toggle_connection(self, *_):
        self.error.hide()
        self.send("disconnect" if self.enabled else "connect", url=self.url.get_text(), address=self.network.get_active_id())

    def send(self, op, **fields):
        if self.fatal or not self.proc:
            return
        if op not in ("answer", "cancel-invite", "status"):
            self.busy = True
            self.controls()
        try:
            self.proc.stdin.write(json.dumps(dict(op=op, **fields)) + "\n")
            self.proc.stdin.flush()
        except (BrokenPipeError, OSError):
            self.failure("O conector encerrou. Abra o bwdacc novamente.")

    def read_host(self):
        try:
            for line in self.proc.stdout:
                self.messages.put(json.loads(line))
        finally:
            self.messages.put({"kind": "eof"})

    def tick(self):
        if not self.window:
            return False
        while not self.messages.empty():
            event = self.messages.get()
            kind = event["kind"]
            if kind == "state":
                self.update(event)
            elif kind == "error":
                self.error.set_text(event["message"])
                self.error.show()
            elif kind == "fatal":
                self.failure(event["message"])
            elif kind == "eof" and not self.fatal:
                self.failure("O conector encerrou. Abra o bwdacc novamente.")
            elif kind == "invite":
                self.show_qr(event)
            elif kind == "approval":
                self.approve(event)
            elif kind == "approval-ended":
                dialog = self.dialogs.pop(event["id"], None)
                if dialog:
                    dialog.destroy()
        if self.invite and time.time() >= self.expiry:
            self.invite.destroy()
        if not self.busy and not self.fatal and time.monotonic() >= self.next_poll:
            self.next_poll = time.monotonic() + 5
            self.send("status")
        return not self.fatal

    def failure(self, message):
        self.fatal = True
        self.status.set_text(message)
        self.controls()

    def update(self, event):
        self.busy = False
        self.enabled = event["enabled"]
        self.reachable = bool(event["endpoint"])
        if self.saved_url != event["url"]:
            self.saved_url = event["url"]
            self.url.set_text(self.saved_url)
        choices = event["networks"]
        if self.known_networks != choices:
            previous = self.network.get_active_id()
            self.known_networks = choices
            self.network.remove_all()
            for n in choices:
                self.network.append(n["ip"], n["label"] + " Ã‚Â· " + n["ip"])
            if not self.network.set_active_id(event["selected"] or previous or ""):
                self.network.set_active(0)
        self.toggle.set_label("Desconectar" if self.enabled else "Conectar")
        detail = event["detail"]
        if not choices and not self.enabled:
            detail = "Conecte este computador ao Wi-Fi, Ethernet ou Tailscale."
        if self.enabled and not event["engine"]:
            detail += "\nAguardando o ComfyUI local."
        self.status.set_text(detail)
        if self.known_devices != event["devices"]:
            self.known_devices = event["devices"]
            for child in self.device_rows.get_children():
                child.destroy()
            if not self.known_devices:
                self.device_rows.add(label("Nenhum celular pareado.", "muted"))
            for dev in self.known_devices:
                row = Gtk.Box(spacing=10)
                row.pack_start(label(dev["name"] or "Android"), True, True, 0)
                btn = Gtk.Button(label="Remover")
                btn.connect("clicked", self.remove_device, dev)
                row.add(btn)
                self.device_rows.add(row)
            self.device_rows.show_all()
        if not self.reachable and self.invite:
            self.invite.destroy()
        self.controls()

    def remove_device(self, _, dev):
        dialog = self.question("Remover o pareamento?", dev["name"] or "Android")
        def respond(dlg, response):
            dlg.destroy()
            if response == Gtk.ResponseType.YES:
                self.send("revoke", id=dev["id"])
        dialog.connect("response", respond)
        dialog.show_all()

    def question(self, title, detail):
        dlg = Gtk.MessageDialog(transient_for=self.window, modal=True, message_type=Gtk.MessageType.QUESTION,
                                buttons=Gtk.ButtonsType.YES_NO, text=title)
        dlg.format_secondary_text(detail)
        dlg.set_default_response(Gtk.ResponseType.NO)
        return dlg

    def approve(self, event):
        if self.invite:
            self.invite.destroy()
        dlg = self.question("Permitir acesso deste celular?", event["name"] or "Android")
        self.dialogs[event["id"]] = dlg
        def respond(dialog, response):
            self.dialogs.pop(event["id"], None)
            self.send("answer", id=event["id"], accept=response == Gtk.ResponseType.YES)
            dialog.destroy()
        dlg.connect("response", respond)
        dlg.show_all()

    def show_qr(self, event):
        qr = qrcode.QRCode(box_size=1, border=4)
        qr.add_data(event["uri"])
        matrix = qr.get_matrix()
        # In-memory raster. The ticket never reaches a file or clipboard.
        side = len(matrix)
        pixels = bytes(0 if dot else 255 for row in matrix for dot in row)
        loader = GdkPixbuf.PixbufLoader.new_with_type("pnm")
        loader.write(f"P5\n{side} {side}\n255\n".encode() + pixels)
        loader.close()
        pix = loader.get_pixbuf().scale_simple(side*4, side*4, GdkPixbuf.InterpType.NEAREST)
        self.invite = dlg = Gtk.Dialog(title="Parear celular", transient_for=self.window, modal=True)
        self.expiry = event["expires"]
        dlg.add_button("Fechar", Gtk.ResponseType.CLOSE)
        box = dlg.get_content_area()
        box.set_border_width(14)
        box.set_spacing(8)
        box.add(Gtk.Image.new_from_pixbuf(pix))
        box.add(label("No Android, abra Ajustes Ã¢â‚¬Âº ConexÃƒÂ£o Ã¢â‚¬Âº Parear com Desktop. O QR vale por 2 minutos."))
        dlg.connect("response", lambda dialog, _: dialog.destroy())
        def dismissed(*_):
            self.invite = None
            self.send("cancel-invite")
        dlg.connect("destroy", dismissed)
        dlg.show_all()

    def closed(self, *_):
        self.window = None
        if self.proc and self.proc.stdin:
            self.proc.stdin.close()


if __name__ == "__main__":
    raise SystemExit(Desktop().run(None))
