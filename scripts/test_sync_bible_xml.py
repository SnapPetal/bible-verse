import io
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile

import sync_bible_xml as sync_mod


def build_minimal_66_book_usfx():
    parts = ['<?xml version="1.0" encoding="utf-8"?><usfx>']
    for idx, code in enumerate(sync_mod.BOOK_CODES, start=1):
        if code == "GEN":
            verse_body = (
                '<w s="H1">And</w> God said, “Let there be light,”'
                '<f caller="+"><fr>1:3</fr><ft>Footnote to drop</ft></f>'
                '<q>and there was light — very good ( indeed ).</q>'
            )
        else:
            verse_body = f"Sample verse for {code}."
        parts.append(
            f'<book id="{code}"><h>Book {idx}</h><c id="1"/>'
            f'<p><v id="1"/>{verse_body}<ve/></p></book>'
        )
    parts.append("</usfx>")
    return "".join(parts).encode("utf-8")


class SyncBibleXmlTests(unittest.TestCase):
    def test_convert_usfx_strips_footnotes_normalizes_punctuation_and_maps_66_books(self):
        out = sync_mod.convert_usfx_to_bible_xml(build_minimal_66_book_usfx())
        root = ET.fromstring(out)
        self.assertEqual(root.attrib["translation"], "Berean Standard Bible (BSB)")
        self.assertEqual(root.attrib["status"], "Public Domain (CC0)")

        books = root.findall(".//book")
        self.assertEqual(len(books), 66)
        gen_1_1 = books[0].find("./chapter[@number='1']/verse[@number='1']").text
        self.assertEqual(
            gen_1_1,
            "And God said, “Let there be light,” and there was light—very good (indeed).",
        )
        rev_1_1 = books[65].find("./chapter[@number='1']/verse[@number='1']").text
        self.assertEqual(rev_1_1, "Sample verse for REV.")

    def test_sync_writes_bsb_and_greek_files(self):
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w") as archive:
            archive.writestr("engbsb_usfx.xml", build_minimal_66_book_usfx())
        zip_bytes = buf.getvalue()
        greek_bytes = b'<?xml version="1.0" encoding="UTF-8"?><bible/>'

        def fake_download(url):
            if url == sync_mod.BSB_USFX_URL:
                return zip_bytes
            if url == sync_mod.GREEK_XML_URL:
                return greek_bytes
            raise AssertionError(f"Unexpected URL: {url}")

        with tempfile.TemporaryDirectory() as tmp:
            sync_mod.sync(Path(tmp), download_fn=fake_download)
            self.assertTrue((Path(tmp) / "bsb/bible.xml").is_file())
            self.assertEqual((Path(tmp) / "greek/bible.xml").read_bytes(), greek_bytes)


if __name__ == "__main__":
    unittest.main()
