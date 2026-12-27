import importlib
import unittest
from unittest.mock import patch

# _lazy_ensure lives in import.py (v0.9 updatable core)
_import_mod = importlib.import_module("import")

_lazy_ensure = _import_mod._lazy_ensure
_installed_cache = _import_mod._installed_cache

class TestLazyLoader(unittest.TestCase):
    def setUp(self):
        _installed_cache.clear()

    def test_invalid_package_name(self):
        self.assertFalse(_lazy_ensure("invalid!package", "invalid"))

    @patch("importlib.util.find_spec")
    def test_already_installed(self, mock_find_spec):
        # Pretend it is installed
        _installed_cache.add("numpy")
        self.assertTrue(_lazy_ensure("numpy", "numpy"))
        mock_find_spec.assert_not_called()

    @patch("importlib.util.find_spec")
    @patch("threading.Thread")
    def test_not_installed_triggers_install(self, mock_thread, mock_find_spec):
        mock_find_spec.return_value = None
        self.assertFalse(_lazy_ensure("pandas", "pandas"))
        mock_thread.assert_called_once()
