from hashlib import sha256
from unittest import TestCase, main
from unittest.mock import patch

from check_release_memorial import MAX_DOCUMENT, require_preserved

BLOCK = b"## In memory\n\nA private dedication fixture.  \nRemembered always.\n"
README = b"# Project\n\n" + BLOCK + b"\nLicense\n"
NOTES = b"# Release\n\n" + BLOCK


class MemorialTests(TestCase):
    def setUp(self):
        pin = patch("check_release_memorial.PIN", sha256(BLOCK).hexdigest())
        pin.start()
        self.addCleanup(pin.stop)

    def test_exact_block_varying_context(self):
        self.assertEqual(require_preserved(README, NOTES), sha256(BLOCK).hexdigest())

    def test_preserves_spaces_line_endings_and_exact_case(self):
        for variant in (NOTES.replace(b"  \n", b" \n"), NOTES.replace(b"fixture", b"Fixture"),
                        NOTES.replace(b"\n", b"\r\n"), NOTES[:-1]):
            with self.subTest(length=len(variant)), self.assertRaises(ValueError):
                require_preserved(README, variant)

    def test_no_duplicate_or_oversized_document(self):
        for variant in (NOTES + b"\n" + BLOCK, NOTES + b"a" * MAX_DOCUMENT):
            with self.assertRaises(ValueError):
                require_preserved(README, variant)

    def test_changing_both_does_not_pass_the_pin(self):
        with self.assertRaises(ValueError):
            require_preserved(README.replace(b"private", b"public"), NOTES.replace(b"private", b"public"))


if __name__ == "__main__":
    main()
