"""Unit tests for Phone AI Overlay LAN gateway."""

from __future__ import annotations

import json
import sys
import threading
import unittest
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "gateway"))
import server as gw  # noqa: E402


class TestGatewayLogic(unittest.TestCase):
    def test_extract_plain_markdown_preserves_long_text(self) -> None:
        long_md = "# Analysis\n" + ("- Detailed step explanation for long task.\n" * 40)
        parsed = gw.extract_json_object(long_md)
        self.assertEqual(parsed["scene"], "general")
        self.assertGreater(len(parsed["reply"]), 1000)

    def test_normalize_general_scene(self) -> None:
        adv = gw.normalize_advice({
            "scene": "general",
            "understood": "Refactor APK build script",
            "reply": "Updated `scripts/build_apk.py` and verified all unit tests pass.",
            "augment": None,
            "plan": None,
        })
        self.assertEqual(adv["scene"], "general")
        self.assertIsNone(adv["plan"])
        self.assertIsNone(adv["augment"])

    def test_normalize_tft_custom_plan(self) -> None:
        adv = gw.mock_advice()
        self.assertEqual(adv["scene"], "tft")
        self.assertIsInstance(adv["plan"], dict)
        self.assertGreaterEqual(len(adv["plan"]["synergies"]), 2)
        self.assertGreaterEqual(len(adv["plan"]["core_roles"]), 2)
        self.assertGreaterEqual(len(adv["plan"]["swap_out"]), 1)

    def test_http_health_and_mock_job(self) -> None:
        gw.STATE = gw.GatewayState(port=0, model=gw.DEFAULT_MODEL, workdir=Path.cwd(), full_permissions=False)
        httpd = ThreadingHTTPServer(("127.0.0.1", 0), gw.AdvisorHandler)
        port = httpd.server_address[1]
        t = threading.Thread(target=httpd.serve_forever, daemon=True)
        t.start()
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=5) as r:
                health = json.loads(r.read().decode("utf-8"))
            self.assertTrue(health["ok"])
            self.assertTrue(health["async_jobs"])

            req = urllib.request.Request(
                f"http://127.0.0.1:{port}/api/jobs?mock=1",
                data=b"mock",
                headers={"Content-Type": "image/jpeg"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=5) as r:
                job = json.loads(r.read().decode("utf-8"))
            self.assertTrue(job["ok"])
            self.assertEqual(job["status"], "done")
            self.assertEqual(job["result"]["advice"]["scene"], "tft")
        finally:
            httpd.shutdown()
            httpd.server_close()


if __name__ == "__main__":
    unittest.main()
