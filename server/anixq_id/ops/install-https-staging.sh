#!/bin/sh
set -eu
cd "$(dirname "$0")"
test -f /etc/letsencrypt/live/anixq-id/fullchain.pem
command -v nginx >/dev/null
# Only the default site from the newly installed Debian nginx may be present.
test ! -e /etc/nginx/conf.d/anixq-id.conf
if test -L /etc/nginx/sites-enabled/default && test "$(readlink /etc/nginx/sites-enabled/default)" = /etc/nginx/sites-available/default; then
  rm /etc/nginx/sites-enabled/default
fi
install -m 0644 anixq-id-nginx.conf /etc/nginx/conf.d/anixq-id.conf
nginx -t
systemctl restart nginx
install -m 0644 anixq-cert-renew.service anixq-cert-renew.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now anixq-cert-renew.timer
