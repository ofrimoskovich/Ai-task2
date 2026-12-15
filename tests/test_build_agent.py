"""Regression tests for the standalone submission build."""
from pathlib import Path
import shutil
import tempfile
import unittest
from unittest.mock import patch

from tools import build_agent as b


class BuildTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / "dev").mkdir()
        (self.root / "java").mkdir()
        for name in ("Game.java", "Runner.java"):
            shutil.copyfile(b.ROOT / "java" / name, self.root / "java" / name)
        self.write("Agent.java", "public class Agent { public static int chooseMove(Game game, int time) { return 0; } }")
        self.write("Search.java", "class Search {}")
        self.write("Evaluation.java", "class Evaluation {}")
        self.output = self.root / "build" / "Agent.java"

    def write(self, name, source):
        (self.root / "dev" / name).write_text(source, encoding="utf-8")

    def test_imports_deduplicated_and_hoisted(self):
        self.write("Search.java", "import java.util.List;\nimport static java.lang.Math.abs;\nclass Search {}")
        self.write("Evaluation.java", "import java . util .\n List;\nimport static java.lang.Math.abs;\nclass Evaluation {}")
        source = b.assemble(self.root)
        self.assertEqual(source.count("import java.util.List;"), 1)
        self.assertEqual(source.count("import static java.lang.Math.abs;"), 1)
        self.assertLess(source.index("import"), source.index("public class"))
        self.assertLess(source.index("class Search"), source.index("class Evaluation"))
        self.assertEqual(source, b.assemble(self.root))

    def test_comments_and_literals_not_imports(self):
        code = '// package example;\nclass Search { String s = "import fake.Fake;"; /* import fake.Bad; */ }'
        imports, body = b.split_imports(code, "Search.java")
        self.assertEqual(imports, [])
        self.assertEqual(body, code)

    def test_invalid_headers(self):
        for code in ("package foo; class Search {}", "import invalid class Search {}", "class Search {} import java.util.List;", "import java.util.List;"):
            with self.subTest(code=code), self.assertRaises(b.BuildError):
                b.split_imports(code, "Search.java")

    def test_missing_source(self):
        (self.root / "dev" / "Evaluation.java").unlink()
        with self.assertRaises(b.BuildError):
            b.assemble(self.root)

    def test_protected_and_invalid_output(self):
        for path in (self.root / "dev" / "Agent.java", self.root / "java" / "Agent.java", self.root / "Wrong.java"):
            with self.subTest(path=path), self.assertRaises(b.BuildError):
                b.validate_output(path, self.root)
        alias = self.root / "alias"
        alias.symlink_to(self.root / "dev", target_is_directory=True)
        with self.assertRaises(b.BuildError):
            b.validate_output(alias / "Agent.java", self.root)

    def test_stale_check_never_rewrites(self):
        self.output.parent.mkdir()
        self.output.write_text("old", encoding="utf-8")
        with self.assertRaises(b.BuildError):
            b.build(self.root, self.output, check=True)
        self.assertEqual(self.output.read_text(), "old")

    def test_failed_validation_preserves_output(self):
        self.output.parent.mkdir()
        self.output.write_text("old", encoding="utf-8")
        # Compiles with Runner, but violates the public entry-point contract.
        self.write("Agent.java", "public class Agent { static int chooseMove(Game game, int time) { return 0; } }")
        with self.assertRaises(b.BuildError):
            b.build(self.root, self.output)
        self.assertEqual(self.output.read_text(), "old")

    def test_extra_public_class_rejected(self):
        self.write("Search.java", "public class Search {}")
        with self.assertRaises(b.BuildError):
            b.build(self.root, self.output)
        self.assertFalse(self.output.exists())

    def test_validate_and_check_deterministic(self):
        b.build(self.root, self.output)
        first = self.output.read_bytes()
        timestamp = self.output.stat().st_mtime_ns
        b.build(self.root, self.output, check=True)
        self.assertEqual(self.output.stat().st_mtime_ns, timestamp)
        self.assertEqual(self.output.read_bytes(), first)
        b.build(self.root, self.output)
        self.assertEqual(self.output.read_bytes(), first)

    def test_real_sources_self_play(self):
        with patch.object(b, "atomic_write", wraps=b.atomic_write) as publish:
            b.build(b.ROOT, self.output, verify=True)
            publish.assert_called_once()
        self.assertEqual(self.output.read_text(), b.assemble(b.ROOT))


if __name__ == "__main__":
    unittest.main()
