"""Turn the music collections that come with music21 into one song per line, for the benchmark.

    pip install music21==10.5.3
    python benchmark/prepare.py benchmark/songs.jsonl

The Essen folk song collection may be used and shared for non-commercial purposes, and its exact
legal status is unclear. That's why the songs are fetched here and are not part of this repository.
"""

import json
import sys
import warnings
from pathlib import Path

import music21
from music21 import converter

warnings.filterwarnings("ignore")
CORPUS = Path(music21.__file__).parent / "corpus"


def notes_of(score):
    found = []
    for part in score.parts or [score]:
        for element in part.flatten().stripTies().notes:
            length = float(element.duration.quarterLength)
            if length > 0:  # Grace notes take no time.
                found += [[round(float(element.offset), 4), round(length, 4), pitch.midi] for pitch in element.pitches]
    return sorted(found)


def songs():
    for file in sorted((CORPUS / "essenFolksong").glob("*.abc")):
        parsed = converter.parse(file)
        for number, score in enumerate(getattr(parsed, "scores", None) or [parsed], 1):
            yield "folk", f"{file.stem}/{number}", score
    for file in sorted((CORPUS / "bach").glob("bwv*.mxl")):
        yield "chorale", file.stem, converter.parse(file)


def main():
    kept = skipped = 0
    with open(sys.argv[1], "w", encoding="utf-8") as out:
        for collection, name, score in songs():
            notes = notes_of(score)
            # Fragments of a few notes would only inflate the count of solved songs.
            if len(notes) < 16 or len({n[2] for n in notes}) < 3:
                skipped += 1
                continue
            kept += 1
            out.write(json.dumps({"collection": collection, "name": name, "notes": notes}, separators=(",", ":")) + "\n")
    print(f"{kept} songs written, {skipped} skipped (too short)")


if __name__ == "__main__":
    main()
