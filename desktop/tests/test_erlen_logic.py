# -*- coding: utf-8 -*-
"""Sıvı Besiyeri Erlen düzeneği (core.erlen_logic + WebBackend API) birim testleri."""
import copy
import json
import math
from pathlib import Path

import pytest

from core import envanter_store as es
from core.duzenek_helper import normalize_duzenekler
from core.html_loader import build_index_html
from core.erlen_logic import (
    HAZIR_SIVI_BESIYERLERI,
    POPULATION_FORMATS,
    besiyeri_ekle_veya_tamamla,
    hesapla_buyume_kinetigi,
    homojen_cekim_ve_tamamla,
    konik_doluluk_yuksekligi,
    normalize_erlen_dict,
    normalize_to_cfu_ml,
    populasyon_ekle_veya_guncelle,
    populasyon_sil,
    sonraki_erlen_kodu,
    toplam_hacim_ml,
    yeni_erlen_dict,
)


# ═══════════════════════════════════════════════════════════════════════════
# 1. Sabitler, oluşturma, normalizasyon ve round-trip koruması
# ═══════════════════════════════════════════════════════════════════════════
def test_sabitler_ve_hazir_besiyerleri():
    isimler = [m["name"] for m in HAZIR_SIVI_BESIYERLERI]
    assert len(HAZIR_SIVI_BESIYERLERI) == 9
    assert "LB Broth" in isimler
    assert "M9 Minimal" in isimler
    assert "YPD Broth" in isimler
    assert POPULATION_FORMATS == (
        "OD600",
        "CFU_ML",
        "CELLS_ML",
        "LOG10_CFU",
        "MCFARLAND",
        "DCW_GL",
    )


def test_yeni_erlen_dict_android_sema_paritesi():
    e = yeni_erlen_dict(
        code="E1",
        label="E. coli DH5a",
        capacity_ml=250.0,
        initial_volume_ml=100.0,
        media_name="LB Broth",
        color_hex="#EAB308",
        inventory_id="inv_lb_01",
        temperature_c=37.0,
        shaking_rpm=200,
        organism_name="Escherichia coli",
        sample_id="smp_01",
    )
    beklenen_alanlar = {
        "id",
        "code",
        "label",
        "capacity_ml",
        "target_working_volume_ml",
        "temperature_c",
        "shaking_rpm",
        "organism_name",
        "sample_id",
        "status",
        "od_to_cfu_factor",
        "incubation_start_millis",
        "components",
        "media_history",
        "population_history",
        "notes",
    }
    assert beklenen_alanlar.issubset(set(e.keys()))
    assert e["code"] == "E1"
    assert e["capacity_ml"] == 250.0
    assert toplam_hacim_ml(e) == 100.0
    assert len(e["components"]) == 1
    assert e["components"][0]["media_name"] == "LB Broth"
    assert e["components"][0]["inventory_id"] == "inv_lb_01"
    assert e["components"][0]["category"] == "INVENTORY"
    assert len(e["media_history"]) == 1
    assert e["media_history"][0]["event_type"] == "INITIAL_FILL"
    assert e["media_history"][0]["delta_add_ml"] == 100.0
    assert len(e["media_history"][0]["composition_snapshot"]) == 1
    assert e["media_history"][0]["composition_snapshot"][0]["percent"] == 100.0


def test_normalize_erlen_dict_round_trip_korur():
    raw = {
        "id": "erlen-x",
        "code": "E7",
        "custom_mobile_field": {"foo": "bar"},
        "components": [{"name": "LB Broth", "volume_ml": 50, "extra_c": 42}],
    }
    orijinal = copy.deepcopy(raw)
    norm = normalize_erlen_dict(raw)

    assert raw == orijinal
    assert norm["id"] == "erlen-x"
    assert norm["code"] == "E7"
    assert norm["capacity_ml"] == 250.0
    assert norm["custom_mobile_field"] == {"foo": "bar"}
    assert norm["components"][0]["extra_c"] == 42


def test_sonraki_erlen_kodu():
    assert sonraki_erlen_kodu([]) == "E1"
    assert sonraki_erlen_kodu([{"code": "E1"}, {"code": "E3"}]) == "E4"


# ═══════════════════════════════════════════════════════════════════════════
# 2. Kesik koni geometrisi ve sıvı işlemleri
# ═══════════════════════════════════════════════════════════════════════════
def test_konik_doluluk_yuksekligi_kesik_koni_matematigi():
    assert konik_doluluk_yuksekligi(0.0) == 0.0
    assert konik_doluluk_yuksekligi(1.0) == 1.0
    # Yarım hacim kesik konide %50 yükseklikten azdır (taban geniş)
    h_half = konik_doluluk_yuksekligi(0.5, r_bottom=1.0, r_top=0.28)
    assert 0.25 < h_half < 0.35
    # Ters doğrulama: V(h) / V(1) == 0.5
    r0, r1 = 1.0, 0.28
    rh = r0 - (r0 - r1) * h_half
    v_check = (r0**3 - rh**3) / (r0**3 - r1**3)
    assert math.isclose(v_check, 0.5, rel_tol=1e-6)
    # Silindirde (r_bottom == r_top) doğrusal
    assert math.isclose(konik_doluluk_yuksekligi(0.4, 1.0, 1.0), 0.4, rel_tol=1e-6)


def test_homojen_cekim_orani_korur_ve_otomatik_tamamlar():
    e = yeni_erlen_dict(
        code="E1",
        capacity_ml=250.0,
        initial_volume_ml=80.0,
        media_name="LB Broth",
        color_hex="#EAB308",
    )
    e, _ = besiyeri_ekle_veya_tamamla(
        e,
        media_name="Glukoz %20",
        color_hex="#34D399",
        amount_or_target_ml=20.0,
        is_top_up=False,
    )
    assert toplam_hacim_ml(e) == 100.0  # %80 LB, %20 Glukoz

    # Başlangıç popülasyon kaydı ekle (OD600 = 1.0 -> 8e8 CFU/mL)
    e, _ = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=1.0, elapsed_hours=2.0)

    # 20 mL homojen çekim + M9 Minimal ile otomatik tamamlama
    e_sonra, ev = homojen_cekim_ve_tamamla(
        e,
        withdraw_ml=20.0,
        purpose="OD ölçümü + besleme",
        auto_replenish=True,
        media_name="M9 Minimal",
        color_hex="#38BDF8",
        inventory_id="inv_m9",
        add_estimated_pop=True,
        elapsed_hours=2.5,
    )

    assert toplam_hacim_ml(e_sonra) == 100.0
    comps = {c["media_name"]: c["volume_ml"] for c in e_sonra["components"]}
    assert math.isclose(comps["LB Broth"], 64.0, rel_tol=1e-5)
    assert math.isclose(comps["Glukoz %20"], 16.0, rel_tol=1e-5)
    assert math.isclose(comps["M9 Minimal"], 20.0, rel_tol=1e-5)
    assert math.isclose(ev["dilution_ratio"], 0.8, rel_tol=1e-5)
    assert ev["event_type"] == "AUTO_REPLENISH"
    assert ev["delta_withdraw_ml"] == 20.0
    assert ev["delta_add_ml"] == 20.0
    assert ev["added_media_name"] == "M9 Minimal"
    assert len(ev["composition_snapshot"]) == 3

    # Tahmini popülasyon kaydı 1.0 * 0.8 = 0.8 OD600 (6.4e8 CFU/mL)
    assert len(e_sonra["population_history"]) == 2
    est = e_sonra["population_history"][-1]
    assert est["is_estimated"] is True
    assert est["linked_media_event_id"] == ev["id"]
    assert math.isclose(est["raw_value"], 0.8, rel_tol=1e-5)
    assert math.isclose(est["normalized_cfu_ml"], 6.4e8, rel_tol=1e-5)


def test_besiyeri_hedef_hacme_tamamlama_ve_kapasite_asimi():
    e = yeni_erlen_dict(code="E1", capacity_ml=100.0, initial_volume_ml=60.0, media_name="LB Broth")
    e2, ev = besiyeri_ekle_veya_tamamla(
        e,
        media_name="PBS Tampon (pH 7.4)",
        amount_or_target_ml=90.0,
        is_top_up=True,
    )
    assert toplam_hacim_ml(e2) == 90.0
    assert ev["delta_add_ml"] == 30.0
    assert ev["event_type"] == "TOP_UP"
    assert math.isclose(ev["dilution_ratio"], 60.0 / 90.0, rel_tol=1e-5)

    with pytest.raises(ValueError, match="Kapasite aşımı"):
        besiyeri_ekle_veya_tamamla(e2, media_name="LB Broth", amount_or_target_ml=20.0, is_top_up=False)


# ═══════════════════════════════════════════════════════════════════════════
# 3. Popülasyon formatları ve büyüme kinetiği
# ═══════════════════════════════════════════════════════════════════════════
def test_normalize_to_cfu_ml_tum_formatlar():
    assert math.isclose(normalize_to_cfu_ml("OD600", 0.5, od_to_cfu=8e8), 4e8)
    assert math.isclose(normalize_to_cfu_ml("CFU_ML", 0.0, mantissa=2.5, exponent=7), 2.5e7)
    assert math.isclose(normalize_to_cfu_ml("CELLS_ML", 1.2e6), 1.2e6)
    assert math.isclose(normalize_to_cfu_ml("LOG10_CFU", 8.0), 1e8)
    assert math.isclose(normalize_to_cfu_ml("MCFARLAND", 0.5), 1.5e8)
    assert math.isclose(normalize_to_cfu_ml("DCW_GL", 1.0, od_to_cfu=8e8), 2.4e9)


def test_populasyon_guncelle_sil_ve_buyume_kinetigi():
    e = yeni_erlen_dict(code="E1", capacity_ml=250.0, initial_volume_ml=100.0, media_name="LB Broth")
    e, r1 = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=0.2, elapsed_hours=0.0)
    e, r2 = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=0.4, elapsed_hours=0.5)

    # 30 dakikada 2 katına çıktı -> td = 30.0 dk, mu = 2 * ln(2)
    kin = hesapla_buyume_kinetigi(e)
    assert math.isclose(kin["doubling_time_min"], 30.0, rel_tol=1e-4)
    assert math.isclose(kin["mu_per_hour"], math.log(2.0) / 0.5, rel_tol=1e-4)
    assert math.isclose(kin["latest_od600"], 0.4, rel_tol=1e-5)
    assert math.isclose(kin["total_cells"], 0.4 * 8e8 * 100.0, rel_tol=1e-5)

    # record_id ile güncelleme
    assert r2["is_edited"] is False
    e, r2_upd = populasyon_ekle_veya_guncelle(e, record_id=r2["id"], fmt="OD600", raw_value=0.8, elapsed_hours=1.0)
    assert len(e["population_history"]) == 2
    assert r2_upd["raw_value"] == 0.8
    assert r2_upd["is_edited"] is True

    # Silme
    e, silindi = populasyon_sil(e, r1["id"])
    assert silindi is True
    assert len(e["population_history"]) == 1


# ═══════════════════════════════════════════════════════════════════════════
# 4. duzenek_helper erlens / erlen_setup açma & WebBackend API entegrasyonu
# ═══════════════════════════════════════════════════════════════════════════
def test_duzenek_helper_erlen_setup_acma_ve_dedup():
    deney = {
        "id": "d_erl",
        "duzenekler": {"erlenler": [{"id": "e1", "code": "E1", "label": "Yerel E1"}]},
        "setup_ids": ["f_erl"],
    }
    dosyalar = [
        {
            "id": "f_erl",
            "ad": "Mobil Erlen",
            "experiment_setup": {
                "setup_type": "ERLEN",
                "erlen_setup": {
                    "erlens": [
                        {"id": "e1", "code": "E1", "label": "Kopya E1"},
                        {"id": "e2", "code": "E2", "label": "Mobil E2"},
                    ]
                },
            },
        }
    ]
    sonuc = normalize_duzenekler(deney, dosyalar)
    assert [x["id"] for x in sonuc["erlenler"]] == ["e1", "e2"]
    assert sonuc["erlenler"][0]["label"] == "Yerel E1"
    assert sonuc["erlenler"][1]["label"] == "Mobil E2"


def test_web_backend_erlen_tam_akis(app_module, mock_main_window, monkeypatch):
    backend = app_module.WebBackend(mock_main_window)
    p = mock_main_window.projeler["proj_123"]
    p["deneyler"] = [{"id": "exp_erlen", "ad": "Sıvı Kültür Deneyi", "durum": "RUNNING"}]

    # Görünür envanter stub'ı
    monkeypatch.setattr(
        backend,
        "_gorunur_envanterler",
        lambda pid, *a, **kw: [
            {"eid": "env_lb_1", "ad": "LB Broth (Stok #4)", "miktar": 500, "birim": "mL", "kapsam": "lab"}
        ],
    )

    # 1. Envanter seçenekleri
    sec = json.loads(backend.erlen_envanter_secenekleri("proj_123"))
    assert sec["ok"] is True
    assert len(sec["hazir_besiyerleri"]) == 9
    assert sec["envanter"][0]["eid"] == "env_lb_1"

    # 2. Erlen ekle (envanterden otomatik ad çözümleme ile)
    ekle = json.loads(
        backend.erlen_ekle(
            "proj_123",
            "exp_erlen",
            json.dumps(
                {
                    "label": "Ana Kültür",
                    "capacity_ml": 250,
                    "initial_volume_ml": 100,
                    "inventory_id": "env_lb_1",
                    "temperature_c": 37,
                    "shaking_rpm": 200,
                }
            ),
        )
    )
    assert ekle["ok"] is True
    erlen_id = ekle["erlen"]["id"]
    assert ekle["erlen"]["code"] == "E1"
    assert ekle["erlen"]["components"][0]["media_name"] == "LB Broth (Stok #4)"

    # 3. Erlen güncelle
    gunc = json.loads(
        backend.erlen_guncelle(
            "proj_123",
            "exp_erlen",
            erlen_id,
            json.dumps({"shaking_rpm": 220, "status": "INCUBATING", "notes": "Log faz"}),
        )
    )
    assert gunc["ok"] is True
    assert gunc["erlen"]["shaking_rpm"] == 220
    assert gunc["erlen"]["status"] == "INCUBATING"
    assert gunc["erlen"]["incubation_start_millis"] is not None

    # 4. Popülasyon kaydet (ekle + güncelle)
    pop1 = json.loads(
        backend.erlen_populasyon_kaydet(
            "proj_123",
            "exp_erlen",
            erlen_id,
            json.dumps({"fmt": "OD600", "raw_value": 0.5, "elapsed_hours": 1.0}),
        )
    )
    assert pop1["ok"] is True
    rec_id = pop1["record"]["id"]

    pop1_upd = json.loads(
        backend.erlen_populasyon_kaydet(
            "proj_123",
            "exp_erlen",
            erlen_id,
            json.dumps({"record_id": rec_id, "fmt": "OD600", "raw_value": 0.6, "elapsed_hours": 1.0}),
        )
    )
    assert pop1_upd["ok"] is True
    assert len(pop1_upd["erlen"]["population_history"]) == 1
    assert pop1_upd["erlen"]["population_history"][0]["raw_value"] == 0.6

    # 5. Homojen çekim + özel besiyeri ile tamamlama
    cekim = json.loads(
        backend.erlen_cekim_ve_tamamla(
            "proj_123",
            "exp_erlen",
            erlen_id,
            json.dumps(
                {
                    "withdraw_ml": 25,
                    "purpose": "Örnekleme",
                    "auto_replenish": True,
                    "media_name": "Özel Tampon X",
                    "color_hex": "#A855F7",
                    "add_estimated_pop": True,
                    "elapsed_hours": 1.5,
                }
            ),
        )
    )
    assert cekim["ok"] is True
    assert cekim["toplam_hacim_ml"] == 100.0
    assert math.isclose(cekim["event"]["dilution_ratio"], 0.75, rel_tol=1e-5)
    assert len(cekim["erlen"]["population_history"]) == 2

    # 6. Manuel besiyeri ekleme / top-up
    ek_med = json.loads(
        backend.erlen_besiyeri_ekle(
            "proj_123",
            "exp_erlen",
            erlen_id,
            json.dumps({"media_name": "Glukoz %20", "amount_or_target_ml": 125, "is_top_up": True}),
        )
    )
    assert ek_med["ok"] is True
    assert ek_med["toplam_hacim_ml"] == 125.0
    assert ek_med["event"]["delta_add_ml"] == 25.0

    # 7. Popülasyon sil
    psil = json.loads(backend.erlen_populasyon_sil("proj_123", "exp_erlen", erlen_id, rec_id))
    assert psil["ok"] is True
    assert len(psil["erlen"]["population_history"]) == 1

    # 8. Erlen sil
    esil = json.loads(backend.erlen_sil("proj_123", "exp_erlen", erlen_id))
    assert esil["ok"] is True
    assert esil["deleted_id"] == erlen_id
    assert esil["erlenler"] == []


# ═══════════════════════════════════════════════════════════════════════════
# 5. Genişletilmiş uç durum testleri ve UI/HTML bütünlük doğrulaması
# ═══════════════════════════════════════════════════════════════════════════
def test_homojen_cekim_yuzde_tam_korunma_ve_eser_bilesen_davranisi():
    """Saf homojen çekimde bileşen yüzdeleri korunur; sıfıra yakın eser bileşen eşik altında temizlenir."""
    e = yeni_erlen_dict(code="E1", capacity_ml=250.0, initial_volume_ml=50.0, media_name="LB Broth")
    e, _ = besiyeri_ekle_veya_tamamla(e, media_name="M9 Minimal", amount_or_target_ml=30.0, is_top_up=False)
    e, _ = besiyeri_ekle_veya_tamamla(e, media_name="Glukoz %20", amount_or_target_ml=20.0, is_top_up=False)
    e, _ = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=0.75, elapsed_hours=1.0)
    assert toplam_hacim_ml(e) == 100.0

    # Saf homojen çekim (auto_replenish=False): oran %50 / %30 / %20 birebir korunmalı
    e_cekim, ev = homojen_cekim_ve_tamamla(
        e,
        withdraw_ml=40.0,
        purpose="Numune alma",
        auto_replenish=False,
        add_estimated_pop=True,
        elapsed_hours=1.5,
    )
    assert toplam_hacim_ml(e_cekim) == 60.0
    assert ev["event_type"] == "WITHDRAW"
    assert ev["delta_withdraw_ml"] == 40.0
    assert ev["delta_add_ml"] == 0.0
    assert math.isclose(ev["dilution_ratio"], 1.0, rel_tol=1e-6)
    # Seyrelme olmadığı için tahmini popülasyon kaydı eklenmemeli
    assert len(e_cekim["population_history"]) == 1

    snap_map = {s["media_name"]: s for s in ev["composition_snapshot"]}
    assert math.isclose(snap_map["LB Broth"]["volume_ml"], 30.0, rel_tol=1e-6)
    assert math.isclose(snap_map["M9 Minimal"]["volume_ml"], 18.0, rel_tol=1e-6)
    assert math.isclose(snap_map["Glukoz %20"]["volume_ml"], 12.0, rel_tol=1e-6)
    assert snap_map["LB Broth"]["percent"] == 50.0
    assert snap_map["M9 Minimal"]["percent"] == 30.0
    assert snap_map["Glukoz %20"]["percent"] == 20.0

    # Sıfıra yakın eser bileşen davranışı:
    # 0.01 mL (korunacak eser) + 0.0005 mL (agresif çekimde _EPS=1e-6 altına düşecek eser)
    e_eser = yeni_erlen_dict(code="E2", capacity_ml=250.0, initial_volume_ml=100.0, media_name="LB Broth")
    e_eser, _ = besiyeri_ekle_veya_tamamla(
        e_eser, media_name="İz Element", color_hex="#14B8A6", amount_or_target_ml=0.01, is_top_up=False
    )
    e_eser, _ = besiyeri_ekle_veya_tamamla(
        e_eser, media_name="Eser Vitamin", color_hex="#F43F5E", amount_or_target_ml=0.0005, is_top_up=False
    )

    # %50 çekimde her iki eser bileşen de _EPS (1e-6) üstünde kalır ve korunur
    e_yari, _ = homojen_cekim_ve_tamamla(e_eser, withdraw_ml=toplam_hacim_ml(e_eser) * 0.5, auto_replenish=False)
    adlar_yari = {c["media_name"]: c["volume_ml"] for c in e_yari["components"]}
    assert "İz Element" in adlar_yari and math.isclose(adlar_yari["İz Element"], 0.005, rel_tol=1e-3)
    assert "Eser Vitamin" in adlar_yari and adlar_yari["Eser Vitamin"] > 0.0

    # Agresif çekim (r ≈ 0.001): Eser Vitamin (0.00025 * 0.001 = 2.5e-7 <= 1e-6) temizlenir,
    # İz Element (0.005 * 0.001 = 5e-6 > 1e-6) eşik üstünde kalır
    mevcut_v = toplam_hacim_ml(e_yari)
    e_az, ev_az = homojen_cekim_ve_tamamla(e_yari, withdraw_ml=mevcut_v * 0.999, auto_replenish=False)
    kalan_adlar = {c["media_name"] for c in e_az["components"]}
    assert "LB Broth" in kalan_adlar
    assert "Eser Vitamin" not in kalan_adlar
    assert all(c["volume_ml"] >= 0.0 for c in e_az["components"])
    assert all(s["media_name"] != "Eser Vitamin" for s in ev_az["composition_snapshot"])

    # Tam boşaltma -> bileşenler ve snapshot tamamen sıfırlanır
    e_bos, ev_bos = homojen_cekim_ve_tamamla(e_az, withdraw_ml=toplam_hacim_ml(e_az), auto_replenish=False)
    assert toplam_hacim_ml(e_bos) == 0.0
    assert e_bos["components"] == []
    assert ev_bos["composition_snapshot"] == []

    # Boş erlenden çekim ve mevcut hacimden fazla çekim reddedilir
    with pytest.raises(ValueError, match="boş"):
        homojen_cekim_ve_tamamla(e_bos, withdraw_ml=5.0)
    with pytest.raises(ValueError, match="aşamaz"):
        homojen_cekim_ve_tamamla(e_cekim, withdraw_ml=70.0)


def test_otomatik_tamamlama_uc_kaynak_hazir_ozel_envanter():
    """Otomatik tamamlama: (a) hazır besiyeri, (b) özel düz metin (CUSTOM), (c) envanter (INVENTORY)."""
    e = yeni_erlen_dict(code="E1", capacity_ml=250.0, initial_volume_ml=100.0, media_name="LB Broth")

    # (a) Hazır besiyeri (BASE_MEDIA + SUPPLEMENT)
    e_a, ev_a = homojen_cekim_ve_tamamla(
        e,
        withdraw_ml=20.0,
        purpose="Hazır besiyeri tamamlama",
        auto_replenish=True,
        media_name="Terrific Broth (TB)",
        color_hex="",
        inventory_id=None,
    )
    assert toplam_hacim_ml(e_a) == 100.0
    assert ev_a["event_type"] == "AUTO_REPLENISH"
    assert ev_a["added_media_name"] == "Terrific Broth (TB)"
    assert ev_a["added_inventory_id"] is None
    tb_comp = next(c for c in e_a["components"] if c["media_name"] == "Terrific Broth (TB)")
    assert tb_comp["category"] == "BASE_MEDIA"
    assert tb_comp["color_hex"] == "#D97706"
    assert tb_comp["inventory_id"] is None
    assert math.isclose(tb_comp["volume_ml"], 20.0, rel_tol=1e-5)

    e_sup, _ = homojen_cekim_ve_tamamla(
        e_a,
        withdraw_ml=10.0,
        auto_replenish=True,
        media_name="Glukoz %20",
        color_hex="",
        inventory_id=None,
    )
    glk_comp = next(c for c in e_sup["components"] if c["media_name"] == "Glukoz %20")
    assert glk_comp["category"] == "SUPPLEMENT"
    assert glk_comp["inventory_id"] is None

    # (b) Özel düz metin besiyeri (CUSTOM)
    e_b, ev_b = homojen_cekim_ve_tamamla(
        e_sup,
        withdraw_ml=15.0,
        purpose="Özel karışım",
        auto_replenish=True,
        media_name="Özel IPTG Tamponu",
        color_hex="#ec4899",
        inventory_id=None,
    )
    assert toplam_hacim_ml(e_b) == 100.0
    assert ev_b["added_media_name"] == "Özel IPTG Tamponu"
    assert ev_b["added_inventory_id"] is None
    custom_comp = next(c for c in e_b["components"] if c["media_name"] == "Özel IPTG Tamponu")
    assert custom_comp["category"] == "CUSTOM"
    assert custom_comp["color_hex"] == "#EC4899"
    assert custom_comp["inventory_id"] is None
    assert math.isclose(custom_comp["volume_ml"], 15.0, rel_tol=1e-5)

    # (c) Envanter bağlantılı besiyeri (inventory_id dolu, INVENTORY kategorisi)
    e_c1, ev_c1 = homojen_cekim_ve_tamamla(
        e_b,
        withdraw_ml=25.0,
        purpose="Envanter stok tamamlama",
        auto_replenish=True,
        media_name="LB Broth Lot#42",
        color_hex="#10b981",
        inventory_id="inv_lot_42",
    )
    assert toplam_hacim_ml(e_c1) == 100.0
    assert ev_c1["added_media_name"] == "LB Broth Lot#42"
    assert ev_c1["added_inventory_id"] == "inv_lot_42"
    inv_comp = next(c for c in e_c1["components"] if c["inventory_id"] == "inv_lot_42")
    assert inv_comp["category"] == "INVENTORY"
    assert inv_comp["color_hex"] == "#10B981"
    assert math.isclose(inv_comp["volume_ml"], 25.0, rel_tol=1e-5)

    # Aynı inventory_id ile ikinci tamamlamada yeni satır yerine birleştirme yapılır
    e_c2, _ = homojen_cekim_ve_tamamla(
        e_c1,
        withdraw_ml=20.0,
        auto_replenish=True,
        media_name="LB Broth Lot#42",
        inventory_id="inv_lot_42",
    )
    inv_matches = [c for c in e_c2["components"] if c["inventory_id"] == "inv_lot_42"]
    assert len(inv_matches) == 1
    # 25 * 0.8 + 20 = 40.0 mL
    assert math.isclose(inv_matches[0]["volume_ml"], 40.0, rel_tol=1e-4)

    # media_name boş bırakıldığında baskın bileşenle (40.0 mL LB Broth Lot#42 > 36.72 mL LB Broth) tamamlanır
    e_dom, ev_dom = homojen_cekim_ve_tamamla(
        e_c2,
        withdraw_ml=10.0,
        auto_replenish=True,
        media_name="",
    )
    assert ev_dom["added_media_name"] == "LB Broth Lot#42"
    assert ev_dom["added_inventory_id"] == "inv_lot_42"
    assert toplam_hacim_ml(e_dom) == 100.0


def test_hedef_hacme_tamamlama_farkli_besiyeri_ve_kapasite_tasma_reddi():
    """Başka bir besiyeriyle is_top_up=True hedef hacme tamamlama, seyrelme ve kapasite taşma reddi."""
    e = yeni_erlen_dict(code="E1", capacity_ml=100.0, initial_volume_ml=60.0, media_name="LB Broth")
    e, _ = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=0.9, elapsed_hours=2.0)

    e_top, ev = besiyeri_ekle_veya_tamamla(
        e,
        media_name="M9 Minimal",
        amount_or_target_ml=90.0,
        is_top_up=True,
        add_estimated_pop=True,
        elapsed_hours=2.5,
    )
    assert toplam_hacim_ml(e_top) == 90.0
    assert ev["event_type"] == "TOP_UP"
    assert ev["delta_add_ml"] == 30.0
    assert ev["added_media_name"] == "M9 Minimal"
    assert math.isclose(ev["dilution_ratio"], 60.0 / 90.0, rel_tol=1e-5)

    snap = {s["media_name"]: s["percent"] for s in ev["composition_snapshot"]}
    assert math.isclose(snap["LB Broth"], 66.67, abs_tol=0.02)
    assert math.isclose(snap["M9 Minimal"], 33.33, abs_tol=0.02)

    # Tahmini popülasyon 0.9 * (60/90) = 0.6 OD600
    est = e_top["population_history"][-1]
    assert est["is_estimated"] is True
    assert est["linked_media_event_id"] == ev["id"]
    assert math.isclose(est["raw_value"], 0.6, rel_tol=1e-5)

    # is_top_up=True ile kapasite taşma reddi (120 > 100)
    with pytest.raises(ValueError, match="Kapasite aşımı"):
        besiyeri_ekle_veya_tamamla(e_top, media_name="PBS Tampon (pH 7.4)", amount_or_target_ml=120.0, is_top_up=True)

    # is_top_up=False ile kapasite taşma reddi (90 + 15 > 100)
    with pytest.raises(ValueError, match="Kapasite aşımı"):
        besiyeri_ekle_veya_tamamla(e_top, media_name="PBS Tampon (pH 7.4)", amount_or_target_ml=15.0, is_top_up=False)

    # Hedef hacim mevcut hacimden küçük/eşit olamaz
    with pytest.raises(ValueError, match="mevcut hacimden"):
        besiyeri_ekle_veya_tamamla(e_top, media_name="M9 Minimal", amount_or_target_ml=90.0, is_top_up=True)
    with pytest.raises(ValueError, match="mevcut hacimden"):
        besiyeri_ekle_veya_tamamla(e_top, media_name="M9 Minimal", amount_or_target_ml=80.0, is_top_up=True)

    # Yeni erlende başlangıç hacmi kapasiteyi aşamaz
    with pytest.raises(ValueError, match="aşamaz"):
        yeni_erlen_dict(code="E9", capacity_ml=100.0, initial_volume_ml=110.0, media_name="LB Broth")


def test_coklu_format_populasyon_duzenleme_silme_ve_kinetik():
    """6 popülasyon formatı, is_edited=True ile geçmiş kaydı güncelleme, silme ve µ / t_d kinetiği."""
    e = yeni_erlen_dict(code="E1", capacity_ml=250.0, initial_volume_ml=100.0, media_name="LB Broth")

    # 6 formatın tamamıyla kayıt ekleme
    senaryolar = [
        ("OD600", 0.1, None, None, 0.0, 8.0e7),
        ("CFU_ML", 0.0, 1.6, 8, 1.0, 1.6e8),
        ("CELLS_ML", 0.0, 3.2, 8, 2.0, 3.2e8),
        ("LOG10_CFU", 8.80618, None, None, 3.0, 10.0 ** 8.80618),
        ("MCFARLAND", 2.0, None, None, 4.0, 6.0e8),
        ("DCW_GL", 0.5, None, None, 5.0, 1.2e9),
    ]
    kayitlar = []
    for fmt, raw_v, mant, exp, saat, beklenen_cfu in senaryolar:
        e, rec = populasyon_ekle_veya_guncelle(
            e,
            fmt=fmt,
            raw_value=raw_v,
            mantissa=mant,
            exponent=exp,
            elapsed_hours=saat,
            note=f"{fmt} ölçümü",
        )
        assert rec["format"] == fmt
        assert rec["is_edited"] is False
        assert rec["is_estimated"] is False
        assert math.isclose(rec["normalized_cfu_ml"], beklenen_cfu, rel_tol=1e-4)
        kayitlar.append(rec)

    assert len(e["population_history"]) == 6
    assert math.isclose(kayitlar[1]["raw_value"], 1.6e8, rel_tol=1e-5)
    assert math.isclose(kayitlar[2]["raw_value"], 3.2e8, rel_tol=1e-5)

    # Son 2 gerçek ölçüm (t=4h: 6e8 -> t=5h: 1.2e9): 1 saatte 2x -> mu = ln(2), td = 60 dk
    kin = hesapla_buyume_kinetigi(e)
    assert math.isclose(kin["mu_per_hour"], math.log(2.0), rel_tol=1e-3)
    assert math.isclose(kin["doubling_time_min"], 60.0, rel_tol=1e-2)

    # Geçmiş kaydı güncelleme (is_edited=True) — t=5h kaydını 2.4e9 CFU/mL (DCW=1.0 g/L) yap
    hedef_id = kayitlar[-1]["id"]
    e, guncel_rec = populasyon_ekle_veya_guncelle(
        e,
        record_id=hedef_id,
        fmt="DCW_GL",
        raw_value=1.0,
        elapsed_hours=5.0,
        note="Tekrar kalibre edildi",
    )
    assert len(e["population_history"]) == 6
    assert guncel_rec["is_edited"] is True
    assert guncel_rec["note"] == "Tekrar kalibre edildi"
    assert math.isclose(guncel_rec["normalized_cfu_ml"], 2.4e9, rel_tol=1e-5)

    # Güncellenmiş kinetik: t=4h (6e8) -> t=5h (2.4e9), 1 saatte 4x -> mu = ln(4), td = 30 dk
    kin_upd = hesapla_buyume_kinetigi(e)
    assert math.isclose(kin_upd["mu_per_hour"], math.log(4.0), rel_tol=1e-3)
    assert math.isclose(kin_upd["doubling_time_min"], 30.0, rel_tol=1e-2)

    # Araya tahmini (is_estimated=True) kayıt eklense de kinetik gerçek ölçümlerden hesaplanmalı
    e, est_rec = populasyon_ekle_veya_guncelle(
        e, fmt="OD600", raw_value=1.5, elapsed_hours=5.5, is_estimated=True
    )
    assert est_rec["is_estimated"] is True
    kin_est = hesapla_buyume_kinetigi(e)
    assert math.isclose(kin_est["mu_per_hour"], math.log(4.0), rel_tol=1e-3)
    assert math.isclose(kin_est["doubling_time_min"], 30.0, rel_tol=1e-2)

    # Negatif büyüme (ölüm fazı) -> mu < 0 ve doubling_time_min None olmalı
    e, olu_rec = populasyon_ekle_veya_guncelle(e, fmt="OD600", raw_value=0.5, elapsed_hours=6.0)
    kin_neg = hesapla_buyume_kinetigi(e)
    assert kin_neg["mu_per_hour"] is not None and kin_neg["mu_per_hour"] < 0.0
    assert kin_neg["doubling_time_min"] is None

    # Silme (mevcut + olmayan ID)
    e, silindi = populasyon_sil(e, olu_rec["id"])
    assert silindi is True
    e, silindi_yok = populasyon_sil(e, "olmayan-id-999")
    assert silindi_yok is False

    # Desteklenmeyen format reddedilir
    with pytest.raises(ValueError, match="Desteklenmeyen"):
        populasyon_ekle_veya_guncelle(e, fmt="BILINMEYEN_FMT", raw_value=1.0)


def test_build_index_html_erlen_ui_ve_uc_kaynakli_secici_butunlugu():
    """build_index_html() çıktısı Erlen sekmesi, erlen.js ve 3 kaynaklı besiyeri seçicisini içerir."""
    html = build_index_html()

    for belirtec in (
        "duz-tab-erlenler",
        "duz-btn-erlenler",
        "<!-- erlen.js -->",
        "erlen_envanter_secenekleri",
        "data-src-preset",
        "data-src-custom-name",
        "tabBtn('preset'",
        "tabBtn('custom'",
        "tabBtn('inventory'",
    ):
        assert belirtec in html, f"build_index_html() çıktısında eksik belirteç: {belirtec}"

    disk_html = (Path(__file__).resolve().parent.parent / "index.html").read_text(encoding="utf-8")
    assert html == disk_html

