# -*- coding: utf-8 -*-
"""
mali_core.py - Headless Statistical Analysis Engine for Darwin AI
Derived from MALI V7.6.7 (Decoupled from GUI)
"""

import os, sys, json, threading, re, subprocess, datetime
from typing import Optional, List, Tuple

# Constants from MALI
MAX_FILE_SIZE_MB = 500
REQUIRED_R_PACKAGES = [
    'ggplot2', 'ggrepel', 'ggpubr', 'survival', 'survminer', 'car',
    'lme4', 'emmeans', 'MASS', 'DescTools',
    'vegan', 'nlme', 'mgcv', 'lmerTest', 'lavaan', 'metafor',
]

def _sanitize_r_string(val: str, max_len: int = 200) -> str:
    cleaned = re.sub(r"['\\\n\r\t\x00-\x1f]", '_', str(val))
    return cleaned[:max_len]

def _validate_r_pkg_name(pkg_name: str) -> bool:
    return bool(re.match(r'^[a-zA-Z][a-zA-Z0-9._]{0,99}$', str(pkg_name)))

_MAGIC_BYTES = {
    '.csv':  None,
    '.tsv':  None,
    '.xlsx': b'PK\x03\x04',
    '.xls':  b'\xd0\xcf\x11\xe0',
    '.ods':  b'PK\x03\x04',
    '.odt':  b'PK\x03\x04',
}

def _validate_file_magic(filepath: str) -> bool:
    root, ext = os.path.splitext(filepath)
    ext = ext.lower()
    expected = _MAGIC_BYTES.get(ext)
    if expected is None:
        try:
            with open(filepath, 'rb') as f:
                chunk = f.read(512)
            try:
                chunk.decode('utf-8', errors='strict')
            except UnicodeDecodeError:
                chunk.decode('latin-1', errors='strict')
            return True
        except Exception:
            return False
    try:
        with open(filepath, 'rb') as f:
            if expected is not None:
                header = f.read(len(expected))
                return header == expected
            return True # If expected is None (CSV), we already checked above
    except Exception:
        return False

_cache_lock = threading.Lock()
_r_installed_cache = None
_rpy2_available_cache = None

def check_r_installed():
    global _r_installed_cache
    with _cache_lock:
        if _r_installed_cache is not None:
            return _r_installed_cache
    try:
        subprocess.check_output(["Rscript", "--version"], stderr=subprocess.STDOUT, timeout=5)
        result = True
    except Exception:
        result = False
    with _cache_lock:
        _r_installed_cache = result
    return result

def check_rpy2_available():
    global _rpy2_available_cache
    with _cache_lock:
        if _rpy2_available_cache is not None:
            return _rpy2_available_cache
    import importlib.util
    result = importlib.util.find_spec("rpy2") is not None
    with _cache_lock:
        _rpy2_available_cache = result
    return result

class _SciLib:
    _loaded = False
    _load_lock = threading.Lock()
    pd = None; np = None; stats = None
    plt = None; sns = None; sm = None; ols = None
    pg = None; PCA = None; KMeans = None
    roc_auc_score = None; KaplanMeierFitter = None

    @classmethod
    def load(cls):
        if cls._loaded: return
        with cls._load_lock:
            if cls._loaded: return
            import pandas, numpy
            import scipy.stats as _stats
            import matplotlib
            matplotlib.use('Agg')
            import matplotlib.pyplot as _plt
            import seaborn as _sns
            import statsmodels.api as _sm
            from statsmodels.formula.api import ols as _ols
            cls.pd, cls.np, cls.stats = pandas, numpy, _stats
            cls.plt, cls.sns, cls.sm, cls.ols = _plt, _sns, _sm, _ols
            try:
                import pingouin; cls.pg = pingouin
            except ImportError: pass
            try:
                from sklearn.decomposition import PCA as _PCA
                from sklearn.cluster import KMeans as _KM
                from sklearn.metrics import roc_auc_score as _roc
                cls.PCA, cls.KMeans, cls.roc_auc_score = _PCA, _KM, _roc
            except ImportError: pass
            try:
                from lifelines import KaplanMeierFitter as _KMF
                cls.KaplanMeierFitter = _KMF
            except ImportError: pass
            cls._loaded = True

class AnalyticsEngine:
    def __init__(self):
        self.df = None
        self.r_df = None
        self._df_lock = threading.RLock()
        self._r_lock = threading.Lock()

    def _ensure_libs(self):
        _SciLib.load()
        with self._df_lock:
            if self.df is None: self.df = _SciLib.pd.DataFrame()

    def load_data(self, filepath, sheet_name=None):
        self._ensure_libs()
        pd = _SciLib.pd
        try:
            file_size_mb = os.path.getsize(filepath) / (1024 * 1024)
            if file_size_mb > MAX_FILE_SIZE_MB: return False, "File too large"
        except OSError: return False, "Path error"

        if not _validate_file_magic(filepath): return False, "Invalid content"

        try:
            ext_lower = os.path.splitext(filepath)[1].lower()
            with self._df_lock:
                if ext_lower == '.csv': self.df = pd.read_csv(filepath)
                elif ext_lower == '.tsv': self.df = pd.read_csv(filepath, sep='\t')
                elif ext_lower in ('.xlsx', '.xls'): self.df = pd.read_excel(filepath, sheet_name=sheet_name or 0)
                else: return False, "Unsupported format"
                self.df = self.df.infer_objects()
            return True, ""
        except Exception as e: return False, str(e)

    def execute_test(self, test_name, var_y, var_x1, var_x2=None, custom_df=None):
        self._ensure_libs()
        pd, stats, pg = _SciLib.pd, _SciLib.stats, _SciLib.pg
        res = f"=== {test_name} Results ===\n\n"
        with self._df_lock:
            df_work = (custom_df if custom_df is not None else self.df).copy()
        
        df_clean = df_work.dropna(subset=[var_y, var_x1] + ([var_x2] if var_x2 and var_x2!="Seçiniz" else []))
        if df_clean.empty: return "Error: No data"

        try:
            if test_name.upper() in ["ANOVA", "VARYANS ANALIZI"]:
                groups = [g[var_y].values for _, g in df_clean.groupby(var_x1)]
                if len(groups) < 2: return "Error: En az 2 grup gerekli."
                # ANOVA (One-way)
                f_stat, p_val = stats.f_oneway(*groups)
                res += f"One-way ANOVA (Grup: {var_x1})\n"
                res += f"F-İstatistiği: {f_stat:.4f}\n"
                res += f"P-Değeri: {p_val:.4e}\n"
                if p_val < 0.05:
                    res += "Sonuç: Gruplar arasında istatistiksel olarak anlamlı bir fark saptandı (p < 0.05)."
                else:
                    res += "Sonuç: Gruplar arasında istatistiksel fark saptanmadı (p > 0.05)."
            
            elif test_name.upper() in ["KORELASYON", "PEARSON", "CORRELATION"]:
                r_val, p_val = stats.pearsonr(df_clean[var_y], df_clean[var_x1])
                res += f"Pearson Korelasyon (Y: {var_y}, X: {var_x1})\n"
                res += f"Katsayı (r): {r_val:.4f}\n"
                res += f"P-Değeri: {p_val:.4e}\n"
                if abs(r_val) > 0.7: res += "Yorum: Güçlü korelasyon."
                elif abs(r_val) > 0.3: res += "Yorum: Orta şiddetli korelasyon."
                else: res += "Yorum: Zayıf veya yok denecek kadar az korelasyon."

            elif test_name.upper() in ["BETIMSEL", "DESC", "STATISTICS", "TANIMLAYICI"]:
                desc = df_clean[var_y].describe()
                res += f"Betimsel İstatistikler ({var_y})\n"
                res += f"Ortalama: {desc['mean']:.4f}\n"
                res += f"S.Sapma: {desc['std']:.4f}\n"
                res += f"Medyan: {df_clean[var_y].median():.4f}\n"
                res += f"Min: {desc['min']:.4f}, Max: {desc['max']:.4f}\n"
            
            elif test_name.upper() in ["PCA", "PRINCIPAL COMPONENT ANALYSIS", "ANA BILEŞEN"]:
                np = _SciLib.np
                PCA = _SciLib.PCA
                if PCA is None:
                    return "Error: scikit-learn yüklü değil. `pip install scikit-learn` komutuyla yükleyin."
                # Use all numeric columns if var_y is not meaningful, otherwise use columns per group
                numeric_cols = df_clean.select_dtypes(include=[np.number]).columns.tolist()
                if var_y in numeric_cols:
                    numeric_cols = [c for c in numeric_cols if c != var_y]
                if len(numeric_cols) < 2:
                    return "Error: PCA için en az 2 sayısal sütun gerekli."
                
                X = df_clean[numeric_cols].dropna()
                if X.empty or len(X) < 3:
                    return "Error: PCA için yeterli veri yok."
                
                # Standardize
                X_std = (X - X.mean()) / (X.std() + 1e-12)
                
                n_components = min(len(numeric_cols), len(X), 5)  # max 5 for readability
                pca = PCA(n_components=n_components)
                pca.fit(X_std)
                
                explained = pca.explained_variance_ratio_ * 100
                cumulative = np.cumsum(explained)
                
                res += f"Değişkenler: {', '.join(numeric_cols)}\n"
                res += f"Gözlem Sayısı: {len(X)}\n"
                res += f"Bileşen Sayısı: {n_components}\n\n"
                res += "--- Açıklanan Varyans ---\n"
                for i, (exp, cum) in enumerate(zip(explained, cumulative)):
                    res += f"  PC{i+1}: {exp:.2f}% (Kümülatif: {cum:.2f}%)\n"
                
                res += "\n--- Bileşen Yüklemeleri (Loadings) ---\n"
                loadings = pca.components_
                for i, comp in enumerate(loadings):
                    sorted_idx = np.argsort(np.abs(comp))[::-1]
                    top_vars = [(numeric_cols[j], comp[j]) for j in sorted_idx[:3]]
                    top_str = ", ".join([f"{v} ({l:+.3f})" for v, l in top_vars])
                    res += f"  PC{i+1}: {top_str}\n"
                
                # Group separation info if group column is available
                if var_x1 in df_clean.columns:
                    scores = pca.transform(X_std)
                    df_scores = _SciLib.pd.DataFrame(scores, columns=[f"PC{i+1}" for i in range(n_components)], index=X.index)
                    df_scores[var_x1] = df_clean.loc[X.index, var_x1]
                    res += f"\n--- Grup Ortalamaları ({var_x1}) ---\n"
                    group_means = df_scores.groupby(var_x1)[['PC1', 'PC2']].mean()
                    res += group_means.to_string() + "\n"

            elif test_name.upper() in ["T-TEST", "T TEST", "TTEST", "BAĞIMSIZ T-TEST"]:
                groups = df_clean[var_x1].unique()
                if len(groups) != 2:
                    return f"Error: T-Test için tam 2 grup gerekli, {len(groups)} grup bulundu."
                g1 = df_clean[df_clean[var_x1] == groups[0]][var_y].dropna()
                g2 = df_clean[df_clean[var_x1] == groups[1]][var_y].dropna()
                t_stat, p_val = stats.ttest_ind(g1, g2)
                res += f"Bağımsız Örneklem T-Testi (Y: {var_y}, Grup: {var_x1})\n"
                res += f"Gruplar: {groups[0]} (n={len(g1)}, Ort={g1.mean():.3f}) vs {groups[1]} (n={len(g2)}, Ort={g2.mean():.3f})\n"
                res += f"T-İstatistiği: {t_stat:.4f}\n"
                res += f"P-Değeri: {p_val:.4e}\n"
                res += f"Sonuç: {'İstatistiksel olarak anlamlı fark var (p < 0.05).' if p_val < 0.05 else 'Anlamlı fark yok (p > 0.05).'}"
                
            elif test_name.upper() in ["KI-KARE", "CHI-SQUARE", "CHI_SQUARE", "CHISQUARE", "FISHER"]:
                ct = _SciLib.pd.crosstab(df_clean[var_x1], df_clean[var_y])
                chi2, p_val, dof, expected = stats.chi2_contingency(ct)
                res += f"Ki-Kare Bağımsızlık Testi ({var_x1} x {var_y})\n"
                res += f"Ki-Kare: {chi2:.4f}\n"
                res += f"Serbestlik Derecesi: {dof}\n"
                res += f"P-Değeri: {p_val:.4e}\n"
                res += f"Sonuç: {'Değişkenler istatistiksel olarak bağımlı (p < 0.05).' if p_val < 0.05 else 'Değişkenler bağımsız (p > 0.05).'}"
            
            elif test_name.upper() in ["MANN-WHITNEY", "MANN WHITNEY", "MANNWHITNEY"]:
                groups = df_clean[var_x1].unique()
                if len(groups) != 2:
                    return f"Error: Mann-Whitney için tam 2 grup gerekli."
                g1 = df_clean[df_clean[var_x1] == groups[0]][var_y].dropna()
                g2 = df_clean[df_clean[var_x1] == groups[1]][var_y].dropna()
                u_stat, p_val = stats.mannwhitneyu(g1, g2, alternative='two-sided')
                res += f"Mann-Whitney U Testi (Y: {var_y}, Grup: {var_x1})\n"
                res += f"Gruplar: {groups[0]} (n={len(g1)}, Medyan={g1.median():.3f}) vs {groups[1]} (n={len(g2)}, Medyan={g2.median():.3f})\n"
                res += f"U-İstatistiği: {u_stat:.4f}\n"
                res += f"P-Değeri: {p_val:.4e}\n"
                res += f"Sonuç: {'İstatistiksel olarak anlamlı fark var (p < 0.05).' if p_val < 0.05 else 'Anlamlı fark yok (p > 0.05).'}"
            
            else:
                res += f"Analiz {test_name} tetiklendi (Detaylar için Qwen yorumu gerekebilir)."
            return res
        except Exception as e: return f"Analiz Hatası: {e}"
