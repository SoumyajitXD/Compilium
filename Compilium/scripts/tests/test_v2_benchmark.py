import importlib.util, json, tempfile, unittest
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("v2", Path(__file__).parents[1] / "v2_benchmark.py")
v2 = importlib.util.module_from_spec(SPEC); SPEC.loader.exec_module(v2)

def valid_evidence():
    return {"sessionValid": True, "invalidReason": None, "mode": "stationary", "motionEvidence": {
        "samples": 1200, "start": [0, 64, 0, 90, 0], "end": [0, 64, 0, 90, 0],
        "maxDisplacementBlocks": 0, "maxYawDeltaDegrees": 0, "maxPitchDeltaDegrees": 0}}

class V2BenchmarkTest(unittest.TestCase):
    def test_percentile_is_frametime_order_statistic(self): self.assertEqual(40, v2.percentile([10, 20, 30, 40], .95))
    def test_bootstrap_is_deterministic(self): self.assertEqual(v2.bootstrap_ci([1, 2, 3], 7), v2.bootstrap_ci([1, 2, 3], 7))
    def test_balanced_order_has_both_orders(self):
        blocks = v2.balanced_order(18, 9, "control-a", "control-b")
        self.assertEqual(9, blocks.count("control-a,control-b")); self.assertEqual(9, blocks.count("control-b,control-a"))
    def test_missing_or_startup_telemetry_rejected(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "bad.json"; path.write_text(json.dumps({"phase":"SETTLE"}))
            with self.assertRaises(ValueError): v2.validate_result(path)
    def test_measurement_telemetry_accepted(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "good.json"; path.write_text(json.dumps({key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {"recorderModId":"neutralbenchmarkrecorder", "phase":"COMPLETE", "frameCount":600, "frameEndTimestampsNanos":[i * 1000000 for i in range(601)]}))
            self.assertEqual("COMPLETE", v2.validate_result(path)["phase"])
    def test_rejects_nonmonotonic_and_inconsistent_telemetry(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "bad.json"
            data = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {"recorderModId":"neutralbenchmarkrecorder", "phase":"COMPLETE", "frameCount":600, "frameEndTimestampsNanos":[i * 1000000 for i in range(601)]}
            data["frameEndTimestampsNanos"][2] = data["frameEndTimestampsNanos"][1]
            path.write_text(json.dumps(data))
            with self.assertRaises(ValueError): v2.validate_result(path)
            data["frameEndTimestampsNanos"][2] = 2000000
            data["p99FrameMs"] = 2
            path.write_text(json.dumps(data))
            with self.assertRaises(ValueError): v2.validate_result(path)
    def test_long_frame_is_included_in_worst_frame(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "long.json"
            timestamps = [i * 1000000 for i in range(600)] + [10_599_000_000]
            data = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {"recorderModId":"neutralbenchmarkrecorder", "phase":"COMPLETE", "frameCount":600, "frameEndTimestampsNanos":timestamps, "worstFrameMs":10000}
            path.write_text(json.dumps(data))
            self.assertEqual(10000, v2.validate_result(path)["worstFrameMs"])
    def test_fps_uses_elapsed_time_and_slowest_one_percent(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "fps.json"
            durations = [1_000_000] * 594 + [10_000_000] * 6
            timestamps = [0]
            for duration in durations:
                timestamps.append(timestamps[-1] + duration)
            data = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {
                "recorderModId": "neutralbenchmarkrecorder", "phase": "COMPLETE",
                "frameCount": 600, "frameEndTimestampsNanos": timestamps,
                "p99FrameMs": 1, "worstFrameMs": 10,
            }
            path.write_text(json.dumps(data))
            result = v2.validate_result(path)
            self.assertAlmostEqual(600 / .654, result["averageFps"])
            self.assertEqual(6, result["onePercentLowFrameCount"])
            self.assertAlmostEqual(100, result["onePercentLowFps"])
    def test_deterministic_stall_smoke(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "smoke.json"
            timestamps = [0]
            for duration in [10_000_000] * 594 + [1_000_000_000] * 6:
                timestamps.append(timestamps[-1] + duration)
            data = {key: 10 for key in v2.REQUIRED_RESULT} | valid_evidence() | {
                "recorderModId": "neutralbenchmarkrecorder", "recorderVersion": "1.0.0", "phase": "COMPLETE",
                "frameCount": 600, "frameEndTimestampsNanos": timestamps, "worstFrameMs": 1000}
            path.write_text(json.dumps(data))
            result = v2.validate_result(path)
            self.assertAlmostEqual(600 / 11.94, result["averageFps"])
            self.assertEqual(1, result["onePercentLowFps"])
            self.assertEqual((10, 10, 1000), (result["p95FrameMs"], result["p99FrameMs"], result["worstFrameMs"]))
    def test_rejects_invalid_incomplete_or_moving_session(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "bad.json"
            base = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {
                "recorderModId": "neutralbenchmarkrecorder", "phase": "COMPLETE",
                "frameCount": 600, "frameEndTimestampsNanos": [i * 1000000 for i in range(601)]}
            for change in ({"sessionValid": False}, {"sessionValid": None}, {"motionEvidence": {}},
                           {"motionEvidence": valid_evidence()["motionEvidence"] | {"maxYawDeltaDegrees": .2}}):
                path.write_text(json.dumps(base | change))
                with self.assertRaises(ValueError): v2.validate_result(path)
    def test_comparisons_reject_duplicate_and_different_cameras(self):
        with tempfile.TemporaryDirectory() as temp:
            paths = [Path(temp) / f"{i}.json" for i in range(4)]
            for i, path in enumerate(paths):
                data = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {
                    "recorderModId": "neutralbenchmarkrecorder", "phase": "COMPLETE", "frameCount": 600,
                    "frameEndTimestampsNanos": [i + j * 1000000 for j in range(601)]}
                path.write_text(json.dumps(data))
            with self.assertRaisesRegex(ValueError, "duplicate"):
                v2.summarize_pairs(paths[:2], [paths[0], paths[3]], "medianFrameMs", 1)
            data["motionEvidence"]["start"][0] = 1
            paths[3].write_text(json.dumps(data))
            with self.assertRaisesRegex(ValueError, "camera"):
                v2.summarize_pairs(paths[:2], paths[2:], "medianFrameMs", 1)
    def test_provision_refuses_existing_role_and_preserves_contents(self):
        import argparse
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp); target = root / "output" / "control-a"; target.mkdir(parents=True)
            sentinel = target / "keep.txt"; sentinel.write_text("preserve")
            args = argparse.Namespace(base=str(root / "base"), world=str(root / "world"), output=str(root / "output"), production_jar=str(root / "production.jar"), recorder_jar=str(root / "recorder.jar"), forge_version="47.4.29")
            with self.assertRaises(ValueError): v2.provision(args)
            self.assertEqual("preserve", sentinel.read_text())
    def test_provision_records_explicit_forge_version(self):
        import argparse, zipfile
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "base" / "mods").mkdir(parents=True)
            (root / "world").mkdir()
            (root / "world" / "fixture.dat").write_text("fixture")
            for name in ("production.jar", "recorder.jar"):
                with zipfile.ZipFile(root / name, "w") as archive:
                    entry = "com/soumyajit/compilium/Compilium.class" if name == "production.jar" else "placeholder"
                    archive.writestr(entry, name)
            args = argparse.Namespace(base=str(root / "base"), world=str(root / "world"),
                output=str(root / "output"), production_jar=str(root / "production.jar"),
                recorder_jar=str(root / "recorder.jar"), forge_version="47.4.29")
            v2.provision(args)
            metadata = json.loads((root / "output" / "control-a" / "benchmark-metadata.json").read_text())
            self.assertEqual("47.4.29", metadata["forge"])
            args.output = str(root / "other")
            args.forge_version = "unknown"
            with self.assertRaisesRegex(ValueError, "actual Forge version"):
                v2.provision(args)
    def test_neutral_recorder_namespace_is_not_production_contamination(self):
        import zipfile
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "recorder.jar"
            with zipfile.ZipFile(path, "w") as jar:
                jar.writestr("io/compilium/benchmarkrecorder/Recorder.class", b"x")
                jar.writestr("META-INF/mods.toml", '[[mods]]\nmodId="neutralbenchmarkrecorder"\ndescription="No Compilium optimization"')
            self.assertFalse(v2.jar_has_compilium(path))
            with zipfile.ZipFile(path, "a") as jar:
                jar.writestr("com/soumyajit/compilium/Main.class", b"x")
            self.assertTrue(v2.jar_has_compilium(path))
    def test_control_jar_contamination_detected(self):
        with tempfile.TemporaryDirectory() as temp:
            mods = Path(temp) / "mods"; mods.mkdir(); (mods / "compilium.jar").write_bytes(b"x")
            self.assertTrue(v2.contamination(Path(temp), "control-a"))
    def test_presentmon_v2_compact_headers_are_mapped(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "presentmon.csv"
            path.write_text("Application,ProcessID,SwapChainAddress,MsBetweenPresents,MsCPUBusy,MsCPUWait,MsGPUTime,MsGPUBusy,MsGPUWait,DisplayedTime,DisplayLatency,DroppedFrames\njavaw.exe,1,0x1,1,2,3,4,5,6,7,0,0\n", encoding="utf-8")
            result = v2.presentmon_summary(path)
            self.assertEqual([], result["unavailableRequestedMetrics"])
            self.assertEqual(["MsCPUBusy"], result["availableMetrics"]["CPU Busy"])

    def test_point_one_percent_low_and_direction_polarity(self):
        with tempfile.TemporaryDirectory() as temp:
            left, right = [], []
            for idx in range(2):
                p_l = Path(temp) / f"l{idx}.json"
                p_r = Path(temp) / f"r{idx}.json"
                d_l = [10_000_000] * 999 + [100_000_000]
                d_r = [8_000_000] * 999 + [50_000_000]
                for p, d, offset in ((p_l, d_l, idx), (p_r, d_r, idx + 10)):
                    ts = [offset]
                    for val in d:
                        ts.append(ts[-1] + val)
                    med = 10.0 if p == p_l else 8.0
                    worst = 100.0 if p == p_l else 50.0
                    p.write_text(json.dumps({
                        "recorderModId": "neutralbenchmarkrecorder", "recorderVersion": "1.1.0",
                        "phase": "COMPLETE", "mode": "stationary", "sessionValid": True, "invalidReason": None,
                        "measurementTicks": 1200, "motionEvidence": valid_evidence()["motionEvidence"],
                        "frameCount": 1000, "frameEndTimestampsNanos": ts,
                        "medianFrameMs": med, "p90FrameMs": med, "p95FrameMs": med, "p99FrameMs": med,
                        "p999FrameMs": med, "worstFrameMs": worst,
                    }))
                left.append(p_l); right.append(p_r)
            res = v2.validate_result(left[0])
            self.assertAlmostEqual(10.0, res["pointOnePercentLowFps"], places=3)
            fps_summary = v2.summarize_pairs(left, right, "averageFps", 42)
            self.assertEqual("improved", fps_summary["direction"])
            ms_summary = v2.summarize_pairs(left, right, "medianFrameMs", 42)
            self.assertEqual("improved", ms_summary["direction"])

    def test_traversal_requires_movement_and_rotation_forbids_translation(self):
        with tempfile.TemporaryDirectory() as temp:
            p = Path(temp) / "trav.json"
            base = {key: 1 for key in v2.REQUIRED_RESULT} | valid_evidence() | {
                "recorderModId": "neutralbenchmarkrecorder", "phase": "COMPLETE",
                "mode": "traversal", "frameCount": 600,
                "frameEndTimestampsNanos": [i * 1_000_000 for i in range(601)],
            }
            p.write_text(json.dumps(base))
            with self.assertRaisesRegex(ValueError, "move"):
                v2.validate_result(p)
            base["mode"] = "rotation"
            base["motionEvidence"]["maxDisplacementBlocks"] = 0.5
            p.write_text(json.dumps(base))
            with self.assertRaisesRegex(ValueError, "translated"):
                v2.validate_result(p)

if __name__ == "__main__": unittest.main()
