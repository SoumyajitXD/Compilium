import importlib.util
from pathlib import Path
import tempfile
import unittest
import zipfile

spec = importlib.util.spec_from_file_location("conflicts", Path(__file__).parents[1] / "check_renderer_conflicts.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


def jar(path, ids):
    text = "modLoader = 'javafml'\n" + "".join(f"[[mods]]\nmodId = '{x}'\n" for x in ids)
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("META-INF/mods.toml", text)


class ConflictTests(unittest.TestCase):
    def test_duplicate_renderer_ids_and_normal_extension(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            jar(root / "compilium.jar", ["compilium", "embeddium", "rubidium"])
            jar(root / "oculus.jar", ["oculus"])
            owners, conflicts, errors = module.inspect(root)
            self.assertFalse(conflicts)
            self.assertFalse(errors)
            jar(root / "official.jar", ["embeddium", "rubidium"])
            owners, conflicts, errors = module.inspect(root)
            self.assertEqual(set(conflicts), {"embeddium", "rubidium"})
            self.assertEqual(len(conflicts["embeddium"]), 2)
            self.assertFalse(errors)

    def test_broken_jar_fails_closed_and_non_forge_jar_is_ignored(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "broken.jar").write_bytes(b"not a zip")
            with zipfile.ZipFile(root / "other.jar", "w") as z:
                z.writestr("file", "content")
            _, conflicts, errors = module.inspect(root)
            self.assertFalse(conflicts)
            self.assertEqual(len(errors), 1)
            self.assertIn("broken.jar", errors[0])

if __name__ == "__main__":
    unittest.main()
