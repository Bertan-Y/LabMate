# -*- coding: utf-8 -*-
"""LabMate — ses kaydıcısı ve Whisper transkripsiyon yöneticisi (core.audio)."""
import importlib as _importlib
_imp = _importlib.import_module("import")
globals().update({k: getattr(_imp, k) for k in _imp.__all__})

# ══════════════════════════════════════════════════════════════════════════════
#  AUDIO RECORDER CONTEXT MANAGER
# ══════════════════════════════════════════════════════════════════════════════
class AudioRecorder:
    def __init__(self, rate=16000, chunk=1024):
        self.rate = rate
        self.chunk = chunk
        self.frames = []
        self.pa = None
        self.st = None
        self.sample_width = 2

    def __enter__(self):
        import pyaudio
        self.pa = pyaudio.PyAudio()
        try:
            self.sample_width = self.pa.get_sample_size(pyaudio.paInt16)
            self.st = self.pa.open(format=pyaudio.paInt16, channels=1, rate=self.rate, input=True, frames_per_buffer=self.chunk)
        except Exception:
            try:
                self.pa.terminate()
            except Exception:
                pass
            self.pa = None
            raise
        return self

    def record_chunk(self):
        try: self.frames.append(self.st.read(self.chunk, exception_on_overflow=False))
        except OSError: pass

    def __exit__(self, exc_type, exc_val, exc_tb):
        if self.st:
            try:
                self.st.stop_stream()
            except Exception:
                pass
            try:
                self.st.close()
            except Exception:
                pass
            self.st = None
        if self.pa:
            try:
                self.pa.terminate()
            except Exception:
                pass
            self.pa = None

    def save(self):
        if not self.frames: return None
        import tempfile, os, wave
        fd, path = tempfile.mkstemp(suffix=".wav")
        os.close(fd)
        try:
            with wave.open(path, "wb") as wf:
                wf.setnchannels(1)
                wf.setsampwidth(self.sample_width)
                wf.setframerate(self.rate)
                wf.writeframes(b"".join(self.frames))
        except Exception:
            if os.path.exists(path):
                try:
                    os.remove(path)
                except OSError:
                    pass
            raise
        return path

# ══════════════════════════════════════════════════════════════════════════════
#  WHISPER YÖNETİCİSİ — faster_whisper sadece yukle() aninda import edilir
# ══════════════════════════════════════════════════════════════════════════════
class WhisperManager:
    def __init__(self, log_callback=None):
        import threading
        self.model = None
        self.log   = log_callback
        self._lock = threading.Lock()

    def _log(self, msg):
        if self.log: self.log(msg)
        else: print(msg)

    def _yukle_unlocked(self):
        if self.model: return True
        try:
            from faster_whisper import WhisperModel   # LAZY import
            self._log("Faster-Whisper (large-v3) RAM'e alınıyor...")
            self.model = WhisperModel(
                "large-v3", device="cpu", compute_type="int8",
                download_root=MODEL_CACHE_DIR
            )
            self._log("Yapay zeka modeli kullanıma hazır.")
            return True
        except Exception as e:
            self._log(f"[HATA] Whisper Yüklenemedi: {e}")
            return False

    def yukle(self):
        with self._lock:
            return self._yukle_unlocked()

    def transcribe_file(self, path, prompt=None):
        import os
        if not path or not os.path.exists(path):
            return "[HATA] Ses dosyası bulunamadı."
        with self._lock:
            if not self._yukle_unlocked():
                return "[HATA] Model yüklenemedi."
            try:
                segs, _ = self.model.transcribe(
                    path,
                    language="tr",
                    beam_size=5,
                    vad_filter=True,
                    vad_parameters={"threshold": 0.3, "min_speech_duration_ms": 100},
                    initial_prompt=prompt,
                )
                yazi = " ".join(s.text for s in segs).strip() or "[Sessizlik]"
                return yazi
            except Exception as e:
                self._log(f"Transcribe VAD uyarısı, vad_filter=False ile yeniden deneniyor: {e}")
                try:
                    segs, _ = self.model.transcribe(path, language="tr", beam_size=5, vad_filter=False, initial_prompt=prompt)
                    yazi = " ".join(s.text for s in segs).strip() or "[Sessizlik]"
                    return yazi
                except Exception as e2:
                    self._log(f"Transcribe Hata: {e2}")
                    return f"[HATA] {e2}"


