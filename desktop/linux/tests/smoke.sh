#!/bin/sh
# Run as root inside a disposable Linux test VM with the package installed.
set -eu
src=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
if [ "${1:-}" != isolated ]; then
    exec unshare --net sh "$0" isolated
fi
ip link set lo up
ip link add studio0 type veth peer name phone0
ip link set phone0 up
ip addr add 10.77.0.1/24 dev studio0
ip link set studio0 up
test_home=$(mktemp -d)
trap 'rm -rf -- "$test_home"' EXIT
install -d -o nobody -g nogroup -m 0700 "$test_home/run"
chown nobody:nogroup "$test_home"
runuser -u nobody -- env HOME="$test_home" XDG_RUNTIME_DIR="$test_home/run" \
    XDG_STATE_HOME="$test_home/state" XDG_DATA_HOME="$test_home/data" \
    dbus-run-session -- xvfb-run -a sh -ec '
        printf %s "disposable-fixture" | gnome-keyring-daemon --unlock --components=secrets >/dev/null
        exec /usr/bin/python3 "$1/installed.py"
    ' sh "$src"
