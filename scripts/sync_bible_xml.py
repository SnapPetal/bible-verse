#!/usr/bin/env python3
"""Fetch and normalize Bible XML data from upstream sources.

Sources:
  - English (BSB): Berean Standard Bible USFX from eBible.org (CC0 Public Domain)
  - Greek (Vamvas): Neophytos Vamvas 1770 from Beblia/Holy-Bible-XML-Format (Public Domain)
"""

import argparse
import io
from pathlib import Path
import re
import urllib.request
import xml.sax
import xml.sax.handler
from xml.sax.saxutils import escape
import zipfile

BSB_USFX_URL = "https://ebible.org/Scriptures/engbsb_usfx.zip"
GREEK_XML_URL = "https://raw.githubusercontent.com/Beblia/Holy-Bible-XML-Format/master/GreekBible.xml"
DEFAULT_OUTPUT_DIR = Path(__file__).resolve().parents[1] / "src/main/resources/bible"

BOOK_CODES = (
    "GEN", "EXO", "LEV", "NUM", "DEU", "JOS", "JDG", "RUT", "1SA", "2SA",
    "1KI", "2KI", "1CH", "2CH", "EZR", "NEH", "EST", "JOB", "PSA", "PRO",
    "ECC", "SNG", "ISA", "JER", "LAM", "EZK", "DAN", "HOS", "JOL", "AMO",
    "OBA", "JON", "MIC", "NAM", "HAB", "ZEP", "HAG", "ZEC", "MAL", "MAT",
    "MRK", "LUK", "JHN", "ACT", "ROM", "1CO", "2CO", "GAL", "EPH", "PHP",
    "COL", "1TH", "2TH", "1TI", "2TI", "TIT", "PHM", "HEB", "JAS", "1PE",
    "2PE", "1JN", "2JN", "3JN", "JUD", "REV",
)
BOOK_INDEX = {code: idx + 1 for idx, code in enumerate(BOOK_CODES)}
SKIP_TAGS = frozenset({"f", "x", "s", "r", "h", "toc", "id"})
BREAK_TAGS = frozenset({"p", "q", "b"})


def normalize_verse_text(raw_text):
    text = re.sub(r"\s+", " ", raw_text).strip()
    text = re.sub(r"\s+([,.;:!?)\u201d\u2019])", r"\1", text)
    text = re.sub(r"([(\u201c\u2018])\s+", r"\1", text)
    text = re.sub(r"\s*\u2014\s*", "\u2014", text)
    return text


class _UsfxVerseHandler(xml.sax.ContentHandler):
    def __init__(self):
        super().__init__()
        self.books = {}
        self._book = None
        self._chapter = None
        self._verse = None
        self._buf = []
        self._skip_depth = 0

    def startElement(self, name, attrs):
        if name == "book":
            code = attrs.get("id", "")
            self._book = BOOK_INDEX.get(code)
            self._chapter = None
        elif name == "c" and self._book is not None:
            self._chapter = int(attrs["id"])
        elif name == "v" and self._book is not None and self._chapter is not None:
            self._verse = int(attrs["id"])
            self._buf = []
            self._skip_depth = 0
        elif name == "ve" and self._verse is not None:
            text = normalize_verse_text("".join(self._buf))
            if not text:
                raise ValueError(f"Empty verse text at book {self._book} {self._chapter}:{self._verse}")
            self.books.setdefault(self._book, {}).setdefault(self._chapter, []).append((self._verse, text))
            self._verse = None
            self._buf = []
        elif self._verse is not None:
            if name in SKIP_TAGS:
                self._skip_depth += 1
            elif self._skip_depth == 0 and name in BREAK_TAGS:
                self._buf.append(" ")

    def endElement(self, name):
        if self._verse is not None and name in SKIP_TAGS:
            self._skip_depth = max(0, self._skip_depth - 1)

    def characters(self, content):
        if self._verse is not None and self._skip_depth == 0:
            self._buf.append(content)


def convert_usfx_to_bible_xml(usfx_bytes):
    parser = xml.sax.make_parser()
    parser.setFeature(xml.sax.handler.feature_external_ges, False)
    parser.setFeature(xml.sax.handler.feature_external_pes, False)
    handler = _UsfxVerseHandler()
    parser.setContentHandler(handler)
    parser.parse(io.BytesIO(usfx_bytes))

    if len(handler.books) != 66:
        raise ValueError(f"Expected 66 books in USFX XML, found {len(handler.books)}")

    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        (
            '<bible translation="Berean Standard Bible (BSB)" '
            'status="Public Domain (CC0)" '
            f'source="{BSB_USFX_URL}">'
        ),
    ]
    for testament_name, book_range in (("Old", range(1, 40)), ("New", range(40, 67))):
        lines.append(f'  <testament name="{testament_name}">')
        for book_num in book_range:
            chapters = handler.books[book_num]
            lines.append(f'    <book number="{book_num}">')
            for chapter_num in sorted(chapters):
                lines.append(f'      <chapter number="{chapter_num}">')
                for verse_num, text in chapters[chapter_num]:
                    lines.append(f'        <verse number="{verse_num}">{escape(text)}</verse>')
                lines.append("      </chapter>")
            lines.append("    </book>")
        lines.append("  </testament>")
    lines.append("</bible>")
    return ("\n".join(lines) + "\n").encode("utf-8")


def extract_usfx_from_zip(zip_bytes):
    with zipfile.ZipFile(io.BytesIO(zip_bytes)) as archive:
        candidates = [name for name in archive.namelist() if name.endswith("_usfx.xml")]
        if len(candidates) != 1:
            raise ValueError(f"Expected one *_usfx.xml entry in zip, found: {candidates}")
        return archive.read(candidates[0])


def download(url):
    request = urllib.request.Request(url, headers={"User-Agent": "bible-verse-sync/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def sync(output_dir=DEFAULT_OUTPUT_DIR, download_fn=download):
    output_dir = Path(output_dir)
    bsb_zip = download_fn(BSB_USFX_URL)
    bsb_xml = convert_usfx_to_bible_xml(extract_usfx_from_zip(bsb_zip))
    greek_xml = download_fn(GREEK_XML_URL)

    bsb_path = output_dir / "bsb/bible.xml"
    greek_path = output_dir / "greek/bible.xml"
    bsb_path.parent.mkdir(parents=True, exist_ok=True)
    greek_path.parent.mkdir(parents=True, exist_ok=True)
    bsb_path.write_bytes(bsb_xml)
    greek_path.write_bytes(greek_xml)
    print(f"Wrote {bsb_path} ({len(bsb_xml):,} bytes)")
    print(f"Wrote {greek_path} ({len(greek_xml):,} bytes)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=DEFAULT_OUTPUT_DIR)
    args = parser.parse_args()
    sync(args.output_dir)


if __name__ == "__main__":
    main()
