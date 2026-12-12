import importlib.util
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location('runner', Path(__file__).parents[1] / 'run_benchmarks.py')
runner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(runner)


class RuntimeRunnerTest(unittest.TestCase):
    def test_rejects_mismatched_profile_and_missing_forge_library(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            profile = root / 'forge.json'
            profile.write_text(json.dumps({'id': '1.20.1-forge-47.4.29', 'libraries': [
                {'name': 'net.minecraftforge:fmlloader:1.20.1-47.4.29',
                 'downloads': {'artifact': {'path': 'missing.jar'}}}]}))
            vanilla = root / 'vanilla.json'
            vanilla.write_text(json.dumps({'libraries': []}))
            with patch.object(runner, 'MC_VANILLA_JSON', vanilla), patch.object(runner, 'MC_LIBRARIES', root):
                with self.assertRaisesRegex(ValueError, 'does not match'):
                    runner.build_classpath(profile, '47.4.22')
                with self.assertRaisesRegex(FileNotFoundError, 'Missing Forge profile library'):
                    runner.build_classpath(profile, '47.4.29')

    def test_command_uses_selected_forge_version(self):
        with patch.object(runner, 'build_classpath', return_value='test-classpath'):
            cmd = runner.build_command(Path('game'), 'World', 'stationary', Path('out'), 20, 20, {},
                                       forge_json=Path('profile.json'), forge_version='47.4.29')
        self.assertEqual('47.4.29', cmd[cmd.index('--fml.forgeVersion') + 1])
        self.assertEqual('1.20.1-forge-47.4.29', cmd[cmd.index('--version') + 1])

    def test_refuses_existing_world_and_unsafe_names(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / 'source'
            source.mkdir()
            target = root / 'game' / 'saves' / 'World'
            target.mkdir(parents=True)
            marker = target / 'keep'
            marker.write_text('preserved')
            with self.assertRaisesRegex(ValueError, 'existing world'):
                runner.reset_world(source, root / 'game', 'World')
            self.assertEqual('preserved', marker.read_text())
            for name in ('../outside', '..', 'x\\y'):
                with self.subTest(name=name), self.assertRaises(ValueError):
                    runner.reset_world(source, root / 'game', name)

    def test_refuses_existing_output_before_launch(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / 'trial_results').mkdir()
            marker = root / 'trial_results' / 'keep'
            marker.write_text('preserved')
            with self.assertRaisesRegex(ValueError, 'previous trial'):
                runner.run_single(root / 'game', root / 'world', 'World', 'stationary', root,
                                  'trial', 20, 20, {})
            self.assertEqual('preserved', marker.read_text())


if __name__ == '__main__':
    unittest.main()
