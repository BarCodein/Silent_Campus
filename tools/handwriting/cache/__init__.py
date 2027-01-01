"""QuietCampus handwriting component cache.

The public surface is intentionally small: callers import ``Cache`` from
``cache.store`` (or this package) and store opaque bytes under normalized JSON keys.
"""

from .store import Cache, CacheKeyError, canonical_key_bytes, key_digest

__all__ = ["Cache", "CacheKeyError", "canonical_key_bytes", "key_digest"]
