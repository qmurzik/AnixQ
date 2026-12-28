#!/bin/sh
set -eu
cd "$(dirname "$0")"
[ "$(id -u)" -eq 0 ] || { echo "Run as root"; exit 1; }
test ! -e /opt/anixq-id || { echo "Existing service: refusing to overwrite"; exit 1; }
test ! -e /etc/systemd/system/anixq-id.service || exit 1
getent passwd anixq-id >/dev/null || useradd -r -M -s /usr/sbin/nologin anixq-id
install -d -m 0755 /opt/anixq-id
install -m 0644 api.py live.py pairing.py rooms.py provider_links.py requirements.txt /opt/anixq-id/
python3 -m venv /opt/anixq-id/venv
/opt/anixq-id/venv/bin/pip install --no-input --disable-pip-version-check -r /opt/anixq-id/requirements.txt
install -m 0644 anixq-id.service /etc/systemd/system/anixq-id.service
systemctl daemon-reload
systemctl enable --now anixq-id.service
