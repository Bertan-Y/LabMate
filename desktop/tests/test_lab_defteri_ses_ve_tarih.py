import json
import os
import sys
import wave
from datetime import datetime
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

import pytest

from core.audio import AudioRecorder, WhisperManager
from core.lab_defteri_tarih import normalize_lab_tarih, parse_lab_tarih


def _make_fake_pyaudio(sample_width=2, open_exc=None):
    fake_stream = MagicMock()
    fake_stream.read.return_value = b"\x01\x00" * 1024

    fake_pa_instance = MagicMock()
    fake_pa_instance.get_sample_size.return_value = sample_width
    if open_exc is not None:
        fake_pa_instance.open.side_effect = open_exc
    else:
        fake_pa_instance.open.return_value = fake_stream

    fake_pyaudio = SimpleNamespace(
        paInt16=8,
        PyAudio=MagicMock(return_value=fake_pa_instance),
    )
    return fake_pyaudio, fake_pa_instance, fake_stream


def test_audio_recorder_save_after_exit_uses_cached_sample_width():
    fake_pyaudio, fake_pa, _ = _make_fake_pyaudio(sample_width=2)
    path = None

    with patch.dict(sys.modules, {"pyaudio": fake_pyaudio}):
        with AudioRecorder(rate=16000, chunk=1024) as rec:
            rec.record_chunk()
            assert fake_pa.get_sample_size.call_count == 1

        # __exit__ sonrası pa.terminate() çağrılmış ve rec.pa temizlenmiş olmalı
        fake_pa.terminate.assert_called_once()
        assert rec.pa is None

        # save() sırasında pa.get_sample_size tekrar çağrılmamalı, self.sample_width kullanılmalı
        path = rec.save()
        assert fake_pa.get_sample_size.call_count == 1
        assert path is not None
        assert path.endswith(".wav")
        assert os.path.exists(path)

        try:
            with wave.open(path, "rb") as wf:
                assert wf.getnchannels() == 1
                assert wf.getsampwidth() == 2
                assert wf.getframerate() == 16000
                assert wf.getnframes() > 0
        finally:
            if path and os.path.exists(path):
                os.remove(path)

    assert not os.path.exists(path)


def test_audio_recorder_enter_error_terminates_pa_and_clears_reference():
    fake_pyaudio, fake_pa, _ = _make_fake_pyaudio(open_exc=OSError("Mikrofon açılamadı"))
    rec = AudioRecorder()

    with patch.dict(sys.modules, {"pyaudio": fake_pyaudio}):
        with pytest.raises(OSError, match="Mikrofon açılamadı"):
            with rec:
                pass

    fake_pa.terminate.assert_called_once()
    assert rec.pa is None


def test_whisper_manager_transcribe_missing_file_returns_hata():
    wm = WhisperManager(log_callback=lambda _msg: None)

    res_missing = wm.transcribe_file("/olmayan/klasor/olmayan_ses_12345.wav")
    res_empty = wm.transcribe_file("")
    res_none = wm.transcribe_file(None)

    assert res_missing.startswith("[HATA]")
    assert res_empty.startswith("[HATA]")
    assert res_none.startswith("[HATA]")


def test_parse_ve_normalize_lab_tarih_datetime_local():
    ham = "2025-05-10T14:30"
    dt = parse_lab_tarih(ham)
    assert dt == datetime(2025, 5, 10, 14, 30, 0)
    assert normalize_lab_tarih(ham) == "10.05.2025 14:30:00"


def test_save_lab_defteri_html_gecmis_tarih_normalize_ve_kronolojik_siralama(app_module, mock_main_window):
    p = mock_main_window.projeler["proj_123"]
    p["lab_defteri"] = [
        {
            "id": "not-yeni",
            "tarih": "20.02.2025 10:00:00",
            "kimler": "Dr. Test User",
            "icerik": "Sonraki tarihli not",
        }
    ]
    backend = app_module.WebBackend(mock_main_window)

    payload = json.dumps({
        "tarih": "2025-01-15T09:30",
        "kimler": "Dr. Test User",
        "icerik": "Geçmiş tarihli not",
    })
    res = json.loads(backend.save_lab_defteri_html(payload))

    assert res["ok"] is True
    assert res["tarih"] == "15.01.2025 09:30:00"
    assert [n["tarih"] for n in p["lab_defteri"]] == [
        "15.01.2025 09:30:00",
        "20.02.2025 10:00:00",
    ]
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)


@patch("core.backend_web.sistem_bildirimi")
def test_start_voice_record_html_pyaudio_yok_ve_aktif_proje_yok(mock_bildirimi, app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)

    with patch("core.backend_web._check_pyaudio", return_value=False):
        res_no_pa = json.loads(backend.start_voice_record_html("2025-03-01T11:20"))
    assert res_no_pa["ok"] is False
    assert getattr(backend, "is_recording", False) is False

    mock_main_window._active_pid = None
    with patch("core.backend_web._check_pyaudio", return_value=True):
        res_no_proj = json.loads(backend.start_voice_record_html("2025-03-01T11:20"))
    assert res_no_proj["ok"] is False
    assert getattr(backend, "is_recording", False) is False


@patch("core.backend_web.sistem_bildirimi")
def test_sesli_not_ekle_ana_thread_secili_gecmis_tarih(mock_bildirimi, app_module, mock_main_window):
    p = mock_main_window.projeler["proj_123"]
    backend = app_module.WebBackend(mock_main_window)

    backend._sesli_not_ekle_ana_thread(
        "proj_123",
        "2025-03-01T11:20",
        "Mikrofon (Whisper)",
        "[Sesli Not]: Örnek deney gözlemi",
    )

    assert len(p["lab_defteri"]) == 1
    eklenen = p["lab_defteri"][0]
    assert eklenen["tarih"] == "01.03.2025 11:20:00"
    assert eklenen["kimler"] == "Mikrofon (Whisper)"
    assert eklenen["icerik"] == "[Sesli Not]: Örnek deney gözlemi"
    mock_main_window._proje_guncelle_sync.assert_called_once_with(p)
    mock_bildirimi.assert_called_once()


def test_sesli_mikrofon_sonucu_ana_thread_emits_voice_transcription_ready(app_module, mock_main_window):
    backend = app_module.WebBackend(mock_main_window)
    received = []
    backend.voice_transcription_ready.connect(received.append)

    backend._sesli_mikrofon_sonucu_ana_thread(
        "proj_123",
        "2025-03-01T11:20",
        "Örnek Türkçe ses metni",
    )
    backend._sesli_mikrofon_sonucu_ana_thread(
        "proj_123",
        "2025-03-01T11:20",
        "[HATA] Ses dosyası işlenemedi",
    )

    assert len(received) == 2

    ok_payload = json.loads(received[0])
    assert ok_payload == {
        "ok": True,
        "pid": "proj_123",
        "tarih": "2025-03-01T11:20",
        "text": "Örnek Türkçe ses metni",
    }

    err_payload = json.loads(received[1])
    assert err_payload == {
        "ok": False,
        "pid": "proj_123",
        "tarih": "2025-03-01T11:20",
        "text": "[HATA] Ses dosyası işlenemedi",
    }

