"""Generic content-addressed cache for QuietCampus handwriting components.

The cache is independent of any font, handwriting model, formula renderer or page
layout. Callers pass opaque bytes (for example a transparent glyph PNG, a formula
PNG, or a rendered line-block PNG) and a complete JSON-representable key.

Contract:
    Cache(root)
    cache.get(key) -> bytes | None
    cache.put(key, data) -> None

Properties:
- The key must be a dict containing only JSON-compatible values and string object
  keys. Object key order, whitespace and Python dict insertion order do not affect
  its canonical bytes; array order does.
- The file name is derived only from SHA-256 over the canonical UTF-8 JSON. No
  caller-provided string is used as a path component.
- Each entry is one self-validating binary envelope containing an entry-format
  marker, canonical header, payload length and payload SHA-256.
- ``put`` writes a same-directory temporary file, flushes and fsyncs it, then
  publishes with ``os.replace``. Other entries are never touched.
- A missing, truncated, malformed, mis-keyed or hash-mismatched entry is reported
  as a miss. The cache never deletes a corrupt entry in ``get``; a later ``put``
  for that same key may replace it. Other entries remain intact.
- ``hits``, ``misses``, ``corrupt``, ``writes`` and byte counters are tracked per
  ``Cache`` instance and are safe to read from multiple threads. A corrupt entry
  counts as both a miss and a corrupt read; ``misses`` is therefore the value to
  use for a render manifest's ``cacheMisses``.

The store has no dependency outside the Python standard library and performs no
network, model, subprocess or global-path modification.
"""

from __future__ import annotations

import hashlib
import json
import math
import os
import struct
import threading
import time
import uuid
from pathlib import Path
from typing import Any

__all__ = ["Cache", "CacheKeyError", "canonical_key_bytes", "key_digest"]

CACHE_FORMAT = "quietcampus-cache/1"
ENTRY_FORMAT = "quietcampus-cache-entry/1"
_ENTRY_MAGIC = b"QCACHE01"
_HEADER_LENGTH_BYTES = 4
_MAX_HEADER_BYTES = 65536
_ENTRY_SUFFIX = ".bin"
_PUBLISH_ATTEMPTS = 40
_PUBLISH_RETRY_SECONDS = 0.005


class CacheKeyError(ValueError):
    """The supplied cache key is not a canonicalizable JSON-object key."""


def _validate_json_value(value: Any, active: set[int]) -> None:
    if value is None or isinstance(value, (bool, str, int)):
        return
    if isinstance(value, float):
        if not math.isfinite(value):
            raise CacheKeyError("cache key numbers must be finite")
        return
    if isinstance(value, list):
        identity = id(value)
        if identity in active:
            raise CacheKeyError("cache key must not contain cycles")
        active.add(identity)
        try:
            for item in value:
                _validate_json_value(item, active)
        finally:
            active.remove(identity)
        return
    if isinstance(value, dict):
        identity = id(value)
        if identity in active:
            raise CacheKeyError("cache key must not contain cycles")
        active.add(identity)
        try:
            for key, item in value.items():
                if not isinstance(key, str):
                    raise CacheKeyError("cache key object keys must be strings")
                _validate_json_value(item, active)
        finally:
            active.remove(identity)
        return
    raise CacheKeyError("cache key must contain only JSON-compatible values")


def canonical_key_bytes(key: dict[str, Any]) -> bytes:
    """Return deterministic compact UTF-8 JSON bytes for a cache key."""
    if not isinstance(key, dict):
        raise CacheKeyError("cache key must be a dict")
    _validate_json_value(key, set())
    try:
        text = json.dumps(
            key,
            ensure_ascii=False,
            sort_keys=True,
            separators=(",", ":"),
            allow_nan=False,
            check_circular=True,
        )
        return text.encode("utf-8")
    except (TypeError, ValueError, OverflowError, RecursionError, UnicodeEncodeError):
        raise CacheKeyError("cache key is not canonicalizable") from None


def key_digest(key: dict[str, Any]) -> str:
    """Return the safe lowercase SHA-256 digest for a cache key."""
    return hashlib.sha256(canonical_key_bytes(key)).hexdigest()


def _entry_header(key_hash: str, data: bytes) -> bytes:
    header = {
        "format": ENTRY_FORMAT,
        "keyHash": key_hash,
        "sha256": hashlib.sha256(data).hexdigest(),
        "size": len(data),
    }
    return json.dumps(
        header,
        ensure_ascii=True,
        sort_keys=True,
        separators=(",", ":"),
        allow_nan=False,
    ).encode("ascii")


def _encode_entry(key_hash: str, data: bytes) -> bytes:
    header = _entry_header(key_hash, data)
    if len(header) > _MAX_HEADER_BYTES:
        raise ValueError("cache entry header is too large")
    return (
        _ENTRY_MAGIC
        + struct.pack(">I", len(header))
        + header
        + data
    )


def _decode_entry(raw: bytes, key_hash: str) -> bytes | None:
    prefix_length = len(_ENTRY_MAGIC) + _HEADER_LENGTH_BYTES
    if len(raw) < prefix_length or raw[:len(_ENTRY_MAGIC)] != _ENTRY_MAGIC:
        return None
    header_length = struct.unpack(">I", raw[len(_ENTRY_MAGIC):prefix_length])[0]
    if header_length < 2 or header_length > _MAX_HEADER_BYTES:
        return None
    header_end = prefix_length + header_length
    if header_end > len(raw):
        return None
    try:
        header = json.loads(raw[prefix_length:header_end].decode("utf-8"))
    except (UnicodeDecodeError, ValueError, TypeError):
        return None
    if not isinstance(header, dict) or header.get("format") != ENTRY_FORMAT:
        return None
    if header.get("keyHash") != key_hash:
        return None
    size = header.get("size")
    digest = header.get("sha256")
    if type(size) is not int or size < 0 or not isinstance(digest, str):
        return None
    payload = raw[header_end:]
    if len(payload) != size:
        return None
    if hashlib.sha256(payload).hexdigest() != digest:
        return None
    return payload


class Cache:
    """A small process-safe, font-independent byte cache under an explicit root."""

    def __init__(self, root: str | os.PathLike[str]):
        if not isinstance(root, (str, os.PathLike)):
            raise TypeError("cache root must be a path")
        root_text = os.fspath(root)
        if not isinstance(root_text, str):
            raise TypeError("cache root must be a text path")
        if not root_text.strip():
            raise ValueError("cache root must not be empty")
        self.root = Path(root_text).expanduser().resolve()
        if self.root.exists() and not self.root.is_dir():
            raise NotADirectoryError("cache root exists but is not a directory")
        self.entries_dir = self.root / "entries"
        if self.entries_dir.exists() and not self.entries_dir.is_dir():
            raise NotADirectoryError("cache entries path exists but is not a directory")
        self._io_lock = threading.RLock()
        self._stats_lock = threading.Lock()
        self._stats = {
            "hits": 0,
            "misses": 0,
            "corrupt": 0,
            "writes": 0,
            "bytesRead": 0,
            "bytesWritten": 0,
        }

    @property
    def hits(self) -> int:
        return self._stat("hits")

    @property
    def misses(self) -> int:
        return self._stat("misses")

    @property
    def corrupt(self) -> int:
        return self._stat("corrupt")

    @property
    def writes(self) -> int:
        return self._stat("writes")

    def _stat(self, name: str) -> int:
        with self._stats_lock:
            return int(self._stats[name])

    def stats(self) -> dict[str, int]:
        """Return a snapshot of this instance's counters."""
        with self._stats_lock:
            return dict(self._stats)

    def _record(self, *, hits: int = 0, misses: int = 0, corrupt: int = 0,
                writes: int = 0, bytes_read: int = 0, bytes_written: int = 0) -> None:
        with self._stats_lock:
            self._stats["hits"] += hits
            self._stats["misses"] += misses
            self._stats["corrupt"] += corrupt
            self._stats["writes"] += writes
            self._stats["bytesRead"] += bytes_read
            self._stats["bytesWritten"] += bytes_written

    def key_digest(self, key: dict[str, Any]) -> str:
        """Return the safe file stem used for a normalized key."""
        return key_digest(key)

    def entry_path(self, key: dict[str, Any]) -> Path:
        """Return the deterministic path for a key without creating anything."""
        digest = self.key_digest(key)
        return self.entries_dir / digest[:2] / (digest + _ENTRY_SUFFIX)

    @staticmethod
    def _fsync_directory(directory: Path) -> None:
        """Best-effort directory fsync after atomic publish; ignore unsupported OSes."""
        try:
            flags = os.O_RDONLY
            if hasattr(os, "O_DIRECTORY"):
                flags |= os.O_DIRECTORY
            descriptor = os.open(directory, flags)
        except OSError:
            return
        try:
            os.fsync(descriptor)
        except OSError:
            pass
        finally:
            os.close(descriptor)

    def get(self, key: dict[str, Any]) -> bytes | None:
        """Return stored bytes, or ``None`` for absence/corruption.

        A corrupt existing file is left untouched and is counted in both
        ``misses`` and ``corrupt``. Invalid keys raise :class:`CacheKeyError`.
        """
        digest = self.key_digest(key)
        with self._io_lock:
            path = self.entries_dir / digest[:2] / (digest + _ENTRY_SUFFIX)
            try:
                raw = path.read_bytes()
            except FileNotFoundError:
                self._record(misses=1)
                return None
            except OSError:
                self._record(misses=1, corrupt=1)
                return None
            payload = _decode_entry(raw, digest)
            if payload is None:
                self._record(misses=1, corrupt=1)
                return None
            self._record(hits=1, bytes_read=len(payload))
            return payload

    def put(self, key: dict[str, Any], data: bytes | bytearray | memoryview) -> None:
        """Atomically store bytes for a canonical key.

        ``data`` may be any bytes-like object; it is converted to immutable
        ``bytes`` before writing. The method creates the cache directory tree on
        demand and returns ``None`` on success.
        """
        digest = self.key_digest(key)
        if not isinstance(data, (bytes, bytearray, memoryview)):
            raise TypeError("cache data must be bytes-like")
        payload = bytes(data)
        encoded = _encode_entry(digest, payload)
        destination = self.entries_dir / digest[:2] / (digest + _ENTRY_SUFFIX)
        with self._io_lock:
            destination.parent.mkdir(parents=True, exist_ok=True)
            temporary = destination.parent / (
                "." + digest + "." + str(os.getpid()) + "." + uuid.uuid4().hex + ".tmp"
            )
            try:
                with temporary.open("wb") as stream:
                    stream.write(encoded)
                    stream.flush()
                    os.fsync(stream.fileno())
                for attempt in range(_PUBLISH_ATTEMPTS):
                    try:
                        os.replace(temporary, destination)
                        break
                    except PermissionError:
                        if attempt + 1 >= _PUBLISH_ATTEMPTS:
                            raise
                        time.sleep(_PUBLISH_RETRY_SECONDS)
                self._fsync_directory(destination.parent)
            finally:
                try:
                    temporary.unlink(missing_ok=True)
                except OSError:
                    pass
            self._record(writes=1, bytes_written=len(payload))
