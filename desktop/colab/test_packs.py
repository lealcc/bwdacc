import ast
import json
from pathlib import Path
import unittest

from packs import checked_graph, FIRST_IMAGE, gpu_profile, PACKS, pack_plan


HERE = Path(__file__).resolve().parent
ASSETS = HERE.parents[1] / "app/src/main/assets/workflows"


class PackTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        book = json.loads((HERE / "bwdacc.ipynb").read_text(encoding="utf-8"))
        code = [cell for cell in book["cells"] if cell["cell_type"] == "code"]
        assert len(code) == 1 and not code[0]["outputs"] and book["metadata"]["colab"]["private_outputs"]
        tree = ast.parse("".join(code[0]["source"]))
        cls.resources = next(ast.literal_eval(stmt.value) for stmt in tree.body if isinstance(stmt, ast.Assign)
                             and getattr(stmt.targets[0], "id", "") == "PACK_RESOURCES")
        cls.catalog, cls.media = [json.loads((ASSETS / name).read_text(encoding="utf-8"))
                                  for name in ("catalog.json", "media-operations.json")]

    def plan(self, name, profile):
        return pack_plan(name, profile, self.catalog, self.media, self.resources)

    def test_all_supported_profiles_verify_graphs_and_weights(self):
        for pack in PACKS:
            for profile in ("8", "16", "24", "24plus"):
                with self.subTest(pack=pack, profile=profile):
                    try:
                        plan = self.plan(pack, profile)
                    except ValueError:
                        self.assertIn(profile, ("8", "16"))
                        continue
                    for path, digest in plan["graphs"].items():
                        data = (ASSETS / path).read_bytes().replace(b"\r\n", b"\n")
                        self.assertIsInstance(checked_graph(data, digest), dict)
                        with self.assertRaises(ValueError):
                            checked_graph(data + b" ", digest)
                    self.assertTrue(plan["graphs"] or plan["nodes"])
                    for asset in plan["models"].values():
                        self.assertGreater(asset["bytes"], 0)
                        self.assertRegex(asset["sha256"], r"^[a-f0-9]{64}$")
                        self.assertTrue(asset["destination"].startswith("models/"))
                        self.assertNotIn("..", Path(asset["destination"]).parts)
                        self.assertTrue(asset.get("url", "").startswith("https://") or asset.get("source") == "existing_installation")

    def test_starter_and_turbo_profiles(self):
        self.assertEqual(gpu_profile(14.6), "16")
        self.assertEqual(gpu_profile(22.4), "24")
        self.assertEqual(gpu_profile(39.5), "24plus")
        self.assertEqual(len(self.plan(FIRST_IMAGE, "16")["models"]), 3)
        for prefix in ("Imagem rápida", "Imagem com texto", "Fotografia", "Criar, animar", "Editar clipes"):
            name = next(k for k in PACKS if k.startswith(prefix))
            self.assertTrue(any(key.startswith("loras/") for key in self.plan(name, "24")["models"]))
        with self.assertRaises(ValueError):
            self.plan(next(k for k in PACKS if k.startswith("Fotografia")), "16")
