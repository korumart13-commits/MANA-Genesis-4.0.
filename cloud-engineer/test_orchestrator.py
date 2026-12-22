import unittest

import agent_orchestrator as orchestrator


class HierarchicalPlannerTests(unittest.TestCase):
    def test_plan_requires_every_path_exactly_once(self):
        plan = '{"tasks":[{"role":"android","objective":"Update Android","paths":["os/core/src/main/A.kt"]}]}'
        result = orchestrator._parse_plan(plan, ["os/core/src/main/A.kt"])
        self.assertEqual(result[0]["role"], "android")

    def test_plan_rejects_overlapping_file_ownership(self):
        plan = '{"tasks":[{"role":"android","objective":"A","paths":["os/core/src/main/A.kt"]},{"role":"tests","objective":"B","paths":["os/core/src/main/A.kt"]}]}'
        with self.assertRaises(ValueError):
            orchestrator._parse_plan(plan, ["os/core/src/main/A.kt"])

    def test_plan_rejects_missing_paths(self):
        plan = '{"tasks":[{"role":"android","objective":"A","paths":["os/core/src/main/A.kt"]}]}'
        with self.assertRaises(ValueError):
            orchestrator._parse_plan(plan, ["os/core/src/main/A.kt", "os/core/src/test/A.kt"])

    def test_plan_rejects_unknown_role(self):
        plan = '{"tasks":[{"role":"root","objective":"A","paths":["os/core/src/main/A.kt"]}]}'
        with self.assertRaises(ValueError):
            orchestrator._parse_plan(plan, ["os/core/src/main/A.kt"])

    def test_plan_rejects_untrusted_path_injection(self):
        plan = '{"tasks":[{"role":"android","objective":"A","paths":["../../etc/passwd"]}]}'
        with self.assertRaises(ValueError):
            orchestrator._parse_plan(plan, ["os/core/src/main/A.kt"])

    def test_plan_accepts_disjoint_parallel_ownership(self):
        plan = '{"tasks":[{"role":"android","objective":"A","paths":["os/core/src/main/A.kt"]},{"role":"tests","objective":"B","paths":["os/core/src/test/A.kt"]}]}'
        result = orchestrator._parse_plan(
            plan, ["os/core/src/main/A.kt", "os/core/src/test/A.kt"]
        )
        self.assertEqual(len(result), 2)
        self.assertNotEqual(set(result[0]["paths"]), set(result[1]["paths"]))

    def test_specialist_roles_are_explicit_and_bounded(self):
        self.assertIn("android", orchestrator.SPECIALISTS)
        self.assertIn("security", orchestrator.SPECIALISTS)
        self.assertIn("systems", orchestrator.SPECIALISTS)
        self.assertIn("novel", orchestrator.SPECIALISTS["systems"])
        self.assertNotIn("unrestricted", orchestrator.SPECIALISTS)

    def test_policy_profiles_are_bounded_and_actionable(self):
        self.assertIn("balanced", orchestrator.POLICY_PROFILES)
        self.assertIn("strict", orchestrator.POLICY_PROFILES)
        self.assertIn("authorized testing", orchestrator.POLICY_PROFILES["balanced"])
        self.assertIn("least privilege", orchestrator.POLICY_PROFILES["strict"])


if __name__ == "__main__":
    unittest.main()
