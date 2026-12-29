# -*- coding: utf-8 -*-
"""
Düşük kaynaklı Rust RAG (`rag_index_rs`), `core.ai.doc_rag`, Darwin v3.0 sistem
kuralları (1–10) ve "Darwin ile Özet Oluştur" UI/backend bağlantı testleri.
"""

from __future__ import annotations

import json
import os
import time
from pathlib import Path

import pytest

from core.ai import doc_rag
from core.ai.context_guard import DARWIN_SYSTEM_RULES
from core.ai.doc_rag import (
    MAX_READ_BYTES,
    ProjectDocRAG,
    enqueue_index_file,
    enqueue_index_lab_note,
    format_rag_context_block,
    index_file_sync,
    index_lab_note_sync,
    is_rust_backend_active,
    search_project_rag,
)
from core.html_loader import build_index_html

_ROOT = Path(__file__).resolve().parent.parent

import importlib.util as _importlib_util
_HAS_RAG_RS = _importlib_util.find_spec("rag_index_rs") is not None


# ── 1. Rust uzantısı: rag_index_rs ────────────────────────────────────────────

@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_import_and_exports():
    import rag_index_rs

    for name in (
        "normalize_turkish",
        "content_hash",
        "chunk_text",
        "bm25_search",
        "build_chunks_jsonl",
    ):
        assert callable(getattr(rag_index_rs, name, None)), f"Eksik fonksiyon: {name}"


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_normalize_turkish():
    import rag_index_rs

    raw = "İSTANBUL ışığında Şeker, Ğ, Ünlü Ölçüm ve Çözünürlük!"
    norm = rag_index_rs.normalize_turkish(raw)
    assert norm == "istanbul isiginda seker g unlu olcum ve cozunurluk"
    assert rag_index_rs.normalize_turkish("") == ""


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_content_hash():
    import rag_index_rs

    h1 = rag_index_rs.content_hash("Çözelti derişimi 0.5 M NaCl")
    h2 = rag_index_rs.content_hash("Çözelti derişimi 0.5 M NaCl")
    h3 = rag_index_rs.content_hash("Çözelti derişimi 1.0 M NaCl")

    assert h1 == h2
    assert h1 != h3
    assert len(h1) == 16
    int(h1, 16)  # Geçerli hexadecimal olduğunu doğrula


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_chunk_text_turkish():
    import rag_index_rs

    assert rag_index_rs.chunk_text("", 200, 30) == []

    para1 = "İlk paragraf: Hücre kültürü çalışmasında 37 °C sıcaklıkta inkübasyon gerçekleştirildi."
    para2 = "İkinci paragraf: İstatistiki analizde anlamlılık düzeyi p < 0.05 olarak belirlendi."
    text = f"{para1}\n\n{para2}\n\n" + ("Çok önemli deneysel gözlem verisi. " * 20)

    chunks = rag_index_rs.chunk_text(text, 220, 40)
    assert isinstance(chunks, list)
    assert len(chunks) >= 2
    assert all(isinstance(c, str) and c.strip() for c in chunks)
    # Türkçe karakterler bozulmadan korunmalı
    joined = "\n".join(chunks)
    assert "Hücre kültürü" in joined
    assert "İstatistiki analizde" in joined


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_build_chunks_jsonl():
    import rag_index_rs

    text = "Çözünürlük testi sonucunda örneklerin %92'si başarıyla elde edildi.\n\nÖlçümler üç tekrarlıdır."
    h = rag_index_rs.content_hash(text)
    raw_jsonl = rag_index_rs.build_chunks_jsonl(
        "file:f1",
        "protokol_türkçe.txt",
        "file",
        text,
        180,
        20,
        h,
    )
    lines = [ln for ln in raw_jsonl.splitlines() if ln.strip()]
    assert len(lines) >= 1

    rec = json.loads(lines[0])
    assert rec["id"] == "file:f1#0"
    assert rec["source_id"] == "file:f1"
    assert rec["source_name"] == "protokol_türkçe.txt"
    assert rec["source_type"] == "file"
    assert rec["chunk_index"] == 0
    assert rec["hash"] == h
    assert "Çözünürlük" in rec["text"]


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_rag_index_rs_bm25_search_turkish():
    import rag_index_rs

    docs = [
        {
            "id": "d1",
            "source_id": "file:1",
            "source_name": "pcr_protokol.md",
            "source_type": "file",
            "chunk_index": 0,
            "text": "PCR döngü sıcaklığı 58 C ve primer konsantrasyonu 0.4 mikromolar olarak ayarlandı.",
        },
        {
            "id": "d2",
            "source_id": "file:2",
            "source_name": "spektro_notu.txt",
            "source_type": "file",
            "chunk_index": 0,
            "text": "Çözelti ölçümünde absorbans değeri 260 nm dalga boyunda ölçüldü ve ışık geçirgenliği kaydedildi.",
        },
        {
            "id": "d3",
            "source_id": "note:3",
            "source_name": "Lab Defteri",
            "source_type": "lab_note",
            "chunk_index": 0,
            "text": "Besiyeri hazırlığı sırasında otoklav süresi 15 dakika tutuldu.",
        },
    ]
    raw = rag_index_rs.bm25_search("cozelti olcumu isik", json.dumps(docs, ensure_ascii=False), 2)
    results = json.loads(raw)
    assert 1 <= len(results) <= 2
    assert results[0]["id"] == "d2"
    assert results[0]["score"] > 0


# ── 2. Darwin v3.0 sistem kuralları (1–10) ────────────────────────────────────

def test_darwin_system_rules_contains_all_rules_1_to_10():
    for num in range(1, 11):
        assert f"\n{num}. " in DARWIN_SYSTEM_RULES, f"Kural {num} eksik"

    # Eski kurallar (1–6): Zero-Trust, halüsinasyon yasağı, kaynak alıntısı, güvenlik
    assert "Zero-Trust" in DARWIN_SYSTEM_RULES
    assert "Halüsinasyon Yasağı" in DARWIN_SYSTEM_RULES
    assert "[KAYNAK: dosya_adı]" in DARWIN_SYSTEM_RULES
    assert "Bilimsel Titizlik" in DARWIN_SYSTEM_RULES
    assert "Güvenlik:" in DARWIN_SYSTEM_RULES

    # Yeni kurallar (7–10)
    assert "Düşük Kaynak" in DARWIN_SYSTEM_RULES and "RAM" in DARWIN_SYSTEM_RULES and "RAG" in DARWIN_SYSTEM_RULES
    assert "İstatistik Motoru Delegasyonu" in DARWIN_SYSTEM_RULES
    assert "Yapılandırılmış Görev Oluşturma" in DARWIN_SYSTEM_RULES
    assert "Proje Dosyaları ve Lab Defteri Farkındalığı" in DARWIN_SYSTEM_RULES


# ── 3. core.ai.doc_rag ────────────────────────────────────────────────────────

def _sample_project(name="Türkçe RAG Test Projesi"):
    return {"id": "p-rag-1", "ad": name}


@pytest.mark.skipif(not _HAS_RAG_RS, reason="rag_index_rs CI ortaminda derlenmedi")
def test_doc_rag_rust_backend_active():
    assert is_rust_backend_active() is True


def test_doc_rag_index_file_and_lab_note_sync(tmp_path):
    uploads = str(tmp_path / "uploads")
    os.makedirs(uploads, exist_ok=True)
    proj = _sample_project()

    sample_file = tmp_path / "uploads" / "deney_sonuclari.txt"
    sample_file.write_text(
        "Elektroforez jel görüntüsünde 450 bp bandı net biçimde gözlendi.\n"
        "Kontrol grubunda beklenmeyen bant oluşumu tespit edilmedi.",
        encoding="utf-8",
    )

    res_file = index_file_sync(
        proj,
        uploads,
        {"id": "f1", "name": "deney_sonuclari.txt", "path": str(sample_file)},
    )
    assert res_file["ok"] is True
    assert res_file["skipped"] is False
    assert res_file["chunks"] >= 1
    assert res_file["backend"] == ("rust" if _HAS_RAG_RS else "python")

    note = {
        "id": "n1",
        "tarih": "2026-12-24",
        "baslik": "Tampon Çözelti Hazırlığı",
        "icerik": "<p>PBS tamponu pH <b>7.4</b> olarak kalibre edildi ve steril süzüldü.</p>",
    }
    res_note = index_lab_note_sync(proj, uploads, note)
    assert res_note["ok"] is True
    assert res_note["skipped"] is False
    assert res_note["chunks"] >= 1

    hits = search_project_rag(proj, uploads, "elektroforez bandı", top_k=2, max_chars=500)
    assert hits
    assert hits[0]["source_name"] == "deney_sonuclari.txt"

    ctx_block = format_rag_context_block(hits)
    assert "[KAYNAK: deney_sonuclari.txt]" in ctx_block

    note_hits = search_project_rag(proj, uploads, "PBS tamponu kalibre", top_k=2, max_chars=500)
    assert note_hits
    assert "Lab Defteri" in note_hits[0]["source_name"]
    assert "<p>" not in note_hits[0]["text"]  # HTML etiketleri temizlenmiş olmalı


def test_doc_rag_hash_idempotency_and_update(tmp_path):
    uploads = str(tmp_path / "uploads")
    os.makedirs(uploads, exist_ok=True)
    proj = _sample_project("Idempotency Projesi")

    fpath = tmp_path / "uploads" / "notlar.md"
    fpath.write_text("İlk içerik: santrifüj hızı 3000 rpm.", encoding="utf-8")
    entry = {"id": "fid-1", "name": "notlar.md", "path": str(fpath)}

    first = index_file_sync(proj, uploads, entry)
    assert first["ok"] is True and first["skipped"] is False

    second = index_file_sync(proj, uploads, entry)
    assert second["ok"] is True
    assert second["skipped"] is True
    assert second["reason"] == "unchanged"
    assert second["hash"] == first["hash"]

    # İçerik değişince yeniden indekslenmeli
    fpath.write_text("Güncel içerik: santrifüj hızı 4500 rpm.", encoding="utf-8")
    third = index_file_sync(proj, uploads, entry)
    assert third["ok"] is True
    assert third["skipped"] is False
    assert third["hash"] != first["hash"]

    # Lab defteri idempotency
    note = {"id": "n-idem", "tarih": "2026-12-24", "baslik": "A", "icerik": "Sabit not"}
    n1 = index_lab_note_sync(proj, uploads, note)
    n2 = index_lab_note_sync(proj, uploads, note)
    assert n1["ok"] is True and n1["skipped"] is False
    assert n2["ok"] is True and n2["skipped"] is True and n2["reason"] == "unchanged"


def test_doc_rag_rejects_symlink_and_path_traversal(tmp_path):
    uploads = tmp_path / "uploads"
    uploads.mkdir()
    outside = tmp_path / "gizli.txt"
    outside.write_text("Yetkisiz gizli içerik", encoding="utf-8")

    # Symlink reddi
    symlink_path = uploads / "baglanti.txt"
    symlink_path.symlink_to(outside)

    proj = _sample_project("Güvenlik Projesi")
    res_sym = index_file_sync(
        proj,
        str(uploads),
        {"id": "sym1", "name": "baglanti.txt", "path": str(symlink_path)},
    )
    assert res_sym["ok"] is False
    assert "symlink" in res_sym["reason"].lower()

    # Path traversal (../) reddi
    res_trav = index_file_sync(
        proj,
        str(uploads),
        {"id": "trav1", "name": "gizli.txt", "path": "../gizli.txt"},
    )
    assert res_trav["ok"] is False
    assert "uploads dizini dışında" in res_trav["reason"].lower()

    # Mutlak dış yol reddi
    res_abs = index_file_sync(
        proj,
        str(uploads),
        {"id": "abs1", "name": "gizli.txt", "path": str(outside)},
    )
    assert res_abs["ok"] is False
    assert "uploads dizini dışında" in res_abs["reason"].lower()


def test_doc_rag_respects_max_read_bytes(tmp_path):
    uploads = tmp_path / "uploads"
    uploads.mkdir()
    proj = _sample_project("Boyut Sınırı Projesi")

    big_file = uploads / "buyuk_dosya.txt"
    prefix = "BASLANGIC_PARCA_ISARETI " * 10
    filler = "A" * (MAX_READ_BYTES + 20_000)
    tail = " SON_KESILEN_ISARET_XYZ123"
    big_file.write_text(prefix + filler + tail, encoding="utf-8")

    res = index_file_sync(
        proj,
        str(uploads),
        {"id": "big1", "name": "buyuk_dosya.txt", "path": str(big_file)},
    )
    assert res["ok"] is True

    # Sınırın ötesindeki metin RAG indeksine girmemiş olmalı
    tail_hits = search_project_rag(proj, str(uploads), "SON_KESILEN_ISARET_XYZ123", top_k=3)
    assert tail_hits == []

    # Dosyanın başındaki içerik ise indekslenmiş olmalı
    head_hits = search_project_rag(proj, str(uploads), "BASLANGIC_PARCA_ISARETI", top_k=1)
    assert len(head_hits) == 1


def test_doc_rag_search_respects_top_k_and_max_chars(tmp_path):
    uploads = tmp_path / "uploads"
    uploads.mkdir()
    proj = _sample_project("Limit Projesi")

    text_lines = [
        f"Bölüm {i}: Glikoz oksidaz enzim kinetiği ölçümü ve reaksiyon hızı sabiti {i * 10}."
        for i in range(1, 25)
    ]
    fpath = uploads / "kinetik.txt"
    fpath.write_text("\n\n".join(text_lines), encoding="utf-8")
    index_file_sync(proj, str(uploads), {"id": "k1", "name": "kinetik.txt", "path": str(fpath)})

    hits = search_project_rag(
        proj,
        str(uploads),
        "glikoz oksidaz enzim kinetiği",
        top_k=2,
        max_chars=300,
    )
    assert 1 <= len(hits) <= 2
    assert sum(len(h["text"]) for h in hits) <= 300


def test_doc_rag_enqueue_non_blocking(tmp_path):
    uploads = tmp_path / "uploads"
    uploads.mkdir()
    proj = _sample_project("Kuyruk Projesi")

    fpath = uploads / "kuyruk.txt"
    fpath.write_text("Arka plan kuyruğunda indekslenen floresan ölçüm kaydı.", encoding="utf-8")

    # Modül düzeyi fonksiyonların non-blocking çağrı sözleşmesini doğrula
    assert enqueue_index_file(
        proj,
        str(uploads),
        {"id": "qf1", "name": "kuyruk.txt", "path": str(fpath)},
    ) is True
    assert enqueue_index_lab_note(
        proj,
        str(uploads),
        {
            "id": "qn1",
            "tarih": "2026-12-24",
            "baslik": "Kuyruk Notu",
            "icerik": "Spektrofotometrik kalibrasyon tamamlandı.",
        },
    ) is True

    # Arka plan worker'ın hızlıca tüketmesini bekle ve sonuçların aranabildiğini doğrula
    deadline = time.time() + 3.0
    while time.time() < deadline:
        f_hits = search_project_rag(proj, str(uploads), "floresan ölçüm", top_k=1)
        n_hits = search_project_rag(proj, str(uploads), "spektrofotometrik kalibrasyon", top_k=1)
        if f_hits and n_hits:
            break
        time.sleep(0.05)

    assert search_project_rag(proj, str(uploads), "floresan ölçüm", top_k=1)
    assert search_project_rag(proj, str(uploads), "spektrofotometrik kalibrasyon", top_k=1)

    # Kuyruk doluysa enqueue bloklamadan False dönmeli
    tiny_rag = ProjectDocRAG(queue_maxsize=1)
    # Worker'ı başlatmadan doğrudan dolu kuyruk senaryosunu test et
    tiny_rag._queue.put_nowait(("note", proj, str(uploads), {"id": "dolu"}))
    tiny_rag._ensure_worker = lambda: None  # type: ignore[method-assign]
    assert tiny_rag.enqueue_index_lab_note(proj, str(uploads), {"id": "tasma"}) is False


# ── 4. UI dosyaları ve build_index_html() senkronu ────────────────────────────

def test_ozet_modal_js_and_index_html_sync():
    modal_html = (_ROOT / "ui" / "views" / "modal-ozet-uret.html").read_text(encoding="utf-8")
    ozet_js = (_ROOT / "ui" / "js" / "ozet.js").read_text(encoding="utf-8")
    index_html = (_ROOT / "index.html").read_text(encoding="utf-8")

    assert "btn-ozet-darwin-start" not in modal_html
    assert "btn-ozet-darwin-start" not in index_html

    assert "btn-ozet-api-start" in modal_html
    assert "startApiAbstract" in modal_html
    assert "startApiAbstract" in ozet_js
    assert "btn-ozet-api-start" in index_html
    assert "startApiAbstract" in index_html
    assert build_index_html() == index_html


# ── 5. core/backend_web.py: WebBackend slot kontrolü ──────────────────────────

def test_web_backend_has_generate_abstract_via_darwin():
    from core.backend_web import WebBackend

    assert hasattr(WebBackend, "generate_abstract_via_darwin")
    assert callable(getattr(WebBackend, "generate_abstract_via_darwin"))
