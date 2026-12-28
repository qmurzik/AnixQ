#!/bin/sh
set -eu
cd "$(dirname "$0")"
install -d -m 0700 /var/backups/anixq-id
install -d -m 0755 /opt/anixq-id/ops
install -m 0644 backup.py /opt/anixq-id/ops/backup.py
install -m 0644 anixq-backup.service anixq-backup.timer /etc/systemd/system/
systemctl daemon-reload
systemctl start anixq-backup.service
systemctl enable --now anixq-backup.timer
