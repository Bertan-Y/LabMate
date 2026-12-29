"""Faz 0 altyapı modülleri (event_log, schema_version, briefing) için birim testleri."""

from __future__ import annotations

import copy
import itertools
import json
import os
import pytest

import core.briefing as briefing_mod
from core.briefing import (
    BriefingEngine,
    BriefingItem,
    aciliyet_puani,
    oncelik_hesapla,
)
import core.event_log as event_log_mod
from core.event_log import (
    EventLogStore,
    HLCTimestamp,
    hlc_compare,
    hlc_merge,
    hlc_now,
)
import core.schema_version as schema_mod
from core.schema_version import (
    CURRENT_SCHEMA_VERSION,
    migrate_project_data,
    register_migration,
)


# ---------------------------------------------------------------------------
# core/event_log.py testleri
# ---------------------------------------------------------------------------


def test_hlc_now_monotonluk_ve_saat_geri_gitme(monkeypatch: pytest.MonkeyPatch) -> None:
    """Fiziksel saat sabit kalsa veya geri gitse bile HLC kesinlikle artan kalır."""
    zamanlar = iter([1000, 1000, 900, 950, 1000, 1005])
    monkeypatch.setattr(event_log_mod, "_simdi_ms", lambda: next(zamanlar))

    t1 = hlc_now(None, "dugum-a")
    assert t1 == {"wall_ms": 1000, "counter": 0, "node_id": "dugum-a"}

    t2 = hlc_now(t1, "dugum-a")
    assert t2 == {"wall_ms": 1000, "counter": 1, "node_id": "dugum-a"}

    t3 = hlc_now(t2, "dugum-a")
    assert t3 == {"wall_ms": 1000, "counter": 2, "node_id": "dugum-a"}

    t4 = hlc_now(t3, "dugum-a")
    assert t4 == {"wall_ms": 1000, "counter": 3, "node_id": "dugum-a"}

    t5 = hlc_now(t4, "dugum-a")
    assert t5 == {"wall_ms": 1000, "counter": 4, "node_id": "dugum-a"}

    t6 = hlc_now(t5, "dugum-a")
    assert t6 == {"wall_ms": 1005, "counter": 0, "node_id": "dugum-a"}

    seri = [t1, t2, t3, t4, t5, t6]
    for onceki, sonraki in zip(seri, seri[1:]):
        assert hlc_compare(onceki, sonraki) == -1


def test_hlc_compare_determinizm_ve_siralama() -> None:
    """hlc_compare wall_ms -> counter -> node_id öncelik sırasıyla deterministik çalışır."""
    a = {"wall_ms": 100, "counter": 5, "node_id": "n2"}
    b = {"wall_ms": 200, "counter": 0, "node_id": "n1"}
    c = {"wall_ms": 200, "counter": 1, "node_id": "n0"}
    d = HLCTimestamp(wall_ms=200, counter=1, node_id="n1")
    d_esit = {"wall_ms": 200, "counter": 1, "node_id": "n1"}

    assert hlc_compare(a, b) == -1
    assert hlc_compare(b, a) == 1
    assert hlc_compare(b, c) == -1
    assert hlc_compare(c, d) == -1
    assert hlc_compare(d, d_esit) == 0


def test_hlc_merge_saat_geri_gitme_senaryolari(monkeypatch: pytest.MonkeyPatch) -> None:
    """hlc_merge yerel saat geri gittiğinde bile yerel ve uzak damgalardan ileri taşır."""
    monkeypatch.setattr(event_log_mod, "_simdi_ms", lambda: 500)

    # Uzak saat daha ileride (1200 > 1000 > 500)
    yerel = {"wall_ms": 1000, "counter": 4, "node_id": "n1"}
    uzak = {"wall_ms": 1200, "counter": 7, "node_id": "n2"}
    birlesik_uzak = hlc_merge(yerel, uzak, "n1")
    assert birlesik_uzak == {"wall_ms": 1200, "counter": 8, "node_id": "n1"}
    assert hlc_compare(yerel, birlesik_uzak) == -1
    assert hlc_compare(uzak, birlesik_uzak) == -1

    # Yerel saat daha ileride (1500 > 1200 > 500)
    yerel_ileri = {"wall_ms": 1500, "counter": 2, "node_id": "n1"}
    birlesik_yerel = hlc_merge(yerel_ileri, uzak, "n1")
    assert birlesik_yerel == {"wall_ms": 1500, "counter": 3, "node_id": "n1"}

    # İki wall_ms eşit ve fiziksel saatten büyük
    esit_uzak = {"wall_ms": 1500, "counter": 9, "node_id": "n2"}
    birlesik_esit = hlc_merge(yerel_ileri, esit_uzak, "n1")
    assert birlesik_esit == {"wall_ms": 1500, "counter": 10, "node_id": "n1"}

    # Fiziksel saat ikisinden de büyükse counter sıfırlanır
    monkeypatch.setattr(event_log_mod, "_simdi_ms", lambda: 2000)
    birlesik_yeni = hlc_merge(yerel_ileri, esit_uzak, "n1")
    assert birlesik_yeni == {"wall_ms": 2000, "counter": 0, "node_id": "n1"}


@pytest.mark.parametrize(
    "kotu_girdi",
    [
        "../gizli",
        "..",
        "/etc",
        "/etc/passwd",
        "alt/dizin",
        "alt\\dizin",
        "kullanici\x00",
        "",
        ".gizli",
        "a..b",
    ],
)
def test_event_log_store_path_traversal_reddi(tmp_path, kotu_girdi: str) -> None:
    """Path traversal ve güvensiz kimlikler ValueError ile reddedilmelidir."""
    kok = str(tmp_path)

    with pytest.raises(ValueError):
        EventLogStore.olay_ekle(kok, kotu_girdi, "uye1", "deney_eklendi", {"x": 1})

    with pytest.raises(ValueError):
        EventLogStore.olay_ekle(kok, "proje1", kotu_girdi, "deney_eklendi", {"x": 1})

    with pytest.raises(ValueError):
        EventLogStore.tum_olaylari_oku(kok, kotu_girdi)


def test_event_log_store_tip_ve_payload_dogrulama(tmp_path) -> None:
    """Boş tip ValueError, dict olmayan payload TypeError vermelidir."""
    kok = str(tmp_path)
    with pytest.raises(ValueError):
        EventLogStore.olay_ekle(kok, "proje1", "uye1", "   ", {"a": 1})
    with pytest.raises(TypeError):
        EventLogStore.olay_ekle(kok, "proje1", "uye1", "olay", ["liste"])  # type: ignore[arg-type]


def test_event_log_store_tekillestirme_ve_permutasyon_degismezligi(tmp_path) -> None:
    """Aynı olay kümesi farklı sırada yazılsa da tekilleştirilip aynı sırada okunur."""
    # Olmayan alt alan boş liste döner
    assert EventLogStore.tum_olaylari_oku(str(tmp_path), "olmayan_proje") == []

    ornek_olaylar = [
        {
            "event_id": "evt-001",
            "uid": "uye_a",
            "alt_alan": "lab1",
            "tip": "olusturuldu",
            "hlc": {"wall_ms": 1000, "counter": 0, "node_id": "uye_a"},
            "payload": {"ad": "Deney 1"},
        },
        {
            "event_id": "evt-002",
            "uid": "uye_b",
            "alt_alan": "lab1",
            "tip": "guncellendi",
            "hlc": {"wall_ms": 1000, "counter": 0, "node_id": "uye_b"},
            "payload": {"ad": "Deney 2"},
        },
        {
            "event_id": "evt-003",
            "uid": "uye_a",
            "alt_alan": "lab1",
            "tip": "tamamlandi",
            "hlc": {"wall_ms": 1005, "counter": 1, "node_id": "uye_a"},
            "payload": {"ad": "Deney 3"},
        },
    ]

    beklenen_id_sirasi = ["evt-001", "evt-002", "evt-003"]

    for idx, perm in enumerate(itertools.permutations(ornek_olaylar)):
        kok = tmp_path / f"perm_{idx}"
        olaylar_dir = kok / "lab1" / "olaylar"
        olaylar_dir.mkdir(parents=True, exist_ok=True)

        # Kullanıcı bazlı dosyalara yaz + kasıtlı yinelenen kayıt ve bozuk satır ekle
        uye_a_satirlar = []
        uye_b_satirlar = []
        for kayit in perm:
            satir = json.dumps(kayit)
            if kayit["uid"] == "uye_a":
                uye_a_satirlar.append(satir)
            else:
                uye_b_satirlar.append(satir)

        # evt-001 kopyasını uye_b dosyasına da ekleyerek çapraz dosya tekilleştirmeyi test et
        uye_b_satirlar.append(json.dumps(ornek_olaylar[0]))
        uye_a_satirlar.append("{bozuk-json")

        (olaylar_dir / "uye_a.jsonl").write_text("\n".join(uye_a_satirlar) + "\n", encoding="utf-8")
        (olaylar_dir / "uye_b.jsonl").write_text("\n".join(uye_b_satirlar) + "\n", encoding="utf-8")

        okunan = EventLogStore.tum_olaylari_oku(str(kok), "lab1")
        assert [o["event_id"] for o in okunan] == beklenen_id_sirasi


def test_event_log_store_olay_ekle_ve_oku_uc_uca(tmp_path) -> None:
    """olay_ekle ile yazılan olaylar tum_olaylari_oku ile eksiksiz geri okunur."""
    kok = str(tmp_path)
    k1 = EventLogStore.olay_ekle(kok, "proje_x", "bertan", "stok_eklendi", {"miktar": 5})
    k2 = EventLogStore.olay_ekle(kok, "proje_x", "bertan", "stok_azaldi", {"miktar": 2})

    assert k1["event_id"] != k2["event_id"]
    assert hlc_compare(k1["hlc"], k2["hlc"]) == -1

    okunan = EventLogStore.tum_olaylari_oku(kok, "proje_x")
    assert [o["event_id"] for o in okunan] == [k1["event_id"], k2["event_id"]]
    assert okunan[0]["payload"] == {"miktar": 5}


# ---------------------------------------------------------------------------
# core/schema_version.py testleri
# ---------------------------------------------------------------------------


def test_schema_migration_0_to_1_idempotent_ve_immutability() -> None:
    """Sürüm 0 -> 1 migrasyonu idempotent olmalı ve orijinal dict'i değiştirmemelidir."""
    orijinal = {
        "proje_adi": "Test",
        "deneyler": [{"id": "d1", "notlar": ["a"]}],
    }
    anlik_kopya = copy.deepcopy(orijinal)

    gecirilmis = migrate_project_data(orijinal)
    assert gecirilmis["schema_version"] == CURRENT_SCHEMA_VERSION == 1
    assert gecirilmis["proje_adi"] == "Test"
    assert orijinal == anlik_kopya
    assert "schema_version" not in orijinal

    # Idempotency kontrolü
    tekrar = migrate_project_data(gecirilmis)
    assert tekrar == gecirilmis
    assert tekrar is not gecirilmis


def test_schema_register_migration_ozel_zincir(monkeypatch: pytest.MonkeyPatch) -> None:
    """register_migration ile 0 -> 1 -> 2 özel migrasyon zinciri sırayla çalışmalıdır."""
    monkeypatch.setattr(schema_mod, "_MIGRATIONS", {})
    monkeypatch.setattr(schema_mod, "CURRENT_SCHEMA_VERSION", 2)

    def mig_0_to_1(d: dict) -> dict:
        d["adim_1"] = True
        return d

    def mig_1_to_2(d: dict) -> dict:
        d["adim_2"] = d.get("adim_1", False) and True
        d["etiketler"] = ["v2"]
        return d

    register_migration(0, mig_0_to_1)
    register_migration(1, mig_1_to_2)

    ham = {"schema_version": 0, "ad": "Proje"}
    sonuc = migrate_project_data(ham)

    assert sonuc["schema_version"] == 2
    assert sonuc["adim_1"] is True
    assert sonuc["adim_2"] is True
    assert sonuc["etiketler"] == ["v2"]
    assert ham == {"schema_version": 0, "ad": "Proje"}


def test_schema_gecersiz_girdiler(monkeypatch: pytest.MonkeyPatch) -> None:
    """Geçersiz sürüm veya veri tipleri uygun istisnaları fırlatmalıdır."""
    monkeypatch.setattr(schema_mod, "_MIGRATIONS", {})

    with pytest.raises(TypeError):
        migrate_project_data(["degil"])  # type: ignore[arg-type]

    with pytest.raises(ValueError):
        migrate_project_data({"schema_version": -1})

    with pytest.raises(ValueError):
        migrate_project_data({"schema_version": True})

    with pytest.raises(ValueError):
        register_migration(-1, lambda d: d)

    with pytest.raises(ValueError):
        register_migration(True, lambda d: d)  # type: ignore[arg-type]

    with pytest.raises(TypeError):
        register_migration(0, "callable_degil")  # type: ignore[arg-type]


# ---------------------------------------------------------------------------
# core/briefing.py testleri
# ---------------------------------------------------------------------------


def test_aciliyet_puani_sinir_degerleri() -> None:
    """aciliyet_puani tüm zaman eşiklerinde ve sınırlarında deterministik olmalıdır."""
    now = 10_000_000_000
    saat = briefing_mod._SAAT_MS
    gun = briefing_mod._GUN_MS

    assert aciliyet_puani(None, now) == pytest.approx(0.10)
    assert aciliyet_puani(now - 1, now) == pytest.approx(1.0)
    assert aciliyet_puani(now, now) == pytest.approx(1.0)
    assert aciliyet_puani(now + 24 * saat - 1, now) == pytest.approx(0.85)
    assert aciliyet_puani(now + 24 * saat, now) == pytest.approx(0.65)
    assert aciliyet_puani(now + 72 * saat - 1, now) == pytest.approx(0.65)
    assert aciliyet_puani(now + 72 * saat, now) == pytest.approx(0.40)
    assert aciliyet_puani(now + 7 * gun - 1, now) == pytest.approx(0.40)
    assert aciliyet_puani(now + 7 * gun, now) == pytest.approx(0.20)
    assert aciliyet_puani(now + 30 * gun - 1, now) == pytest.approx(0.20)
    assert aciliyet_puani(now + 30 * gun, now) == pytest.approx(0.10)
    assert aciliyet_puani(now + 60 * gun, now) == pytest.approx(0.10)


def test_oncelik_hesapla_sabitlenmis_oge_onceligi() -> None:
    """Sabitlenmiş öğe aynı ciddiyet/hedefte +0.5 bonus ile daha yüksek puan almalıdır."""
    now = 1_000_000
    normal = BriefingItem(
        id="n1",
        kaynak="stok",
        baslik="Normal",
        aciklama="Normal öğe",
        neden="Test",
        ciddiyet=0.6,
        hedef_zaman_ms=now + 1000,
        sabitlenmis=False,
    )
    sabit = BriefingItem(
        id="s1",
        kaynak="stok",
        baslik="Sabit",
        aciklama="Sabit öğe",
        neden="Test",
        ciddiyet=0.6,
        hedef_zaman_ms=now + 1000,
        sabitlenmis=True,
    )

    p_normal = oncelik_hesapla(normal, now)
    p_sabit = oncelik_hesapla(sabit, now)

    assert p_normal == pytest.approx(0.6 * 0.85)
    assert p_sabit == pytest.approx(0.6 * 0.85 + 0.5)
    assert p_sabit > p_normal


class _SahteProvider:
    def __init__(self, ogeler: list[BriefingItem]) -> None:
        self._ogeler = ogeler

    def items(self, now_ms: int | None = None) -> list[BriefingItem]:
        return list(self._ogeler)


def test_briefing_engine_collect_deterministik_siralama() -> None:
    """BriefingEngine.collect puana göre azalan, eşit puanda id'ye göre artan sıralar."""
    now = 5_000_000

    oge_b = BriefingItem(
        id="item-b",
        kaynak="takvim",
        baslik="B",
        aciklama="",
        neden="",
        ciddiyet=0.5,
        hedef_zaman_ms=now,
    )
    oge_a = BriefingItem(
        id="item-a",
        kaynak="takvim",
        baslik="A",
        aciklama="",
        neden="",
        ciddiyet=0.5,
        hedef_zaman_ms=now,
    )
    oge_yuksek = BriefingItem(
        id="item-z",
        kaynak="uyari",
        baslik="Z",
        aciklama="",
        neden="",
        ciddiyet=0.9,
        hedef_zaman_ms=now,
    )
    oge_dusuk = BriefingItem(
        id="item-0",
        kaynak="not",
        baslik="0",
        aciklama="",
        neden="",
        ciddiyet=0.2,
        hedef_zaman_ms=None,
    )

    motor1 = BriefingEngine()
    motor1.register(_SahteProvider([oge_b, oge_dusuk]))
    motor1.register(_SahteProvider([oge_a, oge_yuksek]))

    motor2 = BriefingEngine()
    motor2.register(_SahteProvider([oge_yuksek, oge_a]))
    motor2.register(_SahteProvider([oge_dusuk, oge_b]))

    sonuc1 = motor1.collect(now_ms=now)
    sonuc2 = motor2.collect(now_ms=now)

    assert [x["id"] for x in sonuc1] == ["item-z", "item-a", "item-b", "item-0"]
    assert sonuc1 == sonuc2
