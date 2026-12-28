# AnixQ ID staging

This is an isolated **private loopback-only** account API prototype. Do not expose it directly to public clients. Registration is disabled in the service. No provider credentials or existing user history are used by the staging environment.

Local tests: `python -m unittest -v test_api` (requires httpx for TestClient). Staging service: after checking resources, verify Python 3.11+, venv, and the installer, then run `sh install-staging.sh` as server administrator. It refuses to overwrite an existing deployment. Check `curl http://127.0.0.1:18765/v1/health`. Rollback: `systemctl disable --now anixq-id.service` (retains data).

Required before public use: reviewed TLS endpoint, secure rate limits against the real client IP, independent backups and recovery, abuse protection, privacy/retention information, migration/client tests. This prototype does not yet perform provider authorization or TV device enrollment. Never pass external service passwords, cookies or authorization tokens through the library API.
