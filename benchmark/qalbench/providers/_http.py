"""Tiny HTTP helpers built on the standard library.

The harness must run anywhere without a dependency install, so requests and
httpx are deliberately avoided.  Retries are limited to idempotent-safe
transient failures (429 and 5xx) with exponential backoff.
"""

from __future__ import annotations

import json
import mimetypes
import time
import uuid
from dataclasses import dataclass
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


class HttpError(RuntimeError):
    def __init__(self, message: str, *, status: int | None = None, body: bytes = b""):
        super().__init__(message)
        self.status = status
        self.body = body


@dataclass
class HttpResponse:
    status: int
    body: bytes
    headers: dict[str, str]
    elapsed_ms: float

    def json(self) -> dict:
        try:
            return json.loads(self.body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            raise HttpError(f"response was not valid JSON: {exc}", status=self.status, body=self.body) from None


def request(
    method: str,
    url: str,
    *,
    headers: dict[str, str] | None = None,
    body: bytes | None = None,
    timeout: float = 120.0,
    retries: int = 2,
    backoff_s: float = 1.0,
) -> HttpResponse:
    """Perform one HTTP request with bounded retries.  Never raises on 4xx/5xx."""
    attempt = 0
    while True:
        started = time.monotonic()
        req = Request(url, data=body, method=method, headers=headers or {})
        try:
            with urlopen(req, timeout=timeout) as resp:
                payload = resp.read()
                elapsed = (time.monotonic() - started) * 1000.0
                return HttpResponse(
                    status=resp.status,
                    body=payload,
                    headers={k.lower(): v for k, v in resp.headers.items()},
                    elapsed_ms=elapsed,
                )
        except HTTPError as exc:
            payload = exc.read()
            elapsed = (time.monotonic() - started) * 1000.0
            if exc.code in (429, 500, 502, 503, 504) and attempt < retries:
                attempt += 1
                time.sleep(backoff_s * (2 ** (attempt - 1)))
                continue
            return HttpResponse(
                status=exc.code,
                body=payload,
                headers={k.lower(): v for k, v in (exc.headers or {}).items()},
                elapsed_ms=elapsed,
            )
        except URLError as exc:
            if attempt < retries:
                attempt += 1
                time.sleep(backoff_s * (2 ** (attempt - 1)))
                continue
            raise HttpError(f"network error calling {url}: {exc.reason}") from None


def require_success(response: HttpResponse, *, what: str) -> HttpResponse:
    if response.status >= 400:
        snippet = response.body[:400].decode("utf-8", "replace")
        raise HttpError(
            f"{what} failed with HTTP {response.status}: {snippet}",
            status=response.status,
            body=response.body,
        )
    return response


def guess_content_type(path: str) -> str:
    guessed, _ = mimetypes.guess_type(path)
    return guessed or "application/octet-stream"


def encode_multipart(
    fields: dict[str, str | list[str]],
    files: dict[str, tuple[str, bytes, str]],
) -> tuple[bytes, str]:
    """Encode a multipart/form-data body.  Returns (body, content_type)."""
    boundary = f"----qalbench{uuid.uuid4().hex}"
    delimiter = f"--{boundary}".encode()
    chunks: list[bytes] = []
    for name, value in fields.items():
        values = value if isinstance(value, list) else [value]
        for item in values:
            chunks.append(delimiter)
            chunks.append(
                f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode()
                + str(item).encode()
                + b"\r\n"
            )
    for name, (filename, payload, content_type) in files.items():
        chunks.append(delimiter)
        chunks.append(
            (
                f'Content-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                f"Content-Type: {content_type}\r\n\r\n"
            ).encode()
            + payload
            + b"\r\n"
        )
    chunks.append(f"--{boundary}--\r\n".encode())
    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"
