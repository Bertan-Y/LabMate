# -*- coding: utf-8 -*-
"""LabMate HTML arayuzunu calisma zamaninda moduler dosyalardan birlestirir.

Kaynaklar (ui/ altinda):
  - shell.html      : head + navbar/sidebar + placeholder'lar
  - css/theme.css   : shell'deki <link> ile yuklenir (goreli yol loader'da duzeltilir)
  - views/*.html    : <!-- @@VIEW:name@@ --> yerine acilir
  - js/*.js         : <!-- @@SCRIPTS@@ --> yerine sirayla GOMULU <script>
                      bloglari yazilir (core.js her zaman ilk; digerleri
                      sabit/sirali liste). fetch yok, dosya yukleme yok.

index.html'e DOKUNMAZ; ui/ okunamazsa (hata / klasor yok) orijinal
index.html fallback olarak geri dondurulur. Fetch yok, build adimi yok.
"""
from __future__ import annotations

import re
from pathlib import Path

_APP_ROOT = Path(__file__).resolve().parent.parent

# Yukleme sirasi: core.js ilk, ardindan sabit alfabetik liste.
JS_ORDER = (
    "core.js",
    "audit.js",
    "ayarlar.js",
    "chat.js",
    "dashboard.js",
    "deneyler.js",
    "envanter.js",
    "files.js",
    "lab-defteri.js",
    "modals.js",
    "ornekler.js",
    "ozet.js",
    "prosedurler.js",
    "yapilacaklar.js",
)

_VIEW_RE = re.compile(r"[ \t]*<!--\s*@@VIEW:([A-Za-z0-9_\-]+)@@\s*-->")


def _fallback_html() -> str:
    """ui/ okunamazsa orijinal tek-dosya index.html (fallback)."""
    try:
        return (_APP_ROOT / "index.html").read_text(encoding="utf-8")
    except Exception:
        return (
            "<!DOCTYPE html>\n<html lang=\"tr\"><head><meta charset=\"UTF-8\">"
            "<title>LabMate</title></head>"
            "<body>LabMate arayuzu yuklenemedi.</body></html>\n"
        )


def build_index_html(ui_dir=None) -> str:
    """ui/ modullerinden tek HTML string'i uretir; hata olursa index.html fallback."""
    try:
        ui = Path(ui_dir) if ui_dir is not None else (_APP_ROOT / "ui")
        html = (ui / "shell.html").read_text(encoding="utf-8")

        # 1) View placeholder'lari (leading indent ile birlikte; dosya sonundaki
        #    fazla newline kirpilir ki orijinal satir yapisi korunsun)
        def _view(match: "re.Match[str]") -> str:
            name = match.group(1)
            return (ui / "views" / (name + ".html")).read_text(encoding="utf-8").rstrip("\n")

        html = _VIEW_RE.sub(_view, html)

        # 2) Script placeholder'i -> sirayla GOMULU <script> bloglari (core.js ilk)
        #    (inline: fetch yok, dosya yukleme yok, calisma zamaninda dogrudan birlestirme)
        js_dir = ui / "js"
        names = [n for n in JS_ORDER if (js_dir / n).is_file()]
        # listede olmayan ekstra .js dosyalari alfabetik sona
        extras = sorted(p.name for p in js_dir.glob("*.js") if p.name not in JS_ORDER)
        if not names:
            raise FileNotFoundError("ui/js/*.js bulunamadi: %s" % js_dir)
        parts = []
        for n in (names + extras):
            src = (js_dir / n).read_text(encoding="utf-8")
            if "</script" in src.lower():
                raise RuntimeError("script icinde </script> var: %s" % n)
            parts.append(
                '    <!-- %s -->\n    <script>\n%s\n    </script>'
                % (n, src.rstrip("\n"))
            )
        tags = "\n".join(parts)
        # placeholder + onceki girinti birlikte degistirilir
        if not re.search(r"[ \t]*<!--\s*@@SCRIPTS@@\s*-->", html):
            raise RuntimeError("shell.html icinde <!-- @@SCRIPTS@@ --> yok")
        html = re.sub(r"[ \t]*<!--\s*@@SCRIPTS@@\s*-->", lambda _m: tags, html)

        # Yer tutucu kalmissa hata say (sessiz bozuk UI istemiyoruz)
        leftover = _VIEW_RE.search(html) or ("@@SCRIPTS@@" in html)
        if leftover:
            raise RuntimeError("birlesmemis placeholder kaldi")
        return html
    except Exception:
        return _fallback_html()


__all__ = ["build_index_html", "JS_ORDER"]
