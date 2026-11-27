"""Build the read-only Android language database from the attributed input files."""

import csv
import itertools
import re
import sqlite3
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / "work"
INPUTS = WORK / "lexicon-inputs"
OUTPUT = WORK / "sofi-language-v2.db"
APOSTROPHES = str.maketrans({char: "'" for char in "’‘ʼʻ`´"})
UZ_LATIN = str.maketrans({"ş": "sh", "ç": "ch", "ö": "o'", "ğ": "g'"})
UZ_CYRILLIC = dict(zip("абвгдеёжзийклмнопрстуфхцчшщъьэюяўқғҳ",
                      ("a b v g d e yo j z i y k l m n o p r s t u f x ts ch sh shch ' _ e yu ya o' q g' h").split()))
WORD = re.compile(r"[^\W\d_]+(?:'[^\W\d_]+)*'?", re.UNICODE)
SPACE = re.compile(r"[^\w']+", re.UNICODE)


def normalize(value):
    return SPACE.sub(" ", unicodedata.normalize("NFKC", value).lower()
                     .translate(APOSTROPHES).replace("ё", "е").replace("_", " ")).strip()


def uzbek(value):
    return "".join(UZ_CYRILLIC.get(char, char) for char in value.translate(UZ_LATIN)).replace("_", "")


def sound(value):
    value = uzbek(value).replace("sh", "š").replace("ch", "č")
    value = re.sub(r"['\s]", "", value)
    value = value.translate(str.maketrans("qgxwf", "kghvp"))
    return re.sub(r"(.)\1+", r"\1", value)


def commands():
    entries = {}
    for line in (ROOT / "src" / "sofi_commands.tsv").read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        action, groups = line.split("\t")
        for parts in itertools.product(*(group.split("|") for group in groups.split(";"))):
            phrase = normalize(" ".join(parts))
            if phrase in entries and entries[phrase] != action:
                raise ValueError(f"Conflicting actions for {phrase}")
            entries[phrase] = action
    for phrase, action in entries.items():
        yield phrase, sound(phrase), action


def words(language, filename, maximum, common_limit):
    observed = set()
    with (INPUTS / filename).open(encoding="utf-8-sig") as source:
        for line in source:
            fields = line.split()
            if len(fields) < 2 or not fields[1].isdigit():
                continue
            word = normalize(fields[0])
            if language == "uz":
                word = uzbek(word)
            if not WORD.fullmatch(word) or len(word) > 35 or word in observed:
                continue
            if language in ("en", "uz") and not word.replace("'", "").isascii():
                continue
            if language == "ru" and not all("а" <= char <= "я" or char == "'" for char in word):
                continue
            observed.add(word)
            rank = len(observed)
            yield language, word, sound(word), 2 if rank <= common_limit else 3, rank, int(fields[1])
            if rank == maximum:
                return


def khorezm():
    forms = {}
    with (INPUTS / "khorezm.csv").open(encoding="utf-8-sig", newline="") as source:
        for record in csv.DictReader(source):
            for dialect, standard in (("Khorezm", "Uzbek"), ("Khorezm-inf", "Uzbek-inf")):
                original = uzbek(normalize(record[dialect]))
                replacement = uzbek(normalize(record[standard]))
                if original != replacement and WORD.fullmatch(original) and WORD.fullmatch(replacement):
                    forms.setdefault(original, set()).add(replacement)
    for original, replacements in forms.items():
        if len(replacements) == 1:
            yield original, next(iter(replacements))


def build(output):
    output.unlink(missing_ok=True)
    with sqlite3.connect(output) as db:
        db.executescript("""
            PRAGMA journal_mode=OFF;
            PRAGMA synchronous=OFF;
            CREATE TABLE commands (
                phrase TEXT PRIMARY KEY, sound TEXT NOT NULL, action TEXT NOT NULL
            ) WITHOUT ROWID;
            CREATE TABLE lex (
                lang TEXT NOT NULL, word TEXT NOT NULL, sound TEXT NOT NULL,
                tier INTEGER NOT NULL, rank INTEGER NOT NULL, frequency INTEGER NOT NULL,
                PRIMARY KEY (lang,word)
            ) WITHOUT ROWID;
            CREATE TABLE khorezm (word TEXT PRIMARY KEY, standard TEXT NOT NULL) WITHOUT ROWID;
        """)
        db.executemany("INSERT INTO commands VALUES (?,?,?)", commands())
        for lang, name, total, common in (
            ("uz", "uz.tsv", 120000, 8000), ("ru", "ru.txt", 40000, 4000), ("en", "en.txt", 40000, 4000)
        ):
            db.executemany("INSERT INTO lex VALUES (?,?,?,?,?,?)", words(lang, name, total, common))
        db.executemany("INSERT INTO khorezm VALUES (?,?)", khorezm())
        db.executescript("""
            CREATE INDEX command_sound ON commands(sound);
            CREATE INDEX word_sound ON lex(lang,sound,tier,rank);
            PRAGMA user_version=2;
            ANALYZE;
        """)
        print(db.execute("SELECT count(*) FROM commands").fetchone()[0], "command expressions")
        print(list(db.execute("SELECT lang,tier,count(*) FROM lex GROUP BY lang,tier")))
        print(db.execute("SELECT count(*) FROM khorezm").fetchone()[0], "unambiguous Khorezm forms")
        if db.execute("PRAGMA integrity_check").fetchone()[0] != "ok":
            raise ValueError("Database integrity check failed")
        assert db.execute("SELECT count(*) FROM lex").fetchone()[0] == 200000
    print(output.stat().st_size, "bytes")


if __name__ == "__main__":
    build(OUTPUT)
