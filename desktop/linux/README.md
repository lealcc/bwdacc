# bwdacc Desktop for Linux

[Download the installer for Ubuntu, Debian or Linux Mint (amd64)](https://github.com/lealcc/bwdacc/releases/download/linux-v0.8.0-1/bwdacc-desktop_0.8.0-1_amd64.deb).

Open the downloaded `.deb` with the system's software installer and click **Install**. Launch **bwdacc Desktop** from the applications menu as your usual user. The package includes the connector runtime. The desktop session supplies GTK and a Secret Service keyring. A package manager can install the listed dependencies.

If your file manager opens the archive viewer, run the following command from the folder containing the downloaded file.

```sh
sudo apt install ./bwdacc-desktop_0.8.0-1_amd64.deb
```

## Connect a phone

1. Start your existing ComfyUI under the same Linux user and bind it to `127.0.0.1`. The connector initially looks on port 8188.
2. Open **bwdacc Desktop**, choose your Wi-Fi, Ethernet or Tailscale address, then click **Conectar**. If your firewall is active, allow TCP 8190 only on the intended private network.
3. Click **Parear celular**. On Android, open **Ajustes › Conexão › Parear com Desktop**, scan the QR code and approve the device in the Linux window.
4. Keep the connector and ComfyUI running while using the phone. Reopening the connector restores the selected private address and approved devices. Use **Remover** to revoke a phone or **Desconectar** to stop listening.

This Linux preview connects to an existing ComfyUI. Install ComfyUI, GPU drivers, models and custom nodes separately. The managed ComfyUI installer and model downloads in the Windows edition are Windows-specific.

Pairing uses the Android app's existing pinned HTTPS protocol. The connector stores encrypted identity and device records under `$XDG_STATE_HOME/bwdacc-desktop` (default `~/.local/state/bwdacc-desktop`). The encryption key is kept in the desktop keyring. If the keyring is locked, unlock it in the same graphical session and reopen the connector.

## Build and test

On a Linux x86-64 build machine with .NET 10 SDK, `dpkg-deb` and standard Unix tools, run `sh desktop/linux/build-deb.sh` at the repository root. The build produces a Debian package and a SHA-256 file under `desktop/artifacts/`. To verify a download, place both files together and run `sha256sum -c bwdacc-desktop_0.8.0-1_amd64.deb.sha256`.

The installed-package smoke test uses a temporary user home, private D-Bus session, keyring, virtual display, isolated network and a small ComfyUI fixture. In a disposable Ubuntu VM with the package installed, install test dependencies `xvfb xauth dbus-x11 python3-cryptography` and run `sudo sh desktop/linux/tests/smoke.sh`. It exercises QR display, desktop approval, the authenticated proxy, revocation and reconnection.

Ubuntu 24.04 x86-64 under WSL2 was used for the installation and GTK tests. Debian 12+ and Mint 21+ on x86-64 with the listed dependencies are packaging targets. Physical phones, GPU workloads and a live Tailscale network were outside this Linux package test.
