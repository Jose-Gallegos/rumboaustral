import os
import sys
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

import publish as p


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        root = Path.cwd()
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.addCleanup(os.chdir, root)
        os.chdir(tmp.name)
        for file in (p.PAGE, p.GRADLE, p.ASSET, p.LOG):
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes((root / file).read_bytes())
        self.notes = Path("scripts/release/v99.1.1.md")
        self.notes.parent.mkdir(parents=True)
        self.notes.write_text("## Campo\n- A < B & C", encoding="utf8")
        self.apk = Path("build/RumboAustral-v99.1.1.apk")

    def test_dry_run(self):
        def snapshot():
            return {f: f.read_bytes() for f in Path(".").rglob("*") if f.is_file()}
        before = snapshot()
        with patch.object(sys, "argv", ["publish", "99.1.1", "--dry-run"]), \
                patch.object(p.subprocess, "run") as process:
            p.main()
            process.assert_not_called()
        self.assertEqual(before, snapshot())

    def test_prepare_then_resume(self):
        built = Path("app/build/outputs/apk/release/app-release.apk")
        built.parent.mkdir(parents=True)
        built.write_bytes(b"test")
        with patch.object(p, "run"), patch.object(p, "validate"):
            p.prepare("99.1.1", 45, self.notes.read_text(), p.GRADLE.read_text(),
                      self.apk, False)
        self.assertIn("A &lt; B &amp; C", p.PAGE.read_text("utf8"))
        self.assertIn("### Campo", p.LOG.read_text("utf8"))
        self.assertEqual(self.notes.read_text("utf8"), p.ASSET.read_text("utf8").strip())
        answers = ["", "main", f"https://github.com/{p.REPO}.git", "v99.1.1",
                   "Release Rumbo Austral 99.1.1", "abc", "abc"]
        with patch.object(sys, "argv", ["publish", "99.1.1", "--resume"]), \
                patch.object(p, "read", side_effect=answers), patch.object(p, "run") as run, \
                patch.object(p, "validate"), patch.object(p, "draft"), \
                patch.object(p, "deploy") as deploy, patch.object(p, "prepare") as prepare:
            p.main()
            prepare.assert_not_called()
            deploy.assert_called_once_with(self.apk)
            self.assertFalse(any(c.args[:2] == ("git", "tag") for c in run.call_args_list))

    def test_draft_retry(self):
        self.apk.parent.mkdir()
        self.apk.write_bytes(b"test")
        asset = dict(name=self.apk.name, digest="sha256:" + p.sha(self.apk))
        ready = dict(draft=True, assets=[asset])
        with patch.object(p, "release", side_effect=[dict(draft=True, assets=[]), ready]), \
                patch.object(p, "run") as run:
            p.draft("v99.1.1", self.apk, self.notes)
            self.assertEqual(run.call_args.args[:3], ("gh", "release", "upload"))
        with patch.object(p, "release", return_value=ready), patch.object(p, "run") as run:
            p.draft("v99.1.1", self.apk, self.notes)
            run.assert_not_called()
            self.apk.write_bytes(b"different")
            with self.assertRaises(SystemExit):
                p.draft("v99.1.1", self.apk, self.notes)
            ready["draft"] = False
            with self.assertRaises(SystemExit):
                p.draft("v99.1.1", self.apk, self.notes)

    def test_failed_build(self):
        before = (p.GRADLE.read_bytes(), p.ASSET.read_bytes())
        with patch.object(p, "run", side_effect=RuntimeError), self.assertRaises(RuntimeError):
            p.prepare("99.1.1", 45, "Notas", p.GRADLE.read_text(), self.apk, False)
        self.assertEqual(before, (p.GRADLE.read_bytes(), p.ASSET.read_bytes()))

    def test_template(self):
        with self.assertRaises(SystemExit):
            p.render("2.0.0", "[Completar]")
