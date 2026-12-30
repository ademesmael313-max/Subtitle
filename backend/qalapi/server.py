"""HTTP server entry point.

``python -m qalapi.server`` starts the API. The handler is a thin adapter over
:class:`qalapi.api.Api`; all behaviour lives there so it can be tested without a
socket.

Deployment is intentionally boring: a single process, one SQLite file, one audio
directory. For production, put it behind a TLS-terminating reverse proxy and run
more than one process only after moving the job queue out of the in-process thread
pool — see ``docs/PHASE5_BACKEND.md``.
"""

from __future__ import annotations

import argparse
import logging
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from .api import Api, Request
from .auth import TokenService
from .billing import BillingService
from .catalog import Catalog
from .config import Settings
from .ledger import Ledger
from .payments.chapa import ChapaProvider
from .payments.play import PlayBillingProvider
from .payments.sandbox import SandboxProvider
from .webhooks import WebhookProcessor
from .jobs import JobEngine
from .providers.dryrun import DryRunStt, DryRunTranslation
from .providers.router import ProviderRouter
from .retention import AudioVault, install
from .store import Store

logger = logging.getLogger("qalapi")


class Handler(BaseHTTPRequestHandler):
    server_version = "QalAPI/1.0"
    api: Api  # injected by the factory below

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        # The default logger writes the request line, which can include a token in
        # a query string. Route access logs through the redacting logger instead.
        logger.info("http %s", fmt % args)

    def _dispatch(self, method: str) -> None:
        parsed = urlparse(self.path)
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else b""
        request = Request(
            method=method,
            path=parsed.path,
            headers={k.lower(): v for k, v in self.headers.items()},
            body=body,
            query=parse_qs(parsed.query),
        )
        response = self.api.handle(request)
        self.send_response(response.status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(response.body())))
        for key, value in (response.headers or {}).items():
            self.send_header(key, value)
        self.end_headers()
        if body is not None and method != "HEAD":
            self.wfile.write(response.body())

    def do_GET(self) -> None:  # noqa: N802
        self._dispatch("GET")

    def do_POST(self) -> None:  # noqa: N802
        self._dispatch("POST")

    def do_PUT(self) -> None:  # noqa: N802
        self._dispatch("PUT")

    def do_DELETE(self) -> None:  # noqa: N802
        self._dispatch("DELETE")


def build(settings: Settings, *, registry: dict | None = None, dryrun: bool = True) -> tuple[Api, JobEngine]:
    store = Store(settings.database_path)
    vault = AudioVault(settings.audio_root, settings.retention)
    tokens = TokenService()

    registry = dict(registry or {})
    if dryrun:
        registry.setdefault("dryrun", DryRunStt())
        registry.setdefault("dryrun_translation", DryRunTranslation())

    router = ProviderRouter(settings.routing_table(), registry)

    ledger = Ledger(settings.ledger_path)
    webhooks = WebhookProcessor(settings.payments_path)
    billing = BillingService(ledger)

    engine = JobEngine(store, vault, router, settings, billing=billing)
    api = Api(
        store, vault, engine, settings, tokens,
        ledger=ledger,
        catalog=Catalog(),
        billing=billing,
        webhooks=webhooks,
        payments={
            "chapa": ChapaProvider(
                secret_key=settings.chapa_secret_key,
                webhook_secret=settings.chapa_webhook_secret,
            ),
            "play": PlayBillingProvider(
                enabled=settings.play_billing_enabled,
                service_account_json=settings.play_service_account,
                package_name=settings.play_package_name,
            ),
            "sandbox": SandboxProvider(),
        },
    )
    return api, engine


def serve(settings: Settings, *, registry: dict | None = None, dryrun: bool = True) -> ThreadingHTTPServer:
    install()
    api, engine = build(settings, registry=registry, dryrun=dryrun)
    handler = type("BoundHandler", (Handler,), {"api": api})
    httpd = ThreadingHTTPServer((settings.host, settings.port), handler)
    httpd.daemon_threads = True
    # Clear audio left behind by a process that died mid-job.
    vault = engine.vault
    active = {j["id"] for j in store_list(store=api.store)}
    vault.sweep(active, older_than_s=0)
    logger.info("listening on http://%s:%d", settings.host, settings.port)
    return httpd


def store_list(store: Store) -> list[dict]:
    return [dict(r) for r in store._connect().execute("SELECT id FROM jobs").fetchall()]


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="qalapi")
    parser.add_argument("--host", default=None)
    parser.add_argument("--port", type=int, default=None)
    parser.add_argument("--db", default=None)
    parser.add_argument("--no-dryrun", action="store_true", help="disable the offline providers")
    args = parser.parse_args(argv)

    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    install()

    settings = Settings.from_env()
    if args.host:
        settings.host = args.host
    if args.port:
        settings.port = args.port
    if args.db:
        settings.database_path = args.db

    httpd = serve(settings, dryrun=not args.no_dryrun)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
