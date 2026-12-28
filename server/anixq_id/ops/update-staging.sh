#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
test -f /opt/anixq-id/api.py
# SQLite backup before changing the staging service; do not touch other services.
install -d -m 0700 /var/backups/anixq-id
if test -e /opt/anixq-id/ops/backup.py; then
  /opt/anixq-certbot/bin/python /opt/anixq-id/ops/backup.py
fi
cp /opt/anixq-id/api.py /opt/anixq-id/api.py.previous
cp /etc/systemd/system/anixq-id.service /etc/systemd/system/anixq-id.service.previous
/opt/anixq-id/venv/bin/pip install --no-input --disable-pip-version-check -r requirements.txt
for file in api.py live.py pairing.py rooms.py provider_links.py; do
  if test -f "$file"; then install -m 0644 "$file" /opt/anixq-id/; fi
done
install -m 0644 requirements.txt /opt/anixq-id/
install -m 0644 anixq-id.service /etc/systemd/system/anixq-id.service
# Only trust the local nginx proxy, which overwrites X-Forwarded-For.
sed -i 's/--no-proxy-headers/--proxy-headers --forwarded-allow-ips 127.0.0.1/' /etc/systemd/system/anixq-id.service
systemctl daemon-reload
systemctl restart anixq-id.service
