"""Synthetic, no-provider checks for the local-only tree reconciliation."""
import unittest
from verify_genesis_merge_plan import KNOWN, PIN_GAME, PIN_OFFICIAL, combine, digest

def b(c):
    return "100644", c*40

class Reconciliation(unittest.TestCase):
    def setUp(self):
        self.main={"README.md":b("a"),"LICENSE":b("b"),"ordinary":b("c")}
        self.game={**self.main, KNOWN:("100644",PIN_GAME),"ordinary":b("d"),"new_game":b("f")}
        self.official={**self.main,KNOWN:("100644",PIN_OFFICIAL),"new_signing":b("e")}

    def test_exact_selection(self):
        chosen, overlaps=combine(self.main,self.game,self.official)
        self.assertEqual(overlaps,[KNOWN])
        self.assertEqual(chosen[KNOWN],("100644",PIN_OFFICIAL))
        self.assertEqual(chosen["ordinary"],b("d"))
        self.assertEqual(chosen["new_signing"],b("e"))
        self.assertEqual(chosen["new_game"],b("f"))

    def test_other_conflict_rejected(self):
        self.official["ordinary"]=b("e")
        with self.assertRaisesRegex(ValueError,"ordinary"):
            combine(self.main,self.game,self.official)

    def test_unknown_validator_revision_rejected(self):
        self.official[KNOWN]=b("a")
        with self.assertRaisesRegex(ValueError,"capture_png"):
            combine(self.main,self.game,self.official)

    def test_protected_combined_change_rejected(self):
        self.game["README.md"]=b("d")
        with self.assertRaisesRegex(ValueError,"README"):
            combine(self.main,self.game,self.official)

    def test_empty_git_tree(self):
        self.assertEqual(digest({}),"4b825dc642cb6eb9a060e54bf8d69288fbee4904")

if __name__=="__main__":
    unittest.main()
