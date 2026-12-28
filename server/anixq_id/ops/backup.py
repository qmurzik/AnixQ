"""Encrypted local online SQLite snapshot with a verified round trip."""
import os
import sqlite3
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

ROOT = Path("/var/backups/anixq-id")
DB = Path("/var/lib/anixq-id/accounts.sqlite3")
MAGIC = b"ANIXQDB1"
MAX = 100 * 1024 * 1024

def check(path):
    with sqlite3.connect(f"file:{path}?mode=ro",uri=True) as db:
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise RuntimeError("snapshot integrity failed")

def main(root=ROOT, db_path=DB):
    key_path = root / "key.bin"
    os.umask(0o077)
    root.mkdir(mode=0o700,parents=True,exist_ok=True)
    if not key_path.exists():
        fd=os.open(key_path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
        with os.fdopen(fd,"wb") as out:
            out.write(AESGCM.generate_key(bit_length=256))
    key=key_path.read_bytes()
    if len(key)!=32: raise RuntimeError("invalid backup key")
    with tempfile.TemporaryDirectory(dir=root) as d:
        snap=Path(d)/"snapshot.sqlite3"
        with sqlite3.connect(f"file:{db_path}?mode=ro",uri=True) as src, sqlite3.connect(snap) as dst:
            src.backup(dst)
        if snap.stat().st_size>MAX: raise RuntimeError("backup size exceeds safety limit")
        check(snap)
        nonce=os.urandom(12)
        box=MAGIC+nonce+AESGCM(key).encrypt(nonce,snap.read_bytes(),MAGIC)
        encrypted=Path(d)/"data.enc"; encrypted.write_bytes(box)
        restored=Path(d)/"restore.sqlite3"; restored.write_bytes(AESGCM(key).decrypt(box[8:20],box[20:],MAGIC))
        check(restored)
        name=datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")+".enc"
        encrypted.replace(root/name)
    snapshots=sorted(root.glob("20??????T??????Z.enc"),reverse=True)
    for path in snapshots[7:]: path.unlink()
    print("Encrypted snapshot created and integrity verified")
if __name__=="__main__": main()
