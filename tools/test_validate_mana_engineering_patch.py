#!/usr/bin/env python3
"""Unit tests for the fail-closed MANA engineering patch validator."""
import importlib.util
from pathlib import Path
import unittest

MODULE_PATH = Path(__file__).with_name("validate_mana_engineering_patch.py")
SPEC = importlib.util.spec_from_file_location("mana_patch_validator", MODULE_PATH)
VALIDATOR = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(VALIDATOR)

GOOD = """diff --git a/engine/mana-brain/src/main/kotlin/Sample.kt b/engine/mana-brain/src/main/kotlin/Sample.kt
index 1111111..2222222 100644
--- a/engine/mana-brain/src/main/kotlin/Sample.kt
+++ b/engine/mana-brain/src/main/kotlin/Sample.kt
@@ -1 +1 @@
-old
+new
"""

class PatchValidatorTests(unittest.TestCase):
    def assert_rejected(self, patch):
        with self.assertRaises(SystemExit):
            VALIDATOR.validate(patch)

    def test_accepts_single_existing_source_file_update(self):
        self.assertEqual(
            VALIDATOR.validate(GOOD),
            ["engine/mana-brain/src/main/kotlin/Sample.kt"],
        )

    def test_rejects_empty_patch(self):
        self.assert_rejected("")

    def test_rejects_path_traversal(self):
        self.assert_rejected(GOOD.replace("Sample.kt", "../../../tmp/evil.kt"))

    def test_rejects_absolute_path(self):
        self.assert_rejected(GOOD.replace(
            "a/engine/mana-brain/src/main/kotlin/Sample.kt",
            "a/tmp/evil.kt",
        ).replace(
            "b/engine/mana-brain/src/main/kotlin/Sample.kt",
            "b/tmp/evil.kt",
        ))

    def test_rejects_unapproved_root(self):
        self.assert_rejected(GOOD.replace("engine/mana-brain/src/main/kotlin/", "app/src/"))

    def test_rejects_unsupported_extension(self):
        self.assert_rejected(GOOD.replace("Sample.kt", "build.gradle.kts"))

    def test_rejects_secret_named_file(self):
        self.assert_rejected(GOOD.replace("Sample.kt", "api_token.json"))

    def test_rejects_generated_directory(self):
        self.assert_rejected(GOOD.replace("src/main/kotlin/", "src/main/build/"))

    def test_rejects_binary_patch(self):
        self.assert_rejected(GOOD + "\nGIT binary patch\n")

    def test_rejects_file_mode_change(self):
        self.assert_rejected(GOOD.replace(
            "index 1111111..2222222 100644",
            "old mode 100644\nnew mode 100755",
        ))

    def test_rejects_rename(self):
        self.assert_rejected(GOOD + "rename from old.kt\nrename to new.kt\n")

    def test_rejects_submodule(self):
        self.assert_rejected(GOOD + "index 1111111..2222222 160000\n")

    def test_rejects_file_creation(self):
        self.assert_rejected(GOOD.replace("--- a/engine/", "--- /dev/null\n+++ b/engine/"))

    def test_rejects_duplicate_file(self):
        self.assert_rejected(GOOD + GOOD)

    def test_rejects_malformed_git_header(self):
        self.assert_rejected(GOOD.replace(
            "diff --git a/engine/mana-brain/src/main/kotlin/Sample.kt b/engine/mana-brain/src/main/kotlin/Sample.kt",
            "diff --git malformed",
        ))

    def test_rejects_missing_hunk(self):
        self.assert_rejected(GOOD.replace("@@ -1 +1 @@", "not-a-hunk"))

    def test_rejects_more_than_file_limit(self):
        many = []
        for i in range(13):
            path = f"engine/mana-brain/src/main/kotlin/File{i}.kt"
            many.append(f"diff --git a/{path} b/{path}\nindex 1111111..2222222 100644\n--- a/{path}\n+++ b/{path}\n@@ -1 +1 @@\n-a\n+b\n")
        self.assert_rejected("".join(many))

    def test_rejects_oversized_input(self):
        self.assert_rejected(GOOD + (" " * VALIDATOR.MAX_CHARS))

    def test_rejects_nul_byte(self):
        self.assert_rejected(GOOD + "\0")

if __name__ == "__main__":
    unittest.main()
