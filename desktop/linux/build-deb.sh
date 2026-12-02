#!/bin/sh
set -eu
export LC_ALL=C
src=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
out=$(realpath -m -- "${1:-$src/../artifacts}")
mkdir -p "$out"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
tree=$work/package
bin=$tree/usr/lib/bwdacc-desktop
mkdir -p "$bin" "$tree/DEBIAN" "$tree/usr/bin" "$tree/usr/share/applications" \
    "$tree/usr/share/icons/hicolor/scalable/apps" "$tree/usr/share/doc/bwdacc-desktop"
if [ "$#" -gt 1 ]; then
    runtime=$(realpath -- "$2") # Existing clean linux-x64 publish output for cross-builds.
else
    runtime=$work/host
    dotnet publish "$src/host/Bwdacc.Linux.csproj" -c Release -r linux-x64 --self-contained true \
        -p:RestoreLockedMode=true -o "$runtime"
fi
install -m 0755 "$runtime/bwdacc-connector" "$bin/"
for lib in "$runtime"/*.so "$runtime"/*.so.*; do
    [ ! -f "$lib" ] || install -m 0644 "$lib" "$bin/"
done
install -m 0755 "$src/desktop.py" "$bin/"
ln -s ../lib/bwdacc-desktop/desktop.py "$tree/usr/bin/bwdacc-desktop"
install -m 0644 "$src/bwdacc.desktop" "$tree/usr/share/applications/"
install -m 0644 "$src/../../design/bwd-owl.svg" "$tree/usr/share/icons/hicolor/scalable/apps/bwdacc-desktop.svg"
install -m 0644 "$src/../../LICENSE" "$tree/usr/share/doc/bwdacc-desktop/copyright"
# Include notices for the bundled Microsoft.NETCore.App and ASP.NET Core runtime packs.
for notice in netcore aspnetcore; do
    install -m 0644 "$src/licenses/$notice.txt" "$tree/usr/share/doc/bwdacc-desktop/$notice.txt"
done
cat > "$tree/DEBIAN/control" <<EOF
Package: bwdacc-desktop
Version: 0.8.0-1
Section: graphics
Priority: optional
Architecture: amd64
Maintainer: bwdacc <33123488+lealcc@users.noreply.github.com>
Installed-Size: $(du -sk "$tree/usr" | cut -f1)
Depends: libc6 (>= 2.35), libgcc-s1, libstdc++6, libgssapi-krb5-2, zlib1g, libssl3 | libssl3t64, libicu70 | libicu72 | libicu74 | libicu76 | libicu78, iproute2, python3, python3-gi, gir1.2-gtk-3.0, python3-qrcode, libsecret-tools, gnome-keyring | keepassxc, dbus
Description: bwdacc desktop connector for a local ComfyUI
 Pair the bwdacc Android app with ComfyUI on the same private network.
 Uses the desktop keyring, pinned HTTPS and explicit device approval.
EOF
deb="$out/bwdacc-desktop_0.8.0-1_amd64.deb"
dpkg-deb --root-owner-group -Zxz -z3 --build "$tree" "$deb"
(cd "$out" && sha256sum "$(basename "$deb")" > "$(basename "$deb").sha256")
