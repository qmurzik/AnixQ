"""Account-scoped provider preference metadata, not external authorization.

AnixQ ID never receives an external provider token, cookie, password, profile
identifier, or display name through these endpoints. Connected means the
currently authenticated AnixQ client *reports* a successful local sign-in.
It is not a server-verified grant and never unlocks external APIs or videos.
"""

import time

from fastapi import HTTPException, Request

PROVIDERS = ("animelib", "shikimori", "yummy")
PROVIDER_SCHEMA = """
CREATE TABLE IF NOT EXISTS provider_links (
 account_id TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
 provider TEXT NOT NULL CHECK(provider IN ('animelib','shikimori','yummy')),
 updated_at INTEGER NOT NULL,
 PRIMARY KEY(account_id, provider)
);
CREATE TABLE IF NOT EXISTS provider_device_links (
 account_id TEXT NOT NULL,
 provider TEXT NOT NULL,
 session_id TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
 PRIMARY KEY(account_id, provider, session_id),
 FOREIGN KEY(account_id, provider)
   REFERENCES provider_links(account_id, provider) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS provider_devices_session
  ON provider_device_links(session_id);
"""


def install_provider_links(app, store, limiter, body, authorize):
    """Install endpoint closures after account/session schema and auth exist."""
    with store.db() as db:
        db.executescript(PROVIDER_SCHEMA)

    def check_provider(provider):
        if provider not in PROVIDERS:
            raise HTTPException(404, "unknown_provider")

    def status(db, row, provider):
        account_id = row["account_id"]
        session_id = row["id"]
        link = db.execute(
            "SELECT updated_at FROM provider_links WHERE account_id=? AND provider=?",
            (account_id, provider),
        ).fetchone()
        configured = link is not None
        connected = configured and db.execute(
            """SELECT 1 FROM provider_device_links
               WHERE account_id=? AND provider=? AND session_id=?""",
            (account_id, provider, session_id),
        ).fetchone() is not None
        return {
            "provider": provider,
            "configured": configured,
            "local_connected": connected,
            "reauth_required": configured and not connected,
            "verification": "client_reported",
            "updated_at": link["updated_at"] if configured else None,
        }

    @app.get("/v1/providers")
    def get_providers(req: Request):
        with store.db() as db:
            row = authorize(req, db)
            limiter.take("provider-read:" + row["account_id"], 120, 60)
            return {"providers": [status(db, row, p) for p in PROVIDERS]}

    @app.put("/v1/providers/{provider}")
    async def update_provider(req: Request, provider: str):
        check_provider(provider)
        # Exact schema: reject any additional field, nested value, or string,
        # regardless of whether the caller claims it is merely display data.
        # Only the boolean report is stored; never echo the submitted object.
        data = await body(req)
        if set(data) != {"connected"} or type(data["connected"]) is not bool:
            raise HTTPException(400, "invalid_provider_metadata")
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            row = authorize(req, db)
            account, session = row["account_id"], row["id"]
            limiter.take("provider-write:" + account, 30, 60)
            now = int(time.time())
            if data["connected"]:
                db.execute(
                    """INSERT INTO provider_links VALUES(?,?,?)
                       ON CONFLICT(account_id,provider)
                       DO UPDATE SET updated_at=excluded.updated_at""",
                    (account, provider, now),
                )
                db.execute(
                    "INSERT OR IGNORE INTO provider_device_links VALUES(?,?,?)",
                    (account, provider, session),
                )
            else:
                # A local logout or expired provider session cannot revoke
                # another device's login. Preserve the remembered preference.
                changed = db.execute(
                    """DELETE FROM provider_device_links
                       WHERE account_id=? AND provider=? AND session_id=?""",
                    (account, provider, session),
                ).rowcount
                if changed:
                    db.execute(
                        """UPDATE provider_links SET updated_at=?
                           WHERE account_id=? AND provider=?""",
                        (now, account, provider),
                    )
            return status(db, row, provider)

    @app.delete("/v1/providers/{provider}")
    def forget_provider(req: Request, provider: str):
        """Forget metadata for this account, not a provider authorization."""
        check_provider(provider)
        with store.db() as db:
            db.execute("BEGIN IMMEDIATE")
            row = authorize(req, db)
            account = row["account_id"]
            limiter.take("provider-write:" + account, 30, 60)
            db.execute(
                "DELETE FROM provider_links WHERE account_id=? AND provider=?",
                (account, provider),
            )
            return status(db, row, provider)
