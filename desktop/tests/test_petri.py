import math

import pytest
from PyQt5.QtCore import QPoint, Qt
from PyQt5.QtTest import QTest

from core import petri_logic
from core.lab_widgets import PetriDishWidget
from core.petri_panel import BuyukPetriOnizlemeDialog, PetriSetupPanel


# ---------------------------------------------------------------------------
# core.petri_logic: İnkübasyon & Büyüme
# ---------------------------------------------------------------------------


def test_hesapla_petri_inkubasyon_durumu_prepared():
    petri = petri_logic.yeni_petri_dict(
        code="P1",
        status="PREPARED",
        target_duration_hours=24,
    )
    sonuc = petri_logic.hesapla_petri_inkubasyon_durumu(petri, now_ms=1_000_000_000)
    assert sonuc["status"] == "PREPARED"
    assert sonuc["elapsed_millis"] == 0
    assert sonuc["elapsed_hours"] == 0
    assert sonuc["elapsed_minutes"] == 0
    assert sonuc["is_target_reached"] is False
    assert sonuc["progress"] == 0.0
    assert "0 dk geçti" in sonuc["formatted_elapsed"]


def test_hesapla_petri_inkubasyon_durumu_incubating_hedef_alti_ve_ustu():
    baslangic = 1_700_000_000_000
    petri = petri_logic.yeni_petri_dict(
        code="P2",
        status="INCUBATING",
        target_duration_hours=24,
        incubation_start_millis=baslangic,
    )

    # Hedef altı: 6 saat 30 dakika
    alti_saat_otuz_dk = (6 * 60 + 30) * 60_000
    alti = petri_logic.hesapla_petri_inkubasyon_durumu(
        petri, now_ms=baslangic + alti_saat_otuz_dk
    )
    assert alti["elapsed_hours"] == 6
    assert alti["elapsed_minutes"] == 390
    assert alti["is_target_reached"] is False
    assert math.isclose(alti["progress"], 6.5 / 24.0, rel_tol=1e-6)
    assert "6 sa 30 dk geçti" in alti["formatted_elapsed"]

    # Hedef üstü: 25 saat
    yirmi_bes_saat = 25 * 3_600_000
    ustu = petri_logic.hesapla_petri_inkubasyon_durumu(
        petri, now_ms=baslangic + yirmi_bes_saat
    )
    assert ustu["elapsed_hours"] == 25
    assert ustu["is_target_reached"] is True
    assert ustu["progress"] == 1.0
    assert "Hedef 24 sa doldu" in ustu["formatted_elapsed"]


def test_hesapla_petri_inkubasyon_durumu_paused_birikmis_sure():
    birikmis = 3 * 3_600_000 + 15 * 60_000
    petri = petri_logic.yeni_petri_dict(
        code="P3",
        status="PAUSED",
        target_duration_hours=12,
        incubation_start_millis=1_700_000_000_000,
        paused_elapsed_millis=birikmis,
    )
    # PAUSED durumunda now_ms ilerlese bile sadece paused_elapsed_millis sayılır
    sonuc = petri_logic.hesapla_petri_inkubasyon_durumu(
        petri, now_ms=1_700_500_000_000
    )
    assert sonuc["status"] == "PAUSED"
    assert sonuc["elapsed_millis"] == birikmis
    assert sonuc["elapsed_hours"] == 3
    assert sonuc["elapsed_minutes"] == 195
    assert sonuc["is_target_reached"] is False
    assert math.isclose(sonuc["progress"], 3.25 / 12.0, rel_tol=1e-6)


def test_buyume_seviyesi_aralik_ve_durumlar():
    baslangic = 1_700_000_000_000
    assert petri_logic.buyume_seviyesi(petri_logic.yeni_petri_dict(status="PREPARED")) == 0.0

    for tam_durum in ("COMPLETED", "SUBCULTURED", "CRYO_ARCHIVED", "CONTAMINATED"):
        p = petri_logic.yeni_petri_dict(status=tam_durum)
        assert petri_logic.buyume_seviyesi(p) == 1.0

    p_inc = petri_logic.yeni_petri_dict(
        status="INCUBATING",
        target_duration_hours=10,
        incubation_start_millis=baslangic,
    )
    g_start = petri_logic.buyume_seviyesi(p_inc, now_ms=baslangic)
    g_mid = petri_logic.buyume_seviyesi(p_inc, now_ms=baslangic + 5 * 3_600_000)
    g_over = petri_logic.buyume_seviyesi(p_inc, now_ms=baslangic + 20 * 3_600_000)
    assert 0.0 <= g_start <= 1.0
    assert math.isclose(g_start, 0.10, rel_tol=1e-6)
    assert math.isclose(g_mid, 0.50, rel_tol=1e-6)
    assert g_over == 1.0

    p_paused = petri_logic.yeni_petri_dict(
        status="PAUSED",
        target_duration_hours=10,
        paused_elapsed_millis=2 * 3_600_000,
    )
    g_paused = petri_logic.buyume_seviyesi(p_paused)
    assert 0.0 <= g_paused <= 1.0
    assert math.isclose(g_paused, 0.20, rel_tol=1e-6)


# ---------------------------------------------------------------------------
# core.petri_logic: Kodlama, Başlangıç Üretimi, Pasaj & Cryo
# ---------------------------------------------------------------------------


def test_sonraki_petri_kodu_ve_cakisma_onleme():
    assert petri_logic.sonraki_petri_kodu([]) == "P1"
    assert petri_logic.sonraki_petri_kodu([{"code": "P1"}]) == "P2"
    assert petri_logic.sonraki_petri_kodu([{"code": "P1"}, {"code": "P2"}]) == "P3"

    # Sayısal olarak max=2 olsa bile P3 zaten varsa çakışmayı önleyip P4 üretmeli
    mevcut = [{"code": "P1"}, {"code": "P3"}, {"code": "X2"}]
    assert petri_logic.sonraki_petri_kodu(mevcut) == "P4"


def test_olustur_baslangic_petrileri_normal_ve_cryo_ornek():
    normal = petri_logic.olustur_baslangic_petrileri(
        adet=2,
        inoculation_type="STREAK",
        media_name="Nutrient Agar",
        temp_c=37.0,
        condition="Aerobik",
        target_hours=24,
    )
    assert [p["code"] for p in normal] == ["P1", "P2"]
    assert all(p["passage_number"] == 1 for p in normal)
    assert all(p["parent_ref"] is None for p in normal)

    kaynak_ref = {"petri_id": "src-1", "petri_code": "P4", "passage_number": 3}
    cryo_ornek = {
        "id": "smp-cryo-1",
        "description": "E. coli K12 Cryo",
        "is_cryo": True,
        "passage_number": 3,
        "source_petri_ref": kaynak_ref,
    }
    cryo_petriler = petri_logic.olustur_baslangic_petrileri(
        adet=2,
        inoculation_type="SPREAD",
        media_name="LB Agar",
        temp_c=37.0,
        condition="Aerobik",
        target_hours=18,
        ornek=cryo_ornek,
    )
    assert [p["code"] for p in cryo_petriler] == ["P1", "P2"]
    for p in cryo_petriler:
        assert p["passage_number"] == 4
        assert p["parent_ref"] == kaynak_ref
        assert p["sample_id"] == "smp-cryo-1"
        assert p["sample_name"] == "E. coli K12 Cryo"


def test_hazirla_petri_pasaj_lineage_ve_defter_metni():
    kaynak = petri_logic.yeni_petri_dict(
        petri_id="petri-src",
        code="P1",
        label="E. coli Ana Plak",
        inoculation_type="STREAK",
        sample_id="smp-1",
        sample_name="E. coli",
        media_name="Nutrient Agar",
        incubation_temp_c=37.0,
        incubation_condition="Aerobik",
        target_duration_hours=24,
        passage_number=2,
    )
    hedef_baglam = {
        "setup_file_id": "stp-2",
        "setup_name": "Pasaj Deneyi",
        "experiment_id": "exp-9",
        "experiment_title": "Antibiyotik Tarama",
    }
    mevcut_baglam = {
        "setup_file_id": "stp-1",
        "setup_name": "Ana Stok",
        "experiment_id": "exp-1",
        "experiment_title": "İlk İzolasyon",
    }

    yeni_petri, guncel_kaynak, defter_metni = petri_logic.hazirla_petri_pasaj(
        kaynak=kaynak,
        hedef_kod="P2",
        yeni_ekim_tipi="WELL_DIFFUSION",
        yeni_besiyeri="Mueller-Hinton Agar",
        hedef_baglam=hedef_baglam,
        mevcut_baglam=mevcut_baglam,
        now_ms=1_700_000_000_000,
    )

    assert yeni_petri["code"] == "P2"
    assert yeni_petri["passage_number"] == 3
    assert yeni_petri["parent_ref"]["petri_id"] == "petri-src"
    assert yeni_petri["parent_ref"]["petri_code"] == "P1"
    assert yeni_petri["parent_ref"]["setup_file_id"] == "stp-1"

    assert len(guncel_kaynak["child_refs"]) == 1
    assert guncel_kaynak["child_refs"][0]["petri_id"] == yeni_petri["id"]
    assert guncel_kaynak["child_refs"][0]["petri_code"] == "P2"
    assert guncel_kaynak["child_refs"][0]["setup_file_id"] == "stp-2"
    # Orijinal kaynak dict mutasyona uğramamalı
    assert kaynak["child_refs"] == []

    assert "P1" in defter_metni
    assert "P2" in defter_metni
    assert "Pasaj #3" in defter_metni
    assert "Mueller-Hinton Agar" in defter_metni


def test_olustur_petri_cryo_sample():
    petri = petri_logic.yeni_petri_dict(
        petri_id="petri-42",
        code="P3",
        label="İzolat-A",
        sample_name="S. aureus",
        passage_number=4,
    )
    baglam = {"setup_file_id": "stp-7", "setup_name": "Kültür Serisi"}

    sample, defter_metni = petri_logic.olustur_petri_cryo_sample(
        petri=petri,
        kod="CRYO-04",
        baglam=baglam,
        lokasyon="Derin Dondurucu B2",
        vial_count=3,
        now_ms=1_700_000_000_000,
    )

    assert sample["is_cryo"] is True
    assert sample["passage_number"] == 4
    assert sample["sample_code"] == "CRYO-04"
    assert sample["vial_count"] == 3
    assert sample["source_petri_ref"]["petri_id"] == "petri-42"
    assert sample["source_petri_ref"]["petri_code"] == "P3"
    assert sample["source_petri_ref"]["setup_file_id"] == "stp-7"
    assert "CRYO-04" in defter_metni
    assert "3 vial" in defter_metni


# ---------------------------------------------------------------------------
# core.petri_logic: Geometri (yerlesim_hesapla)
# ---------------------------------------------------------------------------


@pytest.mark.parametrize("adet", [1, 4, 9])
def test_yerlesim_hesapla_cakismasiz_koordinatlar(adet):
    wells = [
        petri_logic.yeni_kuyucuk_dict(well_code=f"K{i + 1}", well_diameter_mm=6.0)
        for i in range(adet)
    ]
    layout = petri_logic.yerlesim_hesapla(wells, [])
    assert len(layout) == adet

    sinir = petri_logic.PETRI_YARICAP_MM - petri_logic.KENAR_GUVENLIK_PAYI_MM
    for item in layout:
        merkez_uzaklik = math.hypot(item["x_mm"], item["y_mm"])
        assert merkez_uzaklik + item["diameter_mm"] * 0.5 <= sinir + 1e-6

    if adet == 1:
        assert layout[0]["x_mm"] == 0.0 and layout[0]["y_mm"] == 0.0

    for i in range(adet):
        for j in range(i + 1, adet):
            a, b = layout[i], layout[j]
            mesafe = math.hypot(a["x_mm"] - b["x_mm"], a["y_mm"] - b["y_mm"])
            min_mesafe = (a["diameter_mm"] + b["diameter_mm"]) * 0.5
            assert mesafe > min_mesafe + 1.0


# ---------------------------------------------------------------------------
# PyQt5 UI: PetriDishWidget (QT_QPA_PLATFORM=offscreen)
# ---------------------------------------------------------------------------


def test_petri_dish_widget_render_ve_tiklama_sinyalleri(qapp):
    widget = PetriDishWidget()
    widget.resize(280, 280)

    petri = petri_logic.yeni_petri_dict(
        code="P1",
        inoculation_type="WELL_DIFFUSION",
        media_name="Mueller-Hinton Agar",
        status="COMPLETED",
        agar_wells=[
            petri_logic.yeni_kuyucuk_dict(
                well_code="K1",
                substance_name="Ampisilin",
                zone_diameter_mm=22.0,
                well_id="well-1",
            )
        ],
    )
    widget.set_petri(petri, growth_override=1.0)

    # Offscreen render: paintEvent çalışmalı ve hit alanları dolmalı
    pixmap = widget.grab()
    assert not pixmap.isNull()
    assert len(widget._hit_elements) == 1
    assert widget._dish_radius > 0.0

    clicked_elements = []
    clicked_dishes = []
    widget.elementClicked.connect(clicked_elements.append)
    widget.petriClicked.connect(lambda: clicked_dishes.append(True))

    # 1. Eleman (K1) merkezine sol tık → elementClicked
    ex, ey, _hit_r, _elem = widget._hit_elements[0]
    QTest.mouseClick(widget, Qt.LeftButton, pos=QPoint(int(round(ex)), int(round(ey))))
    assert len(clicked_elements) == 1
    assert clicked_elements[0]["id"] == "well-1"
    assert clicked_elements[0]["code"] == "K1"
    assert len(clicked_dishes) == 0

    # 2. Eleman dışındaki agar alanına sol tık → petriClicked
    cx = widget._dish_center.x()
    cy = widget._dish_center.y()
    bos_x = int(round(cx + widget._dish_radius * 0.45))
    bos_y = int(round(cy))
    QTest.mouseClick(widget, Qt.LeftButton, pos=QPoint(bos_x, bos_y))
    assert len(clicked_dishes) == 1


# ---------------------------------------------------------------------------
# PyQt5 UI: PetriSetupPanel & BuyukPetriOnizlemeDialog
# ---------------------------------------------------------------------------


class _FakePetriApp:
    def __init__(self):
        self.audit_logs = []
        self.sync_calls = 0

    def get_user_display_name(self):
        return "Test Kullanıcısı"

    def audit_log_ekle(self, proje_id, mesaj, action="", target=""):
        self.audit_logs.append((proje_id, mesaj, action, target))

    def _proje_guncelle_sync(self, proje):
        self.sync_calls += 1


def test_petri_setup_panel_instantiate_ve_bagli_dosya_senkronizasyonu(qapp):
    p1 = petri_logic.yeni_petri_dict(petri_id="p-1", code="P1", status="PREPARED")
    p2 = petri_logic.yeni_petri_dict(
        petri_id="p-2", code="P2", status="INCUBATING", incubation_start_millis=1_000_000
    )
    proje = {
        "id": "prj-1",
        "dosyalar": [
            {
                "id": "file-petri-1",
                "experiment_setup": {
                    "setup_type": "PETRI",
                    "petri_setup": {"petri_dishes": [dict(p1), dict(p2)]},
                },
            }
        ],
    }
    deney = {
        "id": "exp-1",
        "setup_ids": ["file-petri-1"],
        "duzenekler": {"petriler": [dict(p1)]},
    }
    app = _FakePetriApp()

    panel = PetriSetupPanel(proje=proje, deney=deney, app=app)
    try:
        # ID bazlı dedupe ile p1 tek kalmalı, p2 birleştirilmeli
        petriler = panel._petri_listesi()
        assert [p["id"] for p in petriler] == ["p-1", "p-2"]
        assert panel.lbl_toplam.text() == "Toplam Petri: 2"
        assert panel.lbl_inkubasyon.text() == "İnkübasyonda: 1"
        assert panel.lbl_tamam.text() == "Tamamlandı: 0"
        # Bağlı dosya da güncel birleşik liste ile senkronize edilmeli
        dosya_petrileri = proje["dosyalar"][0]["experiment_setup"]["petri_setup"]["petri_dishes"]
        assert [p["id"] for p in dosya_petrileri] == ["p-1", "p-2"]
    finally:
        panel._timer.stop()
        panel.close()


def test_petri_setup_panel_ekle_ve_inkubasyon_akisi(qapp, monkeypatch):
    import core.petri_panel as petri_panel_mod

    proje = {
        "id": "prj-2",
        "dosyalar": [
            {
                "id": "file-petri-2",
                "experiment_setup": {
                    "setup_type": "PETRI",
                    "petri_setup": {"petri_dishes": []},
                },
            }
        ],
    }
    deney = {"id": "exp-2", "setup_ids": ["file-petri-2"], "duzenekler": {"petriler": []}}
    app = _FakePetriApp()
    panel = PetriSetupPanel(proje=proje, deney=deney, app=app)

    try:
        yeni_p1 = petri_logic.yeni_petri_dict(
            petri_id="p-new-1",
            code="P1",
            media_name="LB Agar",
            status="PREPARED",
        )

        class _FakeDuzenleDialog:
            Accepted = 1

            def __init__(self, *args, **kwargs):
                pass

            def exec_(self):
                return self.Accepted

            def get_data(self):
                return dict(yeni_p1)

        monkeypatch.setattr(petri_panel_mod, "PetriDuzenleDialog", _FakeDuzenleDialog)

        panel._petri_ekle()
        assert len(panel._petri_listesi()) == 1
        assert panel.lbl_toplam.text() == "Toplam Petri: 1"

        petri = panel._petri_listesi()[0]
        zamanlar = iter([1_000_000, 1_060_000, 1_100_000, 1_220_000])
        monkeypatch.setattr(panel, "_simdiki_ms", lambda: next(zamanlar))

        # Başlat
        panel._inkubasyon_baslat(petri)
        assert petri["status"] == "INCUBATING"
        assert petri["incubation_start_millis"] == 1_000_000
        assert panel.lbl_inkubasyon.text() == "İnkübasyonda: 1"

        # Duraklat (60_000 ms birikmeli)
        panel._inkubasyon_duraklat(petri)
        assert petri["status"] == "PAUSED"
        assert petri["incubation_start_millis"] is None
        assert petri["paused_elapsed_millis"] == 60_000
        assert panel.lbl_inkubasyon.text() == "İnkübasyonda: 0"

        # Devam
        panel._inkubasyon_devam(petri)
        assert petri["status"] == "INCUBATING"
        assert petri["incubation_start_millis"] == 1_100_000

        # Tamamla (toplam 60_000 + 120_000 = 180_000 ms)
        panel._inkubasyon_tamamla(petri)
        assert petri["status"] == "COMPLETED"
        assert petri["incubation_start_millis"] is None
        assert petri["incubation_end_millis"] == 1_220_000
        assert petri["paused_elapsed_millis"] == 180_000
        assert panel.lbl_tamam.text() == "Tamamlandı: 1"
        assert app.sync_calls >= 5
    finally:
        panel._timer.stop()
        panel.close()


def test_buyuk_petri_onizleme_dialog_buyume_kaydiricisi(qapp):
    petri = petri_logic.yeni_petri_dict(
        code="P1",
        label="Önizleme",
        inoculation_type="STREAK",
        media_name="Nutrient Agar",
        status="PREPARED",
    )
    dlg = BuyukPetriOnizlemeDialog(petri)
    try:
        assert dlg.lbl_oran.text() == "Canlı Durum"
        assert dlg.petri_widget._growth_override is None

        dlg.slider.setValue(65)
        assert dlg.lbl_oran.text() == "Önizleme: %65"
        assert dlg.petri_widget._growth_override == pytest.approx(0.65)

        dlg._canliya_don()
        assert dlg.lbl_oran.text() == "Canlı Durum"
        assert dlg.petri_widget._growth_override is None
    finally:
        dlg.close()
