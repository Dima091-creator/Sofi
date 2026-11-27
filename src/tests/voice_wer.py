"""Word and character error rates per engine from SofiVoiceLab results.jsonl and reference .txt files.

Usage: python -X utf8 voice_wer.py results.jsonl REF_DIR
Reference for "uz-03.pcm" is REF_DIR/uz-03.txt (one line, plain text).
"""

import json
import re
import sys
import unicodedata
from collections import defaultdict
from pathlib import Path

CYR = dict(zip("абвгдеёжзийклмнопрстуфхцчшъьэюяўқғҳ",
               ["a", "b", "v", "g", "d", "e", "yo", "j", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r", "s", "t", "u",
                "f", "x", "ts", "ch", "sh", "'", "", "e", "yu", "ya", "o'", "q", "g'", "h"]))


def normalize(text, uzbek):
    text = unicodedata.normalize("NFKC", text).lower().replace("ё", "е")
    text = re.sub(r"[‘’ʻʼ`´]", "'", text)
    if uzbek:
        text = "".join(CYR.get(c, c) for c in text)
    text = re.sub(r"[^\w' ]+", " ", text)
    text = re.sub(r"(?<!\w)'|'(?!\w)", " ", text)
    return " ".join(text.split())


def distance(a, b):
    previous = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        current = [i]
        for j, y in enumerate(b, 1):
            current.append(min(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + (x != y)))
        previous = current
    return previous[-1]


def main(results, refs):
    totals = defaultdict(lambda: [0, 0, 0, 0, 0, 0, 0])  # word errors, words, char errors, chars, files, empty, ms
    for line in Path(results).read_text(encoding="utf-8-sig").splitlines():
        row = json.loads(line)
        if "file" not in row:
            continue
        ref_file = Path(refs) / (Path(row["file"]).stem + ".txt")
        if not ref_file.exists():
            continue
        uzbek = row["file"].startswith("uz") or row.get("language", "").startswith("uz")
        reference = normalize(ref_file.read_text(encoding="utf-8-sig").strip(), uzbek)
        hypothesis = normalize(row.get("text", ""), uzbek)
        t = totals[row["engine"]]
        t[0] += distance(reference.split(), hypothesis.split())
        t[1] += len(reference.split())
        t[2] += distance(reference.replace(" ", ""), hypothesis.replace(" ", ""))
        t[3] += len(reference.replace(" ", ""))
        t[4] += 1
        t[5] += 0 if hypothesis else 1
        t[6] += row.get("ms", 0)
    print(f"{'engine':18} {'WER':>7} {'CER':>7} {'files':>6} {'empty':>6} {'avg ms':>7}")
    for engine, t in sorted(totals.items(), key=lambda item: item[1][0] / max(1, item[1][1])):
        print(f"{engine:18} {100 * t[0] / max(1, t[1]):6.1f}% {100 * t[2] / max(1, t[3]):6.1f}% {t[4]:6} {t[5]:6} {t[6] / max(1, t[4]):7.0f}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
