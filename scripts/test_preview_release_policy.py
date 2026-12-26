import unittest
from preview_release_policy import should_publish, version


def gradle(code, name):
    return f'versionCode = {code}\nversionName = "{name}-poc"\n'


class PreviewReleasePolicyTest(unittest.TestCase):
    def setUp(self):
        self.base = gradle(43, "0.2.39")

    def test_newer_name_and_code(self):
        self.assertTrue(should_publish(self.base, gradle(45, "0.2.41"), "Feature"))
        self.assertTrue(should_publish(self.base, gradle(44, "0.10.0"), "Feature"))

    def test_unchanged_or_partial_version(self):
        for code, name in [(43, "0.2.39"), (44, "0.2.39"), (43, "0.2.40"),
                           (42, "0.2.40"), (44, "0.2.38")]:
            self.assertFalse(should_publish(self.base, gradle(code, name), "Feature"))

    def test_visual_review_never_publishes(self):
        self.assertFalse(should_publish(self.base, gradle(45, "0.2.41"), "visual-review: capture"))

    def test_invalid_or_ambiguous_configuration_fails_closed(self):
        for text in ("", gradle(44, "0.2.40") * 2, 'versionCode = 0\nversionName = "0.2.40-poc"'):
            with self.assertRaises(ValueError):
                version(text)


if __name__ == "__main__":
    unittest.main()
