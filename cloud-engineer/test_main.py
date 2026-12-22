import unittest

import main


class CloudEngineerTests(unittest.TestCase):
    def test_extract_response_text_from_responses_output(self):
        payload = {
            "output": [
                {"content": [{"type": "output_text", "text": "first"}]},
                {"content": [{"type": "output_text", "text": "second"}]},
            ]
        }
        self.assertEqual(main.extract_response_text(payload), "first\nsecond")

    def test_malformed_output_payload_returns_empty_text(self):
        self.assertEqual(main.extract_response_text({"output": None}), "")
        self.assertEqual(main.extract_response_text({"output": "not-a-list"}), "")

    def test_direct_output_text_takes_precedence(self):
        self.assertEqual(
            main.extract_response_text({"output_text": "direct", "output": []}),
            "direct",
        )

    def test_model_result_requires_typed_fields(self):
        raw = '{"summary":"ok","unifiedDiff":"diff","testPlan":["run tests"],"riskNotes":[]}'
        self.assertEqual(main.parse_model_result(raw)["summary"], "ok")

    def test_model_result_rejects_non_string_test_plan(self):
        raw = '{"summary":"ok","unifiedDiff":"diff","testPlan":[{"command":"unsafe"}],"riskNotes":[]}'
        with self.assertRaises(ValueError):
            main.parse_model_result(raw)

    def test_model_result_rejects_oversized_patch(self):
        raw = __import__("json").dumps({
            "summary": "ok", "unifiedDiff": "x" * (main.MAX_PATCH_CHARS + 1),
            "testPlan": ["run tests"], "riskNotes": []
        })
        with self.assertRaises(ValueError):
            main.parse_model_result(raw)

    def test_secret_redaction(self):
        redacted = main.redact("OPENAI_API_KEY=sk-abcdefghijklmnopqrstuvwxyz")
        self.assertNotIn("abcdefghijklmnopqrstuvwxyz", redacted)
        self.assertIn("[REDACTED]", redacted)

    def test_path_traversal_is_rejected(self):
        for path in ("../README.md", "/etc/passwd", "docs/../../README.md"):
            with self.subTest(path=path):
                with self.assertRaises(ValueError):
                    main.safe_repo_file(path)

    def test_unapproved_root_is_rejected(self):
        with self.assertRaises(ValueError):
            main.safe_repo_file("kernel/README.md")

    def test_policy_profiles_cover_balanced_and_strict_modes(self):
        self.assertIn("balanced", main.POLICY_PROFILES)
        self.assertIn("strict", main.POLICY_PROFILES)
        self.assertIn("ordinary software engineering", main.POLICY_PROFILES["balanced"])
        self.assertIn("least privilege", main.POLICY_PROFILES["strict"])


if __name__ == "__main__":
    unittest.main()
