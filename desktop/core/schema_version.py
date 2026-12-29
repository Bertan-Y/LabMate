"""Proje verisi şema sürümü yönetimi ve ileri yönlü migrasyon altyapısı."""

from __future__ import annotations

import copy
from typing import Any, Callable

CURRENT_SCHEMA_VERSION = 1

MigrationFn = Callable[[dict[str, Any]], dict[str, Any]]
_MIGRATIONS: dict[int, MigrationFn] = {}


def register_migration(from_ver: int, fn: MigrationFn) -> None:
    """Belirli bir şema sürümünden bir sonraki sürüme geçiş işlevini kaydeder."""
    if isinstance(from_ver, bool) or not isinstance(from_ver, int) or from_ver < 0:
        raise ValueError(f"Geçersiz kaynak şema sürümü: {from_ver!r}")
    if not callable(fn):
        raise TypeError("Migrasyon işlevi çağrılabilir (callable) olmalıdır.")
    _MIGRATIONS[from_ver] = fn


def _surum_coz(data: dict[str, Any]) -> int:
    """Proje verisinden geçerli şema sürümünü çözer."""
    ham = data.get("schema_version")
    if ham is None:
        return 0
    if isinstance(ham, bool) or not isinstance(ham, int) or ham < 0:
        raise ValueError(f"Geçersiz schema_version değeri: {ham!r}")
    return ham


def migrate_project_data(data: dict[str, Any]) -> dict[str, Any]:
    """Proje verisini mevcut şema sürümüne ileri yönlü ve idempotent geçirir."""
    if not isinstance(data, dict):
        raise TypeError("Proje verisi bir dict olmalıdır.")

    sonuc = copy.deepcopy(data)
    ver = _surum_coz(sonuc)

    if ver >= CURRENT_SCHEMA_VERSION:
        return sonuc

    while ver < CURRENT_SCHEMA_VERSION:
        fn = _MIGRATIONS.get(ver)
        if fn is not None:
            donen = fn(sonuc)
            if isinstance(donen, dict):
                sonuc = donen
        ver += 1
        sonuc["schema_version"] = ver

    return sonuc
