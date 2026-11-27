"""Simulates SofiVoice.choose() on bench results to measure the online hybrid (Whisper + Zipformer) per language.

Usage: python -X utf8 voice_hybrid.py REFS_DIR results1.jsonl [results2.jsonl ...]
"""

import json
import re
import sys
from collections import defaultdict
from pathlib import Path

from voice_wer import distance, normalize

MARKERS = re.compile(r"\b(?:menga|menda|nima|necha|qaysi|qanday|qachon|nega|uchun|bilan|bugun|hozir|emas|qilib|qila|"
                     r"kerak|yoki|qani|bo'ldi|bo'ladi|qo'y|o'chir|yoq|ayt|taymer|chiroq|batareya|iltimos|"
                     r"qo'shiq(?:qa|ni)?|kayfiyating|osmon|ovozini|pasaytir|ovqat|qilsam|kulgili|hazil|"
                     r"tasodifiy|yangrayapti|gapirishni|to'xta|to'xtat|davom|ettir)\b")


def markers(text):
    return len(MARKERS.findall(text.lower().replace("‘", "'").replace("’", "'")))


def choose(cloud, uzbek, floor):
    if cloud is None:
        return "uz" if uzbek else None
    logprob, no_speech = (float(x) for x in cloud.get("score", "-1 1").split()[:2])
    heard = cloud.get("text") and no_speech < 0.6
    ru_en = heard and cloud.get("language") in ("ru", "en")
    m = markers(uzbek) if uzbek else 0
    if ru_en and logprob >= floor and m < 2:
        return "cloud"
    if uzbek and (not ru_en or m >= 1):
        return "uz"
    return "cloud" if ru_en else None


def main(refs, files):
    rows = defaultdict(dict)
    for name in files:
        for line in Path(name).read_text(encoding="utf-8-sig").splitlines():
            row = json.loads(line)
            if "file" in row:
                rows[row["file"]][row["engine"]] = row
    for floor in (-0.5, -0.6, -0.75, -0.9, -1.2):
        totals = defaultdict(lambda: [0, 0, 0])
        for file, engines in sorted(rows.items()):
            ref = Path(refs) / (Path(file).stem + ".txt")
            if not ref.exists():
                ref = Path(refs).parent / "on-device-uz" / (Path(file).stem + ".txt")
            if not ref.exists():
                continue
            lang = file[:2]
            pick = choose(engines.get("groq-auto"), engines.get("zipformer-uz", {}).get("text", ""), floor)
            text = engines["groq-auto"]["text"] if pick == "cloud" else engines.get("zipformer-uz", {}).get("text", "") if pick == "uz" else ""
            uz = lang == "uz"
            r, h = normalize(ref.read_text(encoding="utf-8-sig"), uz).split(), normalize(text, uz).split()
            totals[lang][0] += distance(r, h)
            totals[lang][1] += len(r)
            totals[lang][2] += (pick == "uz") == uz
        print(f"floor {floor:5}: " + ", ".join(f"{k} WER {100 * v[0] / max(1, v[1]):.1f}% right engine {v[2]}" for k, v in sorted(totals.items())))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
