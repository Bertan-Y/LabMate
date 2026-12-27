# -*- coding: utf-8 -*-
import hashlib
import importlib as _importlib
import math
import random

_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

from PyQt5.QtCore import QPointF
from PyQt5.QtGui import QFontMetricsF, QLinearGradient, QRadialGradient

from core import petri_logic as _petri_logic
from core import theme as _theme

def _tema_renk(anahtar, alpha=None):
    """Tema paletinden hex rengi QColor'a çevirir (LIGHT/DARK'ta okunur)."""
    c = QColor(_theme._CURRENT_THEME.get(anahtar, "#888888"))
    if alpha is not None:
        c.setAlpha(alpha)
    return c

class LabTubeWidget(QWidget):
    def __init__(self, parent=None):
        super().__init__(parent); self.setMinimumSize(64, 200); self.layers = []
    def set_layers(self, layers): self.layers = layers; self.update()
    def paintEvent(self, event):
        p = QPainter(self); p.setRenderHint(QPainter.Antialiasing)
        w, h = self.width(), self.height(); sx, sy = lambda x: x/64.0*w, lambda y: y/200.0*h
        path = QPainterPath(); path.moveTo(sx(14), sy(10)); path.lineTo(sx(14), sy(145)); path.lineTo(sx(32), sy(185))
        path.lineTo(sx(50), sy(145)); path.lineTo(sx(50), sy(10)); path.closeSubpath()
        p.save(); p.setClipPath(path)
        y_bot = sy(182)
        for lay in self.layers:
            lh = (lay.get("percent",0)/100.0)*(sy(182)-sy(10))
            if lh<=0: continue
            y_top = y_bot - lh; c = QColor(lay.get("color","#3498db")); c.setAlpha(200)
            p.setBrush(QBrush(c)); p.setPen(Qt.NoPen)
            p.drawRect(QRectF(sx(14), y_top, sx(36), y_bot-y_top))
            y_bot = y_top
        p.restore()
        pen = QPen(_tema_renk("accent", 140), sx(1.6)); p.setPen(pen); p.setBrush(Qt.NoBrush); p.drawPath(path)
        p.setBrush(QBrush(_tema_renk("text", 50))); p.setPen(Qt.NoPen)
        p.drawRoundedRect(QRectF(sx(17), sy(14), sx(5), sy(130)), sx(2.5), sx(2.5))

class LabBottleWidget(QWidget):
    def __init__(self, parent=None):
        super().__init__(parent); self.setMinimumSize(110, 200); self.layers = []
    def set_layers(self, layers): self.layers = layers; self.update()
    def paintEvent(self, event):
        p = QPainter(self); p.setRenderHint(QPainter.Antialiasing)
        w, h = self.width(), self.height(); sx, sy = lambda x: x/110.0*w, lambda y: y/200.0*h
        body = QPainterPath(); body.moveTo(sx(38), sy(28)); body.quadTo(sx(32), sy(38), sx(28), sy(52))
        body.lineTo(sx(18), sy(52)); body.cubicTo(sx(12), sy(52), sx(12), sy(52), sx(12), sy(58))
        body.lineTo(sx(12), sy(178)); body.cubicTo(sx(12), sy(188), sx(12), sy(188), sx(22), sy(188))
        body.lineTo(sx(88), sy(188)); body.cubicTo(sx(98), sy(188), sx(98), sy(188), sx(98), sy(178))
        body.lineTo(sx(98), sy(58)); body.cubicTo(sx(98), sy(52), sx(98), sy(52), sx(92), sy(52))
        body.lineTo(sx(82), sy(52)); body.quadTo(sx(78), sy(38), sx(72), sy(28)); body.closeSubpath()
        neck = QPainterPath(); neck.moveTo(sx(38), sy(28)); neck.quadTo(sx(34), sy(36), sx(30), sy(50))
        neck.lineTo(sx(80), sy(50)); neck.quadTo(sx(76), sy(36), sx(72), sy(28)); neck.closeSubpath()
        p.save(); p.setClipPath(body)
        y_bot = sy(188); full_h = sy(188) - sy(52)
        for lay in self.layers:
            lh = (lay.get("percent",0)/100.0)*full_h;
            if lh<=0: continue
            y_top = y_bot - lh; c = QColor(lay.get("color","#3498db")); c.setAlpha(200)
            p.setBrush(QBrush(c)); p.setPen(Qt.NoPen)
            p.drawRect(QRectF(sx(12), y_top, sx(86), y_bot-y_top))
            y_bot = y_top
        p.restore()
        pen = QPen(_tema_renk("accent", 140), sx(1.6)); p.setPen(pen); p.setBrush(Qt.NoBrush)
        p.drawPath(body); p.drawPath(neck)
        p.setBrush(QBrush(_tema_renk("text", 50))); p.setPen(Qt.NoPen)
        p.drawRoundedRect(QRectF(sx(17), sy(56), sx(7), sy(110)), sx(3), sx(3))

class MicroplateWidget(QWidget):
    def __init__(self, parent=None):
        super().__init__(parent); self.setMinimumSize(320, 220); self.wells = {}; self.format = 96
    def set_data(self, format_num, wells): self.format = format_num; self.wells = wells; self.update()
    def paintEvent(self, event):
        p = QPainter(self); p.setRenderHint(QPainter.Antialiasing)
        w, h = self.width(), self.height()
        # Zemin/kenar renkleri sabit karanlık yerine tema paletinden (LIGHT'ta da okunur)
        p.setBrush(QBrush(_tema_renk("bg4"))); p.setPen(QPen(_tema_renk("border2"), 2))
        p.drawRoundedRect(QRectF(5, 5, w-10, h-10), 12, 12)
        r_c, c_c = {12: (3,4), 24: (4,6), 48: (6,8)}.get(self.format, (8,12))
        r = min(w/(c_c+1), h/(r_c+1)) / 2.2
        for row in range(r_c):
            for col in range(c_c):
                cx, cy = 30 + col*(w-50)/max(1, c_c-1), 30 + row*(h-50)/max(1, r_c-1)
                well_id = f"{chr(65+row)}{col+1}"; state = self.wells.get(well_id, {"color": "#1c2128", "filled": 0})
                c = QColor(state["color"]) if state["filled"]>0 else _tema_renk("bg3")
                p.setBrush(QBrush(c)); p.setPen(QPen(_tema_renk("border"), 1))
                p.drawEllipse(QRectF(cx-r, cy-r, r*2, r*2))


def besiyeri_zemini(media_name: str) -> tuple:
    """Besiyeri adına göre (merkez_renk, kenar_renk, meniskus_tonu) QColor üçlüsü döndürür."""
    ad = (media_name or "").strip().lower()
    if any(k in ad for k in ("kan", "blood", "bap")):
        return QColor("#A8202C"), QColor("#6E0F18"), QColor("#DF6A74")
    if any(k in ad for k in ("çikolata", "cikolata", "choc")):
        return QColor("#7A452C"), QColor("#4A2617"), QColor("#B07659")
    if any(k in ad for k in ("emb", "eosin", "levine")):
        return QColor("#682845"), QColor("#3E1428"), QColor("#A65B7C")
    if any(k in ad for k in ("macconkey", "mac")):
        return QColor("#C2526E"), QColor("#8B2F48"), QColor("#E58FA5")
    if "xld" in ad:
        return QColor("#CF5240"), QColor("#982E22"), QColor("#EE8F80")
    if any(k in ad for k in ("cetrimide", "setrimid")):
        return QColor("#CFE0BD"), QColor("#9EB58D"), QColor("#E8F2DC")
    if any(k in ad for k in ("sabouraud", "sda", "pda", "potato", "dextrose")):
        return QColor("#F2E6BE"), QColor("#D1BE89"), QColor("#FBF5DF")
    if any(k in ad for k in ("lb", "nutrient", "muller", "mueller", "mh", "tsa", "tryptic", "soy", "agar")):
        return QColor("#EAD89F"), QColor("#C6AE69"), QColor("#F7ECC6")
    return QColor("#E4D39D"), QColor("#C2AC6E"), QColor("#F5E8C0")


def koloni_rengi(media_name: str) -> tuple:
    """Besiyeri adına göre (ana_koloni_rengi, parlama_rengi) QColor ikilisi döndürür."""
    ad = (media_name or "").strip().lower()
    if any(k in ad for k in ("kan", "blood", "bap")):
        return QColor("#EAE4D7"), QColor("#FFFDF8")
    if any(k in ad for k in ("çikolata", "cikolata", "choc")):
        return QColor("#DFDAD0"), QColor("#FAF8F2")
    if any(k in ad for k in ("emb", "eosin", "levine")):
        return QColor("#298856"), QColor("#76E8AF")
    if any(k in ad for k in ("macconkey", "mac")):
        return QColor("#D83586"), QColor("#FBC2DF")
    if "xld" in ad:
        return QColor("#EAB308"), QColor("#FEF08A")
    if any(k in ad for k in ("cetrimide", "setrimid")):
        return QColor("#12B886"), QColor("#74EBC3")
    if any(k in ad for k in ("sabouraud", "sda", "pda", "potato", "dextrose")):
        return QColor("#F5F7FA"), QColor("#FFFFFF")
    return QColor("#F2E9CF"), QColor("#FFFDF5")


class PetriDishWidget(QWidget):
    """Organik, 3D gerçekçi laboratuvar illüstrasyonlu etkileşimli petri kabı widget'ı."""

    elementClicked = pyqtSignal(dict)
    petriClicked = pyqtSignal()

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setMinimumSize(200, 200)
        self._petri = {}
        self._now_ms = None
        self._growth_override = None
        self._hit_elements = []
        self._dish_center = QPointF(0.0, 0.0)
        self._dish_radius = 0.0

    def sizeHint(self):
        return QSize(280, 280)

    def set_petri(self, petri: dict, now_ms: int | None = None, growth_override: float | None = None):
        """Görüntülenecek petri verisini ayarlar ve widget'ı yeniden çizer."""
        self._petri = dict(petri) if petri else {}
        self._now_ms = now_ms
        if growth_override is None:
            self._growth_override = None
        else:
            self._growth_override = max(0.0, min(1.0, float(growth_override)))
        self.update()

    def set_growth_override(self, value: float | None):
        """Önizleme veya animasyon için büyüme seviyesini (0.0..1.0) geçersiz kılar."""
        if value is None:
            self._growth_override = None
        else:
            self._growth_override = max(0.0, min(1.0, float(value)))
        self.update()

    def mousePressEvent(self, event):
        if event.button() == Qt.LeftButton:
            px, py = float(event.x()), float(event.y())
            best_elem = None
            best_dist = float("inf")
            for ex, ey, hit_r, elem in self._hit_elements:
                d = math.hypot(px - ex, py - ey)
                if d <= hit_r and d < best_dist:
                    best_dist = d
                    best_elem = elem
            if best_elem is not None:
                self.elementClicked.emit(dict(best_elem))
                event.accept()
                return
            dx = px - self._dish_center.x()
            dy = py - self._dish_center.y()
            if self._dish_radius > 0.0 and (dx * dx + dy * dy) <= (self._dish_radius * 1.02) ** 2:
                self.petriClicked.emit()
                event.accept()
                return
        super().mousePressEvent(event)

    @staticmethod
    def _rng_for_petri(petri: dict) -> random.Random:
        seed_raw = str(petri.get("id") or petri.get("code") or "P1")
        digest = hashlib.md5(seed_raw.encode("utf-8")).hexdigest()
        return random.Random(int(digest[:12], 16))

    @staticmethod
    def _agar_gradient(cx: float, cy: float, agar_r: float, center_c: QColor, edge_c: QColor) -> QRadialGradient:
        focal = QPointF(cx - agar_r * 0.18, cy - agar_r * 0.18)
        grad = QRadialGradient(QPointF(cx, cy), agar_r, focal)
        bright = QColor(center_c).lighter(110)
        grad.setColorAt(0.0, bright)
        grad.setColorAt(0.55, center_c)
        grad.setColorAt(0.88, edge_c)
        grad.setColorAt(1.0, QColor(edge_c).darker(118))
        return grad

    @staticmethod
    def _draw_colony(
        p: QPainter,
        x: float,
        y: float,
        r: float,
        base_c: QColor,
        hi_c: QColor,
        embedded: bool = False,
        alpha_scale: float = 1.0,
    ):
        if r <= 0.35 or alpha_scale <= 0.01:
            return
        a_scale = max(0.0, min(1.0, alpha_scale))

        if embedded:
            # Agar içi yarı-saydam derin koloni
            halo = QColor(base_c)
            halo.setAlpha(int(45 * a_scale))
            p.setPen(Qt.NoPen)
            p.setBrush(QBrush(halo))
            p.drawEllipse(QPointF(x, y), r * 1.25, r * 1.25)

            emb_grad = QRadialGradient(QPointF(x, y), r, QPointF(x - r * 0.2, y - r * 0.2))
            c0 = QColor(hi_c)
            c0.setAlpha(int(120 * a_scale))
            c1 = QColor(base_c)
            c1.setAlpha(int(85 * a_scale))
            c2 = QColor(base_c).darker(115)
            c2.setAlpha(int(20 * a_scale))
            emb_grad.setColorAt(0.0, c0)
            emb_grad.setColorAt(0.65, c1)
            emb_grad.setColorAt(1.0, c2)
            p.setBrush(QBrush(emb_grad))
            p.drawEllipse(QPointF(x, y), r, r)
            return

        p.setPen(Qt.NoPen)
        # Hafif agar kenar halesi
        halo_c = QColor(base_c)
        halo_c.setAlpha(int(28 * a_scale))
        p.setBrush(QBrush(halo_c))
        p.drawEllipse(QPointF(x, y), r * 1.18, r * 1.18)

        # Yumuşak alt-sağ düşme gölgesi
        shadow_c = QColor(12, 16, 24, int(68 * a_scale))
        p.setBrush(QBrush(shadow_c))
        p.drawEllipse(QPointF(x + r * 0.16, y + r * 0.20), r * 1.04, r * 1.04)

        # 3D kubbeli radial gradyan
        focal = QPointF(x - r * 0.30, y - r * 0.30)
        dome = QRadialGradient(QPointF(x, y), r, focal)
        c_hi = QColor(hi_c)
        c_hi.setAlpha(int(245 * a_scale))
        c_mid = QColor(base_c)
        c_mid.setAlpha(int(235 * a_scale))
        c_rim = QColor(base_c).darker(126)
        c_rim.setAlpha(int(220 * a_scale))
        dome.setColorAt(0.0, c_hi)
        dome.setColorAt(0.55, c_mid)
        dome.setColorAt(1.0, c_rim)
        p.setBrush(QBrush(dome))
        p.drawEllipse(QPointF(x, y), r, r)

        # Üst-sol speküler parlama noktası
        if r >= 1.6:
            spec_c = QColor(255, 255, 255, int(175 * a_scale))
            p.setBrush(QBrush(spec_c))
            p.drawEllipse(QPointF(x - r * 0.32, y - r * 0.32), r * 0.25, r * 0.20)

    def _draw_wet_trace(self, p: QPainter, cx: float, cy: float, agar_r: float, ino_type: str, rng: random.Random):
        """PREPARED aşamasında (growth <= 0.01) soluk ıslak ekim izi çizer."""
        wet_pen = QPen(QColor(255, 255, 255, 26), max(1.6, agar_r * 0.022), Qt.SolidLine, Qt.RoundCap, Qt.RoundJoin)
        p.setPen(wet_pen)
        p.setBrush(Qt.NoBrush)
        if ino_type == "SPOT":
            for _ in range(4):
                ang = rng.uniform(0, math.tau)
                dist = rng.uniform(0.18, 0.58) * agar_r
                p.setBrush(QBrush(QColor(255, 255, 255, 20)))
                p.drawEllipse(QPointF(cx + math.cos(ang) * dist, cy + math.sin(ang) * dist), agar_r * 0.09, agar_r * 0.09)
        elif ino_type == "STAB":
            p.drawEllipse(QPointF(cx, cy), agar_r * 0.04, agar_r * 0.04)
        else:
            path = QPainterPath()
            path.moveTo(cx - agar_r * 0.45, cy - agar_r * 0.35)
            path.cubicTo(
                cx - agar_r * 0.1, cy - agar_r * 0.62,
                cx + agar_r * 0.35, cy - agar_r * 0.20,
                cx + agar_r * 0.15, cy + agar_r * 0.28,
            )
            p.drawPath(path)

    def _draw_inoculation_pattern(
        self,
        p: QPainter,
        cx: float,
        cy: float,
        agar_r: float,
        ino_type: str,
        status: str,
        growth: float,
        base_c: QColor,
        hi_c: QColor,
        rng: random.Random,
        stab_count: int,
    ):
        if growth <= 0.01:
            self._draw_wet_trace(p, cx, cy, agar_r, ino_type, rng)
            return

        g = max(0.02, min(1.0, growth))
        rot = rng.uniform(0, math.tau)

        def pt(r_norm: float, angle_rad: float) -> QPointF:
            a = angle_rad + rot
            return QPointF(cx + math.cos(a) * agar_r * r_norm, cy + math.sin(a) * agar_r * r_norm)

        if ino_type in ("DENSE_LAWN", "WELL_DIFFUSION"):
            # Kadifemsi radial gradient bakteri halısı
            lawn_c = QColor(base_c)
            lawn_c.setAlpha(int(175 * g))
            edge_c = QColor(base_c).darker(112)
            edge_c.setAlpha(int(130 * g))
            carpet = QRadialGradient(QPointF(cx, cy), agar_r * 0.96, QPointF(cx - agar_r * 0.15, cy - agar_r * 0.15))
            carpet.setColorAt(0.0, lawn_c)
            carpet.setColorAt(0.82, edge_c)
            carpet.setColorAt(1.0, QColor(base_c.red(), base_c.green(), base_c.blue(), 0))
            p.setPen(Qt.NoPen)
            p.setBrush(QBrush(carpet))
            p.drawEllipse(QPointF(cx, cy), agar_r * 0.96, agar_r * 0.96)

            # İnce yarı-saydam kavisli eküvyon/fırça dokusu (mekanik ızgara yok)
            stroke_c = QColor(hi_c)
            stroke_c.setAlpha(int(34 * g))
            p.setPen(QPen(stroke_c, max(1.2, agar_r * 0.035), Qt.SolidLine, Qt.RoundCap))
            p.setBrush(Qt.NoBrush)
            for i in range(14):
                a0 = rng.uniform(0, math.tau)
                r0 = rng.uniform(0.10, 0.78)
                p0 = pt(r0, a0)
                p1 = pt(min(0.88, r0 + rng.uniform(-0.18, 0.18)), a0 + rng.uniform(0.4, 1.1))
                ctrl = pt(min(0.90, r0 + 0.12), a0 + 0.5)
                arc = QPainterPath(p0)
                arc.quadTo(ctrl, p1)
                p.drawPath(arc)
            return

        if ino_type == "STREAK":
            # 1. Kadran: yumuşak kenarlı yoğun confluent çim
            q1_c = QColor(base_c)
            q1_c.setAlpha(int(180 * g))
            q1_soft = QColor(hi_c)
            q1_soft.setAlpha(int(110 * g))
            p.setBrush(Qt.NoBrush)
            for idx in range(7):
                t = idx / 6.0
                p0 = pt(0.76 - t * 0.08, -2.55 + t * 0.12)
                p1 = pt(0.54 + t * 0.06, -1.35 + t * 0.08)
                c1 = pt(0.82, -2.15 + t * 0.08)
                c2 = pt(0.78, -1.65 + t * 0.08)
                path = QPainterPath(p0)
                path.cubicTo(c1, c2, p1)
                p.setPen(QPen(q1_c, max(4.0, agar_r * 0.085), Qt.SolidLine, Qt.RoundCap))
                p.drawPath(path)
                p.setPen(QPen(q1_soft, max(2.0, agar_r * 0.038), Qt.SolidLine, Qt.RoundCap))
                p.drawPath(path)

            # 2. ve 3. Kadranlar: incelen kavisli öze yayları + mikro koloniler
            for quad_idx, (a_start, a_end, num_arcs, col_size) in enumerate((
                (-1.28, -0.05, 5, 0.022),
                (0.05, 1.35, 5, 0.026),
            )):
                if g < 0.12 + quad_idx * 0.15:
                    continue
                arc_alpha = int((145 - quad_idx * 38) * g)
                arc_c = QColor(base_c)
                arc_c.setAlpha(max(18, arc_alpha))
                w_px = max(1.2, agar_r * (0.032 - quad_idx * 0.009))
                for i in range(num_arcs):
                    frac = i / max(1, num_arcs - 1)
                    r_outer = 0.78 - frac * 0.10
                    p0 = pt(r_outer * (0.65 + frac * 0.28), a_start + frac * 0.15)
                    p1 = pt(r_outer * (0.72 + frac * 0.22), a_end - frac * 0.12)
                    ctrl = pt(min(0.88, r_outer + 0.10), (a_start + a_end) * 0.5)
                    path = QPainterPath(p0)
                    path.quadTo(ctrl, p1)
                    p.setPen(QPen(arc_c, w_px, Qt.SolidLine, Qt.RoundCap))
                    p.setBrush(Qt.NoBrush)
                    p.drawPath(path)

                    # Yay boyunca mikro koloniler
                    steps = 5 + quad_idx * 2
                    for s in range(steps):
                        st = rng.uniform(0.12, 0.92)
                        pos = path.pointAtPercent(st)
                        jx = rng.uniform(-agar_r * 0.02, agar_r * 0.02)
                        jy = rng.uniform(-agar_r * 0.02, agar_r * 0.02)
                        cr = max(1.1, agar_r * col_size * rng.uniform(0.7, 1.25) * (0.45 + 0.55 * g))
                        self._draw_colony(p, pos.x() + jx, pos.y() + jy, cr, base_c, hi_c, alpha_scale=0.85 * g)

            # 4. Kadran: 3D kubbeli izole koloniler
            if g >= 0.22:
                tail_c = QColor(base_c)
                tail_c.setAlpha(int(65 * g))
                p.setPen(QPen(tail_c, max(0.9, agar_r * 0.012), Qt.SolidLine, Qt.RoundCap))
                p.setBrush(Qt.NoBrush)
                for i in range(4):
                    a0 = 1.45 + i * 0.24
                    p0 = pt(0.55 + i * 0.05, a0)
                    p1 = pt(0.35 + i * 0.08, a0 + 0.52)
                    ctrl = pt(0.68, a0 + 0.28)
                    tail = QPainterPath(p0)
                    tail.quadTo(ctrl, p1)
                    p.drawPath(tail)
                    for _ in range(rng.randint(2, 4)):
                        pos = tail.pointAtPercent(rng.uniform(0.15, 0.95))
                        cr = max(1.8, agar_r * rng.uniform(0.032, 0.055) * (0.4 + 0.6 * g))
                        self._draw_colony(
                            p,
                            pos.x() + rng.uniform(-agar_r * 0.03, agar_r * 0.03),
                            pos.y() + rng.uniform(-agar_r * 0.03, agar_r * 0.03),
                            cr,
                            base_c,
                            hi_c,
                            alpha_scale=g,
                        )
            return

        if ino_type == "SPREAD":
            # Organik yayıcı izleri + dağılmış 3D kubbeli koloniler
            arc_c = QColor(hi_c)
            arc_c.setAlpha(int(36 * g))
            p.setPen(QPen(arc_c, max(1.2, agar_r * 0.025), Qt.SolidLine, Qt.RoundCap))
            p.setBrush(Qt.NoBrush)
            for i in range(5):
                a0 = i * (math.tau / 5.0)
                path = QPainterPath(pt(0.25, a0))
                path.quadTo(pt(0.75, a0 + 0.55), pt(0.62, a0 + 1.15))
                p.drawPath(path)

            count = int(26 + 24 * g)
            for _ in range(count):
                r_n = math.sqrt(rng.uniform(0.02, 0.80))
                ang = rng.uniform(0, math.tau)
                pos = pt(r_n, ang)
                cr = max(1.6, agar_r * rng.uniform(0.026, 0.052) * (0.45 + 0.55 * g))
                self._draw_colony(p, pos.x(), pos.y(), cr, base_c, hi_c, alpha_scale=g)
            return

        if ino_type == "POUR":
            # Derin gömülü koloniler + yüzey kubbeli koloniler
            deep_count = int(22 + 22 * g)
            for _ in range(deep_count):
                r_n = math.sqrt(rng.uniform(0.01, 0.82))
                pos = pt(r_n, rng.uniform(0, math.tau))
                cr = max(1.4, agar_r * rng.uniform(0.020, 0.040) * (0.4 + 0.6 * g))
                self._draw_colony(p, pos.x(), pos.y(), cr, base_c, hi_c, embedded=True, alpha_scale=g)

            surf_count = int(12 + 12 * g)
            for _ in range(surf_count):
                r_n = math.sqrt(rng.uniform(0.02, 0.78))
                pos = pt(r_n, rng.uniform(0, math.tau))
                cr = max(1.8, agar_r * rng.uniform(0.028, 0.050) * (0.45 + 0.55 * g))
                self._draw_colony(p, pos.x(), pos.y(), cr, base_c, hi_c, embedded=False, alpha_scale=g)
            return

        if ino_type == "SPOT":
            spots = 4
            for i in range(spots):
                ang = i * (math.tau / spots) + rng.uniform(-0.2, 0.2)
                dist = rng.uniform(0.32, 0.52)
                sc = pt(dist, ang)
                sr = max(4.0, agar_r * rng.uniform(0.11, 0.15) * (0.5 + 0.5 * g))
                spot_grad = QRadialGradient(sc, sr, QPointF(sc.x() - sr * 0.25, sc.y() - sr * 0.25))
                c_in = QColor(hi_c)
                c_in.setAlpha(int(195 * g))
                c_out = QColor(base_c)
                c_out.setAlpha(int(215 * g))
                spot_grad.setColorAt(0.0, c_in)
                spot_grad.setColorAt(0.75, c_out)
                spot_grad.setColorAt(1.0, QColor(base_c.red(), base_c.green(), base_c.blue(), int(40 * g)))
                p.setPen(Qt.NoPen)
                p.setBrush(QBrush(spot_grad))
                p.drawEllipse(sc, sr, sr * rng.uniform(0.92, 1.06))
                for _ in range(4):
                    ca = rng.uniform(0, math.tau)
                    cd = rng.uniform(0.0, sr * 0.6)
                    self._draw_colony(
                        p,
                        sc.x() + math.cos(ca) * cd,
                        sc.y() + math.sin(ca) * cd,
                        max(1.2, sr * 0.16),
                        base_c,
                        hi_c,
                        alpha_scale=g,
                    )
            return

        if ino_type == "STAB":
            n_stabs = max(1, min(5, int(stab_count)))
            centers = [QPointF(cx, cy)] if n_stabs == 1 else [
                pt(0.42, i * (math.tau / n_stabs)) for i in range(n_stabs)
            ]
            for sc in centers:
                halo_r = agar_r * 0.16 * (0.5 + 0.5 * g)
                halo_g = QRadialGradient(sc, halo_r)
                hc0 = QColor(base_c)
                hc0.setAlpha(int(165 * g))
                hc1 = QColor(base_c)
                hc1.setAlpha(0)
                halo_g.setColorAt(0.0, hc0)
                halo_g.setColorAt(1.0, hc1)
                p.setPen(Qt.NoPen)
                p.setBrush(QBrush(halo_g))
                p.drawEllipse(sc, halo_r, halo_r)
                # Merkez delme krateri
                crater_r = max(2.2, agar_r * 0.042)
                p.setBrush(QBrush(QColor(15, 20, 28, int(110 * g))))
                p.drawEllipse(sc, crater_r, crater_r)
                p.setPen(QPen(QColor(hi_c.red(), hi_c.green(), hi_c.blue(), int(200 * g)), max(1.2, crater_r * 0.35)))
                p.setBrush(Qt.NoBrush)
                p.drawEllipse(sc, crater_r * 1.15, crater_r * 1.15)
            return

        # SPLASH / OTHER: organik Bézier sıçrama kolları ve damlalar
        arms = 6
        for i in range(arms):
            a0 = i * (math.tau / arms) + rng.uniform(-0.25, 0.25)
            p0 = pt(rng.uniform(0.05, 0.18), a0)
            p1 = pt(rng.uniform(0.45, 0.80), a0 + rng.uniform(-0.35, 0.35))
            c1 = pt(0.38, a0 - 0.25)
            c2 = pt(0.58, a0 + 0.25)
            arm = QPainterPath(p0)
            arm.cubicTo(c1, c2, p1)
            arm_c = QColor(base_c)
            arm_c.setAlpha(int(130 * g))
            p.setPen(QPen(arm_c, max(1.5, agar_r * 0.028), Qt.SolidLine, Qt.RoundCap))
            p.setBrush(Qt.NoBrush)
            p.drawPath(arm)
            for _ in range(4):
                pos = arm.pointAtPercent(rng.uniform(0.1, 1.0))
                cr = max(1.5, agar_r * rng.uniform(0.025, 0.05) * (0.4 + 0.6 * g))
                self._draw_colony(p, pos.x(), pos.y(), cr, base_c, hi_c, alpha_scale=g)

    def _draw_contamination(self, p: QPainter, cx: float, cy: float, agar_r: float, rng: random.Random):
        """CONTAMINATED durumunda dallanan küf hifleri (miselyum) ve yabancı pigment kümesi çizer."""
        origin_a = rng.uniform(0, math.tau)
        ox = cx + math.cos(origin_a) * agar_r * 0.32
        oy = cy + math.sin(origin_a) * agar_r * 0.32

        # Yabancı küf pigment kümesi (bulanık zeytin-yeşil / gri-mavi)
        pigment_r = agar_r * 0.34
        pig_g = QRadialGradient(QPointF(ox, oy), pigment_r)
        pig_g.setColorAt(0.0, QColor(115, 138, 108, 170))
        pig_g.setColorAt(0.55, QColor(185, 198, 178, 115))
        pig_g.setColorAt(1.0, QColor(220, 226, 214, 0))
        p.setPen(Qt.NoPen)
        p.setBrush(QBrush(pig_g))
        p.drawEllipse(QPointF(ox, oy), pigment_r, pigment_r)

        # Dallanan hifler
        hypha_c = QColor(242, 245, 240, 175)
        p.setBrush(Qt.NoBrush)
        for i in range(9):
            a = origin_a + (i / 9.0) * math.tau + rng.uniform(-0.2, 0.2)
            length = agar_r * rng.uniform(0.24, 0.48)
            ex = ox + math.cos(a) * length
            ey = oy + math.sin(a) * length
            ctrl_a = a + rng.uniform(-0.45, 0.45)
            mx = ox + math.cos(ctrl_a) * (length * 0.55)
            my = oy + math.sin(ctrl_a) * (length * 0.55)
            path = QPainterPath(QPointF(ox, oy))
            path.quadTo(QPointF(mx, my), QPointF(ex, ey))
            p.setPen(QPen(hypha_c, max(1.1, agar_r * 0.015), Qt.SolidLine, Qt.RoundCap))
            p.drawPath(path)
            # Yan dal
            sub_a = a + rng.choice((-0.55, 0.55))
            sub_len = length * 0.42
            sub_path = QPainterPath(QPointF(mx, my))
            sub_path.lineTo(mx + math.cos(sub_a) * sub_len, my + math.sin(sub_a) * sub_len)
            p.setPen(QPen(QColor(242, 245, 240, 130), max(0.8, agar_r * 0.010), Qt.SolidLine, Qt.RoundCap))
            p.drawPath(sub_path)

    def _draw_elements_and_zones(
        self,
        p: QPainter,
        cx: float,
        cy: float,
        agar_r: float,
        agar_grad: QRadialGradient,
        status: str,
        colony_base_c: QColor,
    ):
        self._hit_elements = []
        wells = self._petri.get("agar_wells") or []
        discs = self._petri.get("antibiotic_discs") or []
        layout = _petri_logic.yerlesim_hesapla(wells, discs)
        if not layout:
            return

        # 1. İnhibisyon zonları (berrak agarı ortaya çıkarır + kenar kabartısı)
        for item in layout:
            ex = cx + _petri_logic.mm_to_px(item["x_mm"], agar_r)
            ey = cy + _petri_logic.mm_to_px(item["y_mm"], agar_r)
            zone_mm = item.get("zone_mm")
            if zone_mm is not None and zone_mm > 0:
                zone_r = _petri_logic.mm_to_px(zone_mm * 0.5, agar_r)
                p.save()
                zone_clip = QPainterPath()
                zone_clip.addEllipse(QPointF(ex, ey), zone_r, zone_r)
                p.setClipPath(zone_clip, Qt.IntersectClip)
                p.setPen(Qt.NoPen)
                p.setBrush(QBrush(agar_grad))
                p.drawEllipse(QPointF(cx, cy), agar_r, agar_r)
                p.restore()

                # İnhibisyon zonu dış kenarında ince bakteriyel çim kabartısı
                ridge_c = QColor(colony_base_c)
                ridge_c.setAlpha(150)
                p.setPen(QPen(ridge_c, max(1.2, agar_r * 0.016)))
                p.setBrush(Qt.NoBrush)
                p.drawEllipse(QPointF(ex, ey), zone_r, zone_r)

        # 2. Diskler, kuyucuklar ve ölçüm rozetleri
        for item in layout:
            ex = cx + _petri_logic.mm_to_px(item["x_mm"], agar_r)
            ey = cy + _petri_logic.mm_to_px(item["y_mm"], agar_r)
            elem_r = max(6.5, _petri_logic.mm_to_px(item["diameter_mm"] * 0.5, agar_r))
            zone_mm = item.get("zone_mm")
            is_well = bool(item.get("is_well"))
            code = str(item.get("code") or "")

            self._hit_elements.append((ex, ey, max(elem_r * 1.35, 14.0), item))

            # COMPLETED ve ölçülmemişse kesik çizgili ölçüm bekliyor halkası
            if status == "COMPLETED" and zone_mm is None:
                wait_pen = QPen(_tema_renk("warn", 210), max(1.4, agar_r * 0.014), Qt.DashLine)
                p.setPen(wait_pen)
                p.setBrush(Qt.NoBrush)
                p.drawEllipse(QPointF(ex, ey), elem_r + 5.0, elem_r + 5.0)

            if is_well:
                # Agar kuyucuğu: oyuk derinlik gradyanı + sıvı menisküsü
                well_g = QRadialGradient(QPointF(ex, ey), elem_r, QPointF(ex + elem_r * 0.25, ey + elem_r * 0.25))
                well_g.setColorAt(0.0, QColor(210, 230, 245, 125))
                well_g.setColorAt(0.72, QColor(135, 165, 195, 145))
                well_g.setColorAt(1.0, QColor(20, 28, 38, 175))
                p.setPen(QPen(QColor(255, 255, 255, 115), max(1.0, elem_r * 0.12)))
                p.setBrush(QBrush(well_g))
                p.drawEllipse(QPointF(ex, ey), elem_r, elem_r)

                # Sıvı menisküsü parlak yayı
                p.setPen(QPen(QColor(255, 255, 255, 140), max(0.9, elem_r * 0.1)))
                p.setBrush(Qt.NoBrush)
                p.drawArc(QRectF(ex - elem_r * 0.7, ey - elem_r * 0.7, elem_r * 1.4, elem_r * 1.4), 35 * 16, 100 * 16)
                text_c = QColor("#F8FAFC")
            else:
                # Antibiyotik diski: gölge + filtre kağıdı dokusu
                p.setPen(Qt.NoPen)
                p.setBrush(QBrush(QColor(10, 14, 22, 85)))
                p.drawEllipse(QPointF(ex + elem_r * 0.14, ey + elem_r * 0.18), elem_r, elem_r)

                disc_g = QRadialGradient(QPointF(ex, ey), elem_r, QPointF(ex - elem_r * 0.28, ey - elem_r * 0.28))
                disc_g.setColorAt(0.0, QColor("#FFFFFF"))
                disc_g.setColorAt(0.75, QColor("#F1F5F9"))
                disc_g.setColorAt(1.0, QColor("#CBD5E1"))
                p.setPen(QPen(QColor(100, 116, 139, 170), max(0.9, elem_r * 0.10)))
                p.setBrush(QBrush(disc_g))
                p.drawEllipse(QPointF(ex, ey), elem_r, elem_r)
                text_c = QColor("#0F172A")

            # Eleman kodu
            font_px = max(7, int(elem_r * 0.78))
            f = QFont(self.font())
            f.setPixelSize(font_px)
            f.setBold(True)
            p.setFont(f)
            p.setPen(text_c)
            p.drawText(QRectF(ex - elem_r, ey - elem_r, elem_r * 2.0, elem_r * 2.0), Qt.AlignCenter, code)

            # Zon ölçüm rozeti (pil) veya 0 mm dirençli 'R' rozeti
            if zone_mm is not None:
                if zone_mm <= 0.0:
                    badge_txt = "R"
                    badge_bg = QColor(207, 34, 46, 210)
                    badge_y = ey + elem_r + 2.0
                else:
                    val_str = f"{int(zone_mm)}" if float(zone_mm).is_integer() else f"{zone_mm:.1f}"
                    badge_txt = f"{val_str} mm"
                    badge_bg = QColor(15, 23, 42, 185)
                    zone_r = _petri_logic.mm_to_px(zone_mm * 0.5, agar_r)
                    badge_y = min(ey + zone_r - 2.0, cy + agar_r - 12.0)

                bf = QFont(self.font())
                bf.setPixelSize(max(8, int(agar_r * 0.072)))
                bf.setBold(True)
                p.setFont(bf)
                fm = QFontMetricsF(bf)
                tw = fm.horizontalAdvance(badge_txt)
                th = fm.height()
                pw = tw + 8.0
                ph = th + 2.0
                pill_rect = QRectF(ex - pw * 0.5, badge_y, pw, ph)
                p.setPen(QPen(QColor(255, 255, 255, 70), 0.8))
                p.setBrush(QBrush(badge_bg))
                p.drawRoundedRect(pill_rect, ph * 0.5, ph * 0.5)
                p.setPen(QColor("#F8FAFC"))
                p.drawText(pill_rect, Qt.AlignCenter, badge_txt)

    def _draw_lid_reflection_and_code(self, p: QPainter, cx: float, cy: float, dish_r: float, agar_r: float, code: str):
        p.save()
        lid_clip = QPainterPath()
        lid_clip.addEllipse(QPointF(cx, cy), dish_r * 0.96, dish_r * 0.96)
        p.setClipPath(lid_clip)

        # Üst-sol yumuşak cam kapak yansıması
        refl_path = QPainterPath()
        refl_path.moveTo(cx - dish_r * 0.72, cy - dish_r * 0.15)
        refl_path.quadTo(
            cx - dish_r * 0.56, cy - dish_r * 0.68,
            cx - dish_r * 0.06, cy - dish_r * 0.74,
        )
        refl_path.quadTo(
            cx - dish_r * 0.40, cy - dish_r * 0.52,
            cx - dish_r * 0.72, cy - dish_r * 0.15,
        )
        refl_grad = QLinearGradient(
            QPointF(cx - dish_r * 0.70, cy - dish_r * 0.70),
            QPointF(cx - dish_r * 0.15, cy - dish_r * 0.15),
        )
        refl_grad.setColorAt(0.0, QColor(255, 255, 255, 88))
        refl_grad.setColorAt(1.0, QColor(255, 255, 255, 8))
        p.setPen(Qt.NoPen)
        p.setBrush(QBrush(refl_grad))
        p.drawPath(refl_path)

        # Sağ-alt ikincil yumuşak cam parıltısı
        p.setPen(QPen(QColor(255, 255, 255, 38), max(1.4, dish_r * 0.018), Qt.SolidLine, Qt.RoundCap))
        p.setBrush(Qt.NoBrush)
        p.drawArc(
            QRectF(cx - dish_r * 0.84, cy - dish_r * 0.84, dish_r * 1.68, dish_r * 1.68),
            -65 * 16,
            42 * 16,
        )
        p.restore()

        # Alt sağda laboratuvar marker kodu
        if code:
            mf = QFont(self.font())
            mf.setPixelSize(max(10, int(agar_r * 0.125)))
            mf.setBold(True)
            p.setFont(mf)
            marker_rect = QRectF(cx + agar_r * 0.25, cy + agar_r * 0.55, agar_r * 0.55, agar_r * 0.25)
            p.setPen(QColor(15, 23, 42, 145))
            p.drawText(marker_rect.translated(1.0, 1.0), Qt.AlignCenter, code)
            p.setPen(QColor(248, 250, 252, 215))
            p.drawText(marker_rect, Qt.AlignCenter, code)

    def paintEvent(self, event):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing, True)

        w, h = float(self.width()), float(self.height())
        side = min(w, h)
        cx, cy = w * 0.5, h * 0.5
        dish_r = max(30.0, side * 0.455)
        wall_w = max(3.5, dish_r * 0.065)
        agar_r = dish_r - wall_w

        self._dish_center = QPointF(cx, cy)
        self._dish_radius = dish_r

        # 1. Çift katmanlı yumuşak ortam + düşme gölgesi
        p.setPen(Qt.NoPen)
        amb_grad = QRadialGradient(QPointF(cx, cy + dish_r * 0.04), dish_r * 1.09)
        amb_grad.setColorAt(0.75, QColor(0, 0, 0, 52))
        amb_grad.setColorAt(1.0, QColor(0, 0, 0, 0))
        p.setBrush(QBrush(amb_grad))
        p.drawEllipse(QPointF(cx, cy + dish_r * 0.04), dish_r * 1.09, dish_r * 1.09)

        drop_grad = QRadialGradient(QPointF(cx + dish_r * 0.03, cy + dish_r * 0.055), dish_r * 1.03)
        drop_grad.setColorAt(0.80, QColor(0, 0, 0, 82))
        drop_grad.setColorAt(1.0, QColor(0, 0, 0, 0))
        p.setBrush(QBrush(drop_grad))
        p.drawEllipse(QPointF(cx + dish_r * 0.03, cy + dish_r * 0.055), dish_r * 1.03, dish_r * 1.03)

        # 2. Polistiren / Cam dış rim + konkav iç duvar kalınlığı
        rim_grad = QLinearGradient(
            QPointF(cx - dish_r, cy - dish_r),
            QPointF(cx + dish_r, cy + dish_r),
        )
        rim_grad.setColorAt(0.0, QColor(255, 255, 255, 155))
        rim_grad.setColorAt(0.35, QColor(205, 222, 238, 70))
        rim_grad.setColorAt(0.72, QColor(120, 140, 162, 65))
        rim_grad.setColorAt(1.0, QColor(20, 28, 40, 125))
        p.setBrush(QBrush(rim_grad))
        p.setPen(QPen(QColor(255, 255, 255, 95), 1.1))
        p.drawEllipse(QPointF(cx, cy), dish_r, dish_r)

        # Konkav iç duvar halkası
        inner_wall_r = agar_r + wall_w * 0.35
        wall_grad = QLinearGradient(
            QPointF(cx - inner_wall_r, cy - inner_wall_r),
            QPointF(cx + inner_wall_r, cy + inner_wall_r),
        )
        wall_grad.setColorAt(0.0, QColor(15, 23, 42, 95))
        wall_grad.setColorAt(0.5, QColor(148, 163, 184, 45))
        wall_grad.setColorAt(1.0, QColor(255, 255, 255, 115))
        p.setPen(QPen(QBrush(wall_grad), max(1.5, wall_w * 0.55)))
        p.setBrush(Qt.NoBrush)
        p.drawEllipse(QPointF(cx, cy), inner_wall_r, inner_wall_r)

        # 3. Agar zemini + kenar menisküsü (siyah '+' kılavuz çizgisi YOK)
        petri = self._petri or {}
        media_name = str(petri.get("media_name") or "")
        center_c, edge_c, meniscus_c = besiyeri_zemini(media_name)
        colony_base_c, colony_hi_c = koloni_rengi(media_name)
        agar_grad = self._agar_gradient(cx, cy, agar_r, center_c, edge_c)

        p.save()
        agar_clip = QPainterPath()
        agar_clip.addEllipse(QPointF(cx, cy), agar_r, agar_r)
        p.setClipPath(agar_clip)

        p.setPen(Qt.NoPen)
        p.setBrush(QBrush(agar_grad))
        p.drawEllipse(QPointF(cx, cy), agar_r, agar_r)

        # Agar kenar menisküsü
        men_c = QColor(meniscus_c)
        men_c.setAlpha(75)
        p.setPen(QPen(men_c, max(1.4, agar_r * 0.022)))
        p.setBrush(Qt.NoBrush)
        p.drawEllipse(QPointF(cx, cy), agar_r - 1.0, agar_r - 1.0)

        # 4. Büyüme seviyesi, ekim deseni ve kontaminasyon
        status = str(petri.get("status") or "PREPARED")
        ino_type = str(petri.get("inoculation_type") or "STREAK")
        stab_count = int(petri.get("stab_count") or 1)
        if self._growth_override is not None:
            growth = self._growth_override
        else:
            growth = _petri_logic.buyume_seviyesi(petri, self._now_ms)

        rng = self._rng_for_petri(petri)
        self._draw_inoculation_pattern(
            p, cx, cy, agar_r, ino_type, status, growth, colony_base_c, colony_hi_c, rng, stab_count
        )

        if status == "CONTAMINATED":
            self._draw_contamination(p, cx, cy, agar_r, rng)

        # 5. İnhibisyon zonları, diskler & kuyucuklar
        self._draw_elements_and_zones(p, cx, cy, agar_r, agar_grad, status, colony_base_c)

        p.restore()

        # 6. Cam kapak yansıması & alt sağ marker kodu
        self._draw_lid_reflection_and_code(p, cx, cy, dish_r, agar_r, str(petri.get("code") or ""))
