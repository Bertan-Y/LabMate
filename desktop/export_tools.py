# -*- coding: utf-8 -*-
"""
export_tools.py — LabMate Çıktı (Export) Otomasyon Modülü
Otomatik Protokol, Özet ve LaTeX dışa aktarma araçları.
"""

import os
import re
import datetime
import json

from core.uyeler import ad_normalize, display_liste, latex_ad, unvani_temizle


class ProtocolGenerator:
    """MALI analiz parametrelerini yakalayıp Darwin LLM ile
    akademik 'Materyal ve Metotlar' paragrafı üreten sınıf."""

    @staticmethod
    def capture_params(test_name: str, var_y: str, var_x: str, result_text: str, file_name: str = "") -> dict:
        """MALI çalıştırıldığında parametreleri yakalayıp sözlük döndürür."""
        return {
            "test": test_name,
            "dependent_var": var_y,
            "independent_var": var_x,
            "data_file": file_name,
            "result_summary": result_text[:500],
            "timestamp": datetime.datetime.now().isoformat()
        }

    @staticmethod
    def build_methods_prompt(params: dict) -> str:
        """Yakalanan parametrelerden Darwin'e gönderilecek
        'Materyal ve Metotlar' istem metnini üretir."""
        return (
            f"[SİSTEM: OTOMATİK PROTOKOL ÜRETİMİ]\n"
            f"Aşağıdaki istatistiksel analiz parametrelerini kullanarak, "
            f"akademik bir 'Materyal ve Metotlar' (Materials & Methods) paragrafı yaz.\n"
            f"- Analiz yöntemi: {params['test']}\n"
            f"- Bağımlı değişken: {params['dependent_var']}\n"
            f"- Bağımsız değişken: {params['independent_var']}\n"
            f"- Veri dosyası: {params['data_file']}\n"
            f"- Özet çıktı: {params['result_summary']}\n\n"
            f"KURALLAR:\n"
            f"1. Paragrafı APA 7 formatında, geçmiş zaman kipiyle ve pasif yapıda yaz.\n"
            f"2. İstatistiksel yazılımı (MALI / Python / R) ve anlamlılık eşik değerini (α = 0.05) belirt.\n"
            f"3. Sadece paragrafı yaz, başka bir şey ekleme.\n"
            f"4. Mükemmel akademik Türkçe kullan."
        )

    @staticmethod
    def save_to_project(proje: dict, methods_text: str):
        """Üretilen protokolü proje verisine ekler."""
        proje.setdefault("generated_protocols", []).append({
            "text": methods_text,
            "timestamp": datetime.datetime.now().isoformat()
        })


class AbstractGenerator:
    """Projenin tüm verilerini toplayıp Darwin'e
    250 kelimelik akademik bir Abstract ürettiren sınıf."""

    @staticmethod
    def collect_project_data(proje: dict) -> str:
        """Proje verilerini (notlar, protokoller, sonuçlar) toplayıp
        LLM'e gönderilecek bağlam metnini üretir."""
        parts = []

        # Proje bilgileri
        parts.append(f"Proje Adı: {proje.get('ad', 'Bilinmiyor')}")
        uyeler = proje.get("uyeler")
        if uyeler:
            arastirmaci_metin = display_liste(uyeler)
        elif "arastirmacilar" in proje:
            ham = proje.get("arastirmacilar") or ""
            arastirmaci_metin = ", ".join(unvani_temizle(x.strip()) for x in ham.split(",") if x.strip())
        else:
            arastirmaci_metin = "Belirtilmemiş"
        parts.append(f"Araştırmacılar: {arastirmaci_metin}")

        # Lab defteri notları
        notlar = proje.get("lab_defteri", [])
        if notlar:
            parts.append("\n--- LAB DEFTERİ NOTLARI ---")
            for n in notlar[-5:]:  # Son 5 not
                parts.append(f"[{n.get('tarih','')}] {n.get('icerik','')[:200]}")

        # Prosedürler
        prosedurler = proje.get("prosedur_listesi", [])
        if prosedurler:
            parts.append("\n--- PROSEDÜRLER ---")
            for p in prosedurler[-3:]:
                ad = str(p.get("name") or p.get("ad") or "")
                icerik = str(p.get("content") or p.get("icerik") or "")
                parts.append(f"- {ad}: {icerik[:200]}")

        # Otomatik üretilmiş protokoller
        protocols = proje.get("generated_protocols", [])
        if protocols:
            parts.append("\n--- MATERYAL VE METOTLAR ---")
            for pr in protocols[-3:]:
                parts.append(pr.get("text", "")[:300])

        return "\n".join(parts)

    @staticmethod
    def build_abstract_prompt(context: str) -> str:
        """Darwin'e gönderilecek Abstract istem metnini üretir."""
        return (
            f"[SİSTEM: AKADEMİK ÖZET (ABSTRACT) ÜRETİMİ]\n"
            f"Aşağıdaki proje verilerini kullanarak tam 250 kelimelik, "
            f"yayına hazır, akademik bir 'Özet (Abstract)' yaz.\n\n"
            f"PROJE VERİLERİ:\n{context}\n\n"
            f"KURALLAR:\n"
            f"1. Amaç, Yöntem, Bulgular, Sonuç bölümlerini sırasıyla içersin.\n"
            f"2. P-değerleri, istatistiksel anlamlılık düzeyleri varsa mutlaka belirt.\n"
            f"3. Mükemmel akademik Türkçe kullan, APA 7 formatına uygun olsun.\n"
            f"4. Sadece Abstract metnini döndür, başka bir açıklama ekleme."
        )


class LaTeXExporter:
    """Proje verilerini Overleaf uyumlu .tex şablonuna dönüştüren sınıf."""

    @staticmethod
    def _escape_latex(text: str) -> str:
        """LaTeX özel karakterlerini escape eder."""
        if not text:
            return ""
        bs_placeholder = "\x00LATEXBACKSLASH\x00"
        text = str(text).replace("\\", bs_placeholder)
        specials = {
            '&': r'\&', '%': r'\%', '$': r'\$', '#': r'\#',
            '_': r'\_', '{': r'\{', '}': r'\}', '~': r'\textasciitilde{}',
            '^': r'\textasciicircum{}'
        }
        for char, replacement in specials.items():
            text = text.replace(char, replacement)
        return text.replace(bs_placeholder, r'\textbackslash{}')

    @staticmethod
    def _format_citation(text: str) -> str:
        """[@Anahtar] formatındaki atıfları \\cite{Anahtar} formatına çevirir."""
        return re.sub(r'\[@([^\]]+)\]', r'\\cite{\1}', text)

    @staticmethod
    def _resolve_authors_latex(proje: dict, user_profile: dict = None) -> str:
        """Proje üyeleri ve kullanıcı profilinden LaTeX \\author içeriğini çözümler."""
        esc = LaTeXExporter._escape_latex

        uyeler = proje.get("uyeler")
        uye_normler = set()
        if uyeler:
            for u in uyeler:
                nrm = ad_normalize(u.get("ad", ""))
                if nrm:
                    uye_normler.add(nrm)

        profil = user_profile if user_profile else {}
        profil_adi = str(profil.get("name") or "").strip()
        profil_dolu = bool(profil_adi)
        profil_var = bool(profil.get("name") or profil.get("title"))
        kendi_norm = ad_normalize(profil_adi) if profil_adi else ""
        kendi_uyede = bool(uyeler and kendi_norm and kendi_norm in uye_normler)

        authors_list = []
        eklenen_norm = set()

        if profil_var and not kendi_uyede:
            t = profil.get("title", "")
            n = profil.get("name", "Araştırmacı")
            if t.lower().strip() == "öğrenci":
                my_name = n.strip()
            else:
                my_name = f"{t} {n}".strip()

            author_line = f"{esc(my_name)}"
            if profil.get("institute"):
                author_line += f"\\\\ {esc(profil.get('institute'))}"
            if profil.get("orcid"):
                author_line += f"\\\\ ORCID: {esc(profil.get('orcid'))}"

            authors_list.append(author_line)
            if kendi_norm:
                eklenen_norm.add(kendi_norm)

        if uyeler:
            for u in uyeler:
                nrm = ad_normalize(u.get("ad", ""))
                if nrm and nrm in eklenen_norm:
                    continue
                if nrm:
                    eklenen_norm.add(nrm)
                if profil_dolu and kendi_norm and nrm == kendi_norm:
                    canli = str(profil.get("title") or "").strip()
                    ad_raw = str(u.get("ad") or "").strip()
                    if not canli or canli.lower() == "öğrenci":
                        authors_list.append(esc(ad_raw))
                    else:
                        authors_list.append(esc(f"{canli} {ad_raw}"))
                else:
                    authors_list.append(esc(latex_ad(u)))
        else:
            project_researchers = proje.get("arastirmacilar", "")
            if project_researchers:
                for r in project_researchers.split(","):
                    r = r.strip()
                    if r and r != "Ben":
                        authors_list.append(esc(r))

        if not authors_list:
            authors_list.append("Belirtilmemiş")

        return " \\and ".join(authors_list)

    @staticmethod
    def _build_full_report_sections(proje: dict) -> str:
        """Tam makale şablonunun Introduction'dan \\end{document}'a kadar gövdesini üretir."""
        esc = LaTeXExporter._escape_latex
        fmt_cite = LaTeXExporter._format_citation

        # Materyal ve Metotlar
        methods_sections = []
        for pr in proje.get("generated_protocols", []):
            methods_sections.append(esc(pr.get("text", "")))

        # Lab Defteri
        notebook_entries = []
        for n in proje.get("lab_defteri", []):
            entry = fmt_cite(esc(n.get("icerik", "")))
            notebook_entries.append(f"\\paragraph{{{esc(n.get('tarih',''))}}} {entry}")

        # Prosedürler
        procedure_entries = []
        for p in proje.get("procedures", []):
            name = esc(p.get("name", "Adsız"))
            content = fmt_cite(esc(p.get("content", "")))
            procedure_entries.append(f"\\subsection{{{name}}}\n{content}")

        # Protokol Sapmaları: deney bazlı (deney adı, sapma) çiftleri
        sapma_satirlari = []
        deneyler = proje.get("deneyler") or proje.get("experiments") or []
        for deney in deneyler:
            if not isinstance(deney, dict):
                continue
            exp_ad = esc(str(deney.get("ad") or ""))
            for s in (deney.get("sapmalar") or []):
                if not isinstance(s, dict):
                    continue
                kategori = esc(str(s.get("kategori") or ""))
                ciddiyet = esc(str(s.get("ciddiyet") or ""))
                aciklama = esc(str(s.get("aciklama") or ""))
                zaman = esc(str(s.get("zaman") or ""))
                sapma_satirlari.append(
                    f"{exp_ad} & {kategori} & {ciddiyet} & {aciklama} & {zaman} \\\\\\hline\n"
                )

        body = "\\section{Introduction}\n% Introduction text goes here.\n\n"

        if methods_sections:
            body += "\\section{Materials and Methods}\n"
            body += "\n\n".join(methods_sections) + "\n\n"

        if notebook_entries:
            body += "\\section{Experimental Observations}\n"
            body += "\n".join(notebook_entries) + "\n\n"

        if procedure_entries:
            body += "\\section{Procedures}\n"
            body += "\n".join(procedure_entries) + "\n\n"

        if sapma_satirlari:
            body += "\\section{Protokol Sapmaları (Deviations)}\n"
            body += "\\begin{table}[h!]\n"
            body += "\\begin{tabular}{|l|l|l|p{5cm}|l|}\n"
            body += "\\hline\n"
            body += "Deney & Kategori & Ciddiyet & Açıklama & Zaman \\\\\\hline\n"
            body += "".join(sapma_satirlari)
            body += "\\end{tabular}\n"
            body += "\\end{table}\n\n"

        body += """\\section{Results}
% Analysis results go here.

\\section{Discussion}
% Discussion and comparison text go here.

\\bibliographystyle{apalike}
\\bibliography{references}

\\end{document}
"""
        return body

    @staticmethod
    def export(proje: dict, output_path: str, user_profile: dict = None) -> str:
        """Proje verilerini .tex dosyasına yazar ve dosya yolunu döndürür."""
        if proje is None:
            proje = {}
        esc = LaTeXExporter._escape_latex

        title = esc(proje.get("ad", "Başlıksız Proje"))
        authors_latex = LaTeXExporter._resolve_authors_latex(proje, user_profile)
        date = esc(proje.get("baslangic", str(datetime.date.today())))

        # Abstract
        abstract_text = ""
        abstracts = proje.get("generated_abstracts", [])
        if abstracts:
            abstract_text = esc(abstracts[-1].get("text", ""))

        tex = f"""\\documentclass[12pt, a4paper]{{article}}
\\usepackage[utf8]{{inputenc}}
\\usepackage[T1]{{fontenc}}
\\usepackage{{amsmath, amssymb}}
\\usepackage{{graphicx}}
\\usepackage{{booktabs}}
\\usepackage{{natbib}}
\\usepackage{{geometry}}
\\usepackage{{hyperref}}
\\geometry{{margin=2.5cm}}

\\title{{{title}}}
\\author{{{authors_latex}}}
\\date{{{date}}}

\\begin{{document}}

\\maketitle

"""
        if abstract_text:
            tex += f"""\\begin{{abstract}}
{abstract_text}
\\end{{abstract}}

"""

        tex += LaTeXExporter._build_full_report_sections(proje)

        with open(output_path, "w", encoding="utf-8") as f:
            f.write(tex)

        return output_path

    @staticmethod
    def export_academic_abstract(
        proje: dict,
        output_path: str,
        turkish_ozet: str,
        english_abstract: str,
        keywords: list[str] = None,
        user_profile: dict = None,
        full_report: bool = False,
    ) -> str:
        """Türkçe Özet + İngilizce Abstract + Anahtar Kelimeler içeren derlenebilir .tex dosyası üretir.

        full_report=False ise yalın akademik özet belgesi,
        full_report=True ise tam makale şablonunun en üstüne yerleştirilmiş özet belgesi üretir.
        """
        if proje is None:
            proje = {}
        esc = LaTeXExporter._escape_latex

        title = esc(proje.get("ad", "Başlıksız Proje"))
        authors_latex = LaTeXExporter._resolve_authors_latex(proje, user_profile)
        date = esc(proje.get("baslangic", str(datetime.date.today())))

        tr_clean = esc((turkish_ozet or "").strip())
        en_clean = esc((english_abstract or "").strip())
        kw_items = [esc(str(k).strip()) for k in (keywords or []) if str(k).strip()]
        kw_text = ", ".join(kw_items)

        abstract_block = ""
        if tr_clean:
            abstract_block += f"\\section*{{Özet}}\n{tr_clean}\n\n"
        if en_clean:
            abstract_block += f"\\begin{{abstract}}\n{en_clean}\n\\end{{abstract}}\n\n"
        if kw_text:
            abstract_block += f"\\noindent\\textbf{{Anahtar Kelimeler / Keywords:}} {kw_text}\n\n"

        if full_report:
            tex = f"""\\documentclass[12pt, a4paper]{{article}}
\\usepackage[utf8]{{inputenc}}
\\usepackage[T1]{{fontenc}}
\\usepackage{{amsmath, amssymb}}
\\usepackage{{graphicx}}
\\usepackage{{booktabs}}
\\usepackage{{natbib}}
\\usepackage{{geometry}}
\\usepackage{{hyperref}}
\\geometry{{margin=2.5cm}}

\\title{{{title}}}
\\author{{{authors_latex}}}
\\date{{{date}}}

\\begin{{document}}

\\maketitle

{abstract_block}"""
            tex += LaTeXExporter._build_full_report_sections(proje)
        else:
            tex = f"""\\documentclass[12pt, a4paper]{{article}}
\\usepackage[utf8]{{inputenc}}
\\usepackage[T1]{{fontenc}}
\\usepackage{{amsmath, amssymb}}
\\usepackage{{geometry}}
\\usepackage{{hyperref}}
\\geometry{{margin=2.5cm}}

\\title{{{title}}}
\\author{{{authors_latex}}}
\\date{{{date}}}

\\begin{{document}}

\\maketitle

{abstract_block}\\end{{document}}
"""

        out_dir = os.path.dirname(os.path.abspath(output_path))
        if out_dir:
            os.makedirs(out_dir, exist_ok=True)

        with open(output_path, "w", encoding="utf-8") as f:
            f.write(tex)

        return output_path
