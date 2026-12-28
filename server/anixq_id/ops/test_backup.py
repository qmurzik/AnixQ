import sqlite3
import tempfile
import unittest
from pathlib import Path
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from backup import main, MAGIC
class BackupTest(unittest.TestCase):
    def test_snapshot(self):
        with tempfile.TemporaryDirectory() as d:
            root=Path(d); database=root/"sample.sqlite"; destination=root/"backups"
            with sqlite3.connect(database) as conn:
                conn.execute("CREATE TABLE sample (value TEXT)")
                conn.execute("INSERT INTO sample VALUES ('synthetic-only')")
            main(destination,database)
            encrypted=list(destination.glob("*.enc"))[0].read_bytes()
            self.assertNotIn(b"synthetic-only",encrypted)
            key=(destination/"key.bin").read_bytes()
            restored=root/"restore.sqlite"
            restored.write_bytes(AESGCM(key).decrypt(encrypted[8:20], encrypted[20:], MAGIC))
            with sqlite3.connect(restored) as conn:
                self.assertEqual(conn.execute("SELECT value FROM sample").fetchone()[0],"synthetic-only")
if __name__=="__main__": unittest.main()
