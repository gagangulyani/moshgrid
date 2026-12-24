import unittest

from tools.release_gate import check_help_wording as w

PATH = "app/src/main/java/com/bitchat/android/mosh/Notices.kt"


def found(source, allow=frozenset()):
    return [raw for _, raw in w.hits(PATH, source, allow)]


class HelpWordingTest(unittest.TestCase):
    def test_template_text_still_counts(self):
        self.assertEqual(found('val a = "$name\'s alert has ended"'), ["$name's alert has ended"])
        self.assertEqual(found('val a = "${x} alerted"'), ["${x} alerted"])
        self.assertEqual(found('val a = "get each other\'s Alerts"'), ["get each other's Alerts"])

    def test_template_parts_are_dropped(self):
        self.assertEqual(found('val a = "${alerts.size} friends need help"'), [])
        self.assertEqual(found('val a = "$alerts friends"'), [])

    def test_allowlisted_identifier_passes(self):
        self.assertEqual(found('fun key() = "alert:$id"'), ["alert:$id"])
        self.assertEqual(found('fun key() = "alert:$id"', {(PATH, "alert:$id")}), [])
        # The allowlist is per file: the same literal elsewhere still fails.
        self.assertEqual(w.hits("app/src/main/Other.kt", 'val k = "alert:$id"', {(PATH, "alert:$id")}), [(1, "alert:$id")])

    def test_comments_and_chars_are_skipped(self):
        self.assertEqual(found('// "Alert friends"\n/* an "alert" /* nested */ still "alert" */ val c = \'"\'\nval d = "Help"'), [])

    def test_raw_strings_and_nested_literals(self):
        self.assertEqual(found('val r = """\n  Your Alert is on\n"""'), ["\n  Your Alert is on\n"])
        self.assertEqual(found('val n = "${if (on) "alerting" else "x"} now"'), ["alerting"])
        self.assertEqual(found('val ok = "Help is on"; val e = "a \\" alert"'), ['a \\" alert'])

    def test_line_numbers(self):
        self.assertEqual(w.hits(PATH, 'val a = 1\n\nval b = "Alerts"', set()), [(3, "Alerts")])

    def test_words_inside_other_words_pass(self):
        self.assertEqual(found('val a = "alertness"; val b = "AlertProof"'), [])

    def test_strings_xml_values(self):
        xml = '<resources>\n<string name="tile_alert">Help</string>\n<string name="x">Alert my friends</string>\n</resources>'
        self.assertEqual(w.xml_hits(xml), [(3, "Alert my friends")])


if __name__ == "__main__":
    unittest.main()
