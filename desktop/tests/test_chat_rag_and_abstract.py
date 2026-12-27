# -*- coding: utf-8 -*-
"""ProjectChatRAG, LaTeXExporter.export_academic_abstract ve abstract_service testleri."""

from __future__ import annotations

import json
import os

from core.ai.abstract_service import (
    parse_abstract_response,
    save_abstract_to_project,
)
from core.ai.chat_rag import ProjectChatRAG
from export_tools import LaTeXExporter


# ═══════════════════════════════════════════════════════════════════════════
# 1. ProjectChatRAG Testleri
# ═══════════════════════════════════════════════════════════════════════════


def test_chat_rag_file_creation_and_dosyalar_entry(tmp_path):
    rag = ProjectChatRAG()
    uploads = str(tmp_path / "uploads_a")
    project = {"id": "proj_alpha", "ad": "Biyofilm Analizi", "dosyalar": []}

    entry = rag.ensure_project_file_entry(project, uploads)
    assert entry["is_darwin_rag"] is True
    assert entry["name"] == "Biyofilm_Analizi_Darwin_Hafiza_RAG.jsonl"
    assert os.path.isfile(entry["path"])
    assert len(project["dosyalar"]) == 1

    # İkinci çağrıda duplike kayıt eklenmemeli
    entry2 = rag.ensure_project_file_entry(project, uploads)
    assert entry2["path"] == entry["path"]
    assert len(project["dosyalar"]) == 1


def test_chat_rag_append_load_turkish_query_and_clear(tmp_path):
    rag = ProjectChatRAG()
    uploads = str(tmp_path / "uploads_tr")
    project = {"id": "proj_tr", "ad": "Çözelti Optimizasyonu", "dosyalar": []}

    rag.append_turn(
        project,
        uploads,
        user_msg="Tampon çözelti pH ölçümü 7.4 olarak kaydedildi.",
        assistant_msg="pH 7.4 fizyolojik aralıkta; tampon kapasitesi yeterli.",
        provider="openai",
    )
    rag.append_turn(
        project,
        uploads,
        user_msg="Santrifüj hızı 12000 rpm ve sıcaklık 4°C idi.",
        assistant_msg="Soğutmalı santrifüj protein denatürasyonunu engeller.",
        provider="anthropic",
    )
    rag.append_turn(
        project,
        uploads,
        user_msg="Ilık şırınga filtresi 0.22 mikrometre gözenekli seçildi.",
        assistant_msg="0.22 µm sterilizasyon filtrasyonu için standarttır.",
        provider="gemini",
    )

    recent = rag.load_recent_turns(project, uploads, limit=2)
    assert len(recent) == 2
    assert "Santrifüj" in recent[0]["user"]
    assert "şırınga" in recent[1]["user"]

    # Türkçe karakterli sorgu (ve ASCII eşdeğeri) doğru turu en üstte getirmeli
    hits_tr = rag.query_memory(project, uploads, "çözelti pH ölçümü", top_k=3)
    assert len(hits_tr) >= 1
    assert "Tampon çözelti" in hits_tr[0]["user"]

    hits_ascii = rag.query_memory(project, uploads, "cozelti ph olcumu", top_k=3)
    assert len(hits_ascii) >= 1
    assert "Tampon çözelti" in hits_ascii[0]["user"]

    hits_syringe = rag.query_memory(project, uploads, "ılık şırınga gözenekli", top_k=2)
    assert len(hits_syringe) >= 1
    assert "0.22 mikrometre" in hits_syringe[0]["user"]

    # Hafıza temizleme
    assert rag.clear_memory(project, uploads) is True
    assert rag.load_recent_turns(project, uploads, limit=10) == []
    assert rag.query_memory(project, uploads, "çözelti", top_k=3) == []


def test_chat_rag_cross_project_isolation(tmp_path):
    """Proje A'nın konuşmaları Proje B sorgusunda ASLA dönmemelidir."""
    rag = ProjectChatRAG()
    shared_uploads = str(tmp_path / "shared_uploads")

    proj_a = {"id": "proj_A", "ad": "Proje Alpha", "dosyalar": []}
    proj_b = {"id": "proj_B", "ad": "Proje Beta", "dosyalar": []}

    rag.append_turn(
        proj_a,
        shared_uploads,
        user_msg="Gizli molekül KSI-9000 dozu 50 mg/L olarak uygulandı.",
        assistant_msg="KSI-9000 için IC50 değeri 12.4 µM hesaplandı.",
    )
    rag.append_turn(
        proj_b,
        shared_uploads,
        user_msg="Hücre kültürü pasaj numarası 5 ve DMEM besiyeri kullanıldı.",
        assistant_msg="DMEM ortamında canlılık %96 olarak ölçüldü.",
    )

    # Proje B'de Proje A'ya özgü terim arandığında sonuç boş dönmeli
    hits_b = rag.query_memory(proj_b, shared_uploads, "KSI-9000 IC50", top_k=5)
    assert hits_b == []

    # Proje B dosyasına başka bir project_id ile satır enjekte edilse bile filtrelenmeli
    rag_b_path = proj_b["dosyalar"][0]["path"]
    with open(rag_b_path, "a", encoding="utf-8") as fh:
        fh.write(
            json.dumps(
                {
                    "id": "leaked",
                    "project_id": "proj_A",
                    "timestamp": 9999999999.0,
                    "user": "Sızdırılmış KSI-9000 gizli verisi",
                    "assistant": "Gizli yanıt",
                }
            )
            + "\n"
        )

    hits_b_after = rag.query_memory(proj_b, shared_uploads, "KSI-9000", top_k=5)
    assert hits_b_after == []
    recent_b = rag.load_recent_turns(proj_b, shared_uploads, limit=10)
    assert all(t["project_id"] == "proj_B" for t in recent_b)


# ═══════════════════════════════════════════════════════════════════════════
# 2. LaTeXExporter.export_academic_abstract Testleri
# ═══════════════════════════════════════════════════════════════════════════


def test_latex_export_academic_abstract_minimal_and_escape(tmp_path):
    proje = {
        "ad": "Enzim_Aktivite & Verim (%100)",
        "uyeler": [{"ad": "Ayşe Kaya", "unvan": "Dr."}],
        "baslangic": "2026-01-15",
        "deneyler": [{"ad": "Deney 1", "sonuc": "Başarılı"}],
    }
    out_path = str(tmp_path / "minimal_abstract.tex")

    LaTeXExporter.export_academic_abstract(
        proje=proje,
        output_path=out_path,
        turkish_ozet="Verim %95_oranında arttı & maliyet $50 düştü.",
        english_abstract="Yield increased by 95% with cost_ratio & $50 savings.",
        keywords=["enzim_kinetiği", "pH & tampon", "verim %95"],
        full_report=False,
    )

    tex = open(out_path, encoding="utf-8").read()
    assert "\\section*{Özet}" in tex
    assert "\\begin{abstract}" in tex
    assert "\\end{abstract}" in tex
    assert "Anahtar Kelimeler / Keywords:" in tex

    # LaTeX özel karakter escape doğrulaması
    assert r"\%95\_oranında" in tex
    assert r"\& maliyet \$50" in tex
    assert r"cost\_ratio \& \$50" in tex
    assert r"Enzim\_Aktivite \& Verim (\%100)" in tex

    # full_report=False olduğundan tam makale bölümleri (ör. Yöntem / Deneysel Bulgular) olmamalı
    assert "\\section{Giriş" not in tex
    assert "\\end{document}" in tex


def test_latex_export_academic_abstract_full_report(tmp_path):
    proje = {
        "ad": "Tam Rapor Projesi",
        "uyeler": [{"ad": "Mehmet Yılmaz", "unvan": "Prof. Dr."}],
        "baslangic": "2026-02-01",
        "prosedurler": [{"ad": "PCR Protokolü", "adimlar": ["95C 3 dk", "35 döngü"]}],
        "lab_defteri": [{"tarih": "2026-02-02", "baslik": "Not 1", "icerik": "Gözlem"}],
    }
    out_path = str(tmp_path / "full_abstract.tex")

    LaTeXExporter.export_academic_abstract(
        proje=proje,
        output_path=out_path,
        turkish_ozet="Türkçe özet metni.",
        english_abstract="English abstract text.",
        keywords=["PCR", "genetik"],
        full_report=True,
    )

    tex = open(out_path, encoding="utf-8").read()
    assert "\\section*{Özet}" in tex
    assert "\\begin{abstract}" in tex
    assert "Anahtar Kelimeler / Keywords:" in tex
    assert "\\usepackage{booktabs}" in tex
    assert "\\usepackage{natbib}" in tex
    assert "\\end{document}" in tex


# ═══════════════════════════════════════════════════════════════════════════
# 3. core.ai.abstract_service Testleri
# ═══════════════════════════════════════════════════════════════════════════


def test_parse_abstract_response_all_formats():
    # 1) Saf JSON
    raw_json = json.dumps(
        {
            "turkish_ozet": "Amaç ve yöntem Türkçe özet.",
            "english_abstract": "Objective and methods in English.",
            "keywords": ["biyokimya", "kinetik", "enzim"],
        },
        ensure_ascii=False,
    )
    p1 = parse_abstract_response(raw_json)
    assert p1["turkish_ozet"] == "Amaç ve yöntem Türkçe özet."
    assert p1["english_abstract"] == "Objective and methods in English."
    assert p1["keywords"] == ["biyokimya", "kinetik", "enzim"]

    # 2) Code-fenced JSON
    fenced = f"İşte istediğiniz akademik özet:\n```json\n{raw_json}\n```\nBaşarılar."
    p2 = parse_abstract_response(fenced)
    assert p2["turkish_ozet"] == "Amaç ve yöntem Türkçe özet."
    assert p2["english_abstract"] == "Objective and methods in English."
    assert p2["keywords"] == ["biyokimya", "kinetik", "enzim"]

    # 3) Başlık bazlı metin
    headed = (
        "## Türkçe Özet\n"
        "Bu çalışmada yeni bir katalizör geliştirilmiştir.\n\n"
        "## Abstract\n"
        "In this study, a novel catalyst was developed.\n\n"
        "## Anahtar Kelimeler\n"
        "katalizör, nanopartikül, verim"
    )
    p3 = parse_abstract_response(headed)
    assert "yeni bir katalizör" in p3["turkish_ozet"]
    assert "novel catalyst" in p3["english_abstract"]
    assert p3["keywords"] == ["katalizör", "nanopartikül", "verim"]

    # 4) Fallback (düz metin Türkçe ve İngilizce)
    p_tr = parse_abstract_response("Bu çalışma yalnızca Türkçe karakterli düz özet içerir.")
    assert "Türkçe karakterli" in p_tr["turkish_ozet"]
    assert p_tr["english_abstract"] == ""

    p_en = parse_abstract_response("Plain English summary without headings or JSON.")
    assert p_en["turkish_ozet"] == ""
    assert "Plain English summary" in p_en["english_abstract"]

    # 5) Boş metin
    assert parse_abstract_response("   ") == {
        "turkish_ozet": "",
        "english_abstract": "",
        "keywords": [],
    }


def test_save_abstract_to_project_updates_project_and_writes_tex(tmp_path):
    uploads = str(tmp_path / "proj_uploads")
    proje = {
        "id": "p_abs",
        "ad": "Nanopartikül Sentezi",
        "uyeler": [{"ad": "Zeynep Arslan", "unvan": "Dr."}],
        "dosyalar": [],
    }

    result = save_abstract_to_project(
        proje=proje,
        uploads_dir=uploads,
        turkish_ozet="Bu çalışmada %98 saflıkta sentez gerçekleştirilmiştir.",
        english_abstract="Synthesis was achieved with 98% purity.",
        keywords=["nanopartikül", "sentez", "saflık"],
        source="llm_openai",
        approved_file_names=["veriler.csv"],
        full_report=False,
    )

    tex_path = result["tex_path"]
    assert os.path.isfile(tex_path)
    assert tex_path.endswith(".tex")
    assert os.path.commonpath([os.path.realpath(uploads), tex_path]) == os.path.realpath(uploads)

    # Proje alanları güncellenmiş olmalı
    assert len(proje["generated_abstracts"]) == 1
    rec = proje["generated_abstracts"][0]
    assert rec["source"] == "llm_openai"
    assert rec["approved_files"] == ["veriler.csv"]
    assert rec["keywords"] == ["nanopartikül", "sentez", "saflık"]
    assert proje["ozet"] == "Bu çalışmada %98 saflıkta sentez gerçekleştirilmiştir."

    # Dosyalar listesine .tex eklenmiş olmalı
    assert len(proje["dosyalar"]) == 1
    assert proje["dosyalar"][0]["path"] == tex_path
    assert proje["dosyalar"][0]["name"].endswith(".tex")

    # Diskteki .tex içeriği doğru ve escape edilmiş olmalı
    tex_content = open(tex_path, encoding="utf-8").read()
    assert r"\%98 saflıkta" in tex_content
    assert "98\\% purity" in tex_content
