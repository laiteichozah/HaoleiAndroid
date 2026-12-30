#!/usr/bin/env python3
"""Build the dictionary database that ships inside the APK.

    python tools/build_seed_db.py INPUT.json --label "Haolei dictionary 2026-11" --version 2 --complete

    # straight from the server's published snapshot (see "snapshot" below):
    curl -s https://example.invalid/api/snapshot                      # -> {"version":N,"sha256":"...","url":"..."}
    curl -sL <url> -o snapshot.json.gz
    python tools/build_seed_db.py snapshot.json.gz --sha256 <sha256> --label "Haolei dictionary 2026-11" --version 2 --complete

Output (default ``app/src/main/assets/databases/``):
    haolei_seed.db    Room-compatible SQLite file (used by ``createFromAsset`` on fresh installs and by
                      ``BundledDictionary.mergeIfNewer`` on upgrades)
    haolei_seed.json  manifest read at runtime (version / label / entryCount / cursor)

The schema is NOT hard-coded: it is created from Room's exported schema JSON for the current database version
(``app/schemas/.../<version>.json``), so the file always carries exactly the tables, indices, FTS triggers and
identity hash Room validates on open. Re-run this tool after every schema version bump.

INPUT formats (``--format``, default: auto-detect; a ``.gz`` input is decompressed first)
    snapshot    {"version":N,"data_updated_at":"...","entries":[{id, english_word, mara_word, part_of_speech, pronunciation,
                alternative_spellings, etymology, grammar, notes, updated_at, meanings:[{id, part_of_speech, definition, examples,
                translations (the Mara words of the sense), synonyms, antonyms}], categories:[...]}, ...]}
                = the file GET /api/snapshot/snapshot-vN.json.gz serves (backend API.md): the complete published dictionary,
                reproducible and verifiable by its sha256 (pass it with --sha256). Mapped exactly as the app maps it
                (``data/remote/ApiMapping.kt``). With --complete the manifest cursor is the snapshot's own
                ``data_updated_at``, which is where the app's incremental updates continue from.
    bootstrap   {"version":N,"dictionary":[...],"meanings":[...]}   (optionally wrapped in {"success":..,"data":{..}})
                = the older bulk format; the live API no longer serves it
    flat        [ {id, english_word, mara_word, part_of_speech, definition, example_sentence, updated_at}, ... ]
                or {"results":[...]} = the rows served by the public site's /api/updates feed (one definition per row)

``--complete`` states that INPUT is the full dictionary as of its newest ``updated_at``. Without it the manifest
cursor is null, which makes the first online sync download a full snapshot instead of a delta; a delta on top of a
partial dataset would silently miss every older entry. NEVER pass --complete for a sample.

The term-extraction code below mirrors ``domain/text/TextNormalizer.kt``, ``domain/text/Alphabet.kt`` and
``data/local/EntryIndexer.kt``; ``SeedDatabaseTest`` fails if the two ever disagree.
"""
import argparse
import gzip
import hashlib
import json
import pathlib
import re
import sqlite3
import sys
import unicodedata

INDEX_VERSION = 1  # must equal EntryIndexer.VERSION
MARA_LETTERS = ["A", "AW", "Y", "B", "CH", "D", "E", "F", "H", "I", "K", "L", "M",
                "N", "NG", "Ô", "O", "P", "R", "S", "T", "U", "V", "Z"]
MARA_RANK = {unicodedata.normalize("NFC", letter).lower(): i for i, letter in enumerate(MARA_LETTERS)}
DIGRAPHS = {"aw", "ch", "ng"}
OTHER = "#"
WS = re.compile(r"\s+", re.ASCII)  # Java's \s is ASCII-only; keep both sides identical


def clean(text: str) -> str:
    return WS.sub(" ", unicodedata.normalize("NFC", text).strip())


def fold(text: str) -> str:
    decomposed = unicodedata.normalize("NFD", text)
    stripped = "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn")
    return WS.sub(" ", stripped.lower().strip())


def split_terms(field):
    if not field or not field.strip():
        return []
    seen, out = set(), []
    for raw in re.split(r"[,;]", field):
        term = clean(raw)
        if not term:
            continue
        key = fold(term)
        if key not in seen:
            seen.add(key)
            out.append(term)
    return out


def is_letter_or_digit(ch: str) -> bool:
    cat = unicodedata.category(ch)
    return cat.startswith("L") or cat == "Nd"


def mara_tokens(term: str):
    decomposed = unicodedata.normalize("NFD", term.lower())
    chars, i = [], 0
    while i < len(decomposed):
        base = decomposed[i]
        i += 1
        circumflex = False
        while i < len(decomposed) and unicodedata.category(decomposed[i]) == "Mn":
            if decomposed[i] == "̂":
                circumflex = True
            i += 1
        if not is_letter_or_digit(base):
            continue
        chars.append("ô" if base == "o" and circumflex else base)
    text = "".join(chars)
    tokens, i = [], 0
    while i < len(text):
        if i + 1 < len(text) and text[i:i + 2] in DIGRAPHS:
            tokens.append(text[i:i + 2])
            i += 2
        else:
            tokens.append(text[i])
            i += 1
    return tokens


def mara_bucket(term: str) -> str:
    tokens = mara_tokens(term)
    if not tokens or tokens[0] not in MARA_RANK:
        return OTHER
    return MARA_LETTERS[MARA_RANK[tokens[0]]]


def mara_sort_key(term: str) -> str:
    key = []
    for token in mara_tokens(term):
        if token in MARA_RANK:
            key.append(chr(ord("A") + MARA_RANK[token]))
        else:
            key.append(token)
    return "".join(key)


def english_bucket(term: str) -> str:
    for ch in fold(term):
        if is_letter_or_digit(ch):
            return ch.upper() if "a" <= ch <= "z" else OTHER
    return OTHER


def english_sort_key(term: str) -> str:
    return "".join(ch for ch in fold(term) if is_letter_or_digit(ch))


def terms_for(entry_id, english_word, mara_word):
    rows = []
    for lang, field, bucket, sort_key in (
        ("en", english_word, english_bucket, english_sort_key),
        ("mrh", mara_word, mara_bucket, mara_sort_key),
    ):
        for term in split_terms(field):
            folded = fold(term)
            if folded:
                rows.append((entry_id, lang, term, folded, bucket(term), sort_key(term)))
    return rows


def list_text(items):
    """``["a","b"]`` - the JSON text the app stores for list fields (data/remote/ApiMapping.kt ``listText``)."""
    cleaned = []
    for item in items or []:
        value = clean(str(item))
        if value and value not in cleaned:
            cleaned.append(value)
    return json.dumps(cleaned, ensure_ascii=False, separators=(",", ":")) if cleaned else None


def etymology_text(e):
    """One readable line, as ``ApiMapping.etymologyText``."""
    if not isinstance(e, dict):
        return None
    description = clean(e.get("description") or "")
    if description:
        return description
    language, word = clean(e.get("origin_language") or ""), clean(e.get("origin_word") or "")
    if language and word:
        return f"{language}: {word}"
    return language or word or None


def snapshot_entries(data):
    """Maps the API snapshot to the tool's (entries, meanings) form, the way the app's ApiMapping does."""
    entries, meanings = [], []
    for e in data["entries"]:
        senses = [m for m in (e.get("meanings") or []) if (m.get("definition") or "").strip()]
        pron = e.get("pronunciation")
        entries.append({
            "id": e["id"], "english_word": e.get("english_word") or "", "mara_word": e.get("mara_word") or "",
            "part_of_speech": clean(e.get("part_of_speech") or "") or None,
            "pronunciation": clean(pron.get("ipa") or "") or None if isinstance(pron, dict) else None,
            "synonyms": list_text([x for m in senses for x in m.get("synonyms") or []]),
            "antonyms": list_text([x for m in senses for x in m.get("antonyms") or []]),
            "notes": clean(e.get("notes") or "") or None,
            "alternative_spellings": list_text(e.get("alternative_spellings")),
            "etymology": etymology_text(e.get("etymology")),
            "grammar": clean(e.get("grammar") or "") or None,
            "updated_at": e["updated_at"],
        })
        for m in senses:
            category = clean(m.get("part_of_speech") or "") or None if len(senses) > 1 else None
            meanings.append((m["id"], e["id"], clean(m["definition"]), category, list_text(m.get("examples")), None, None,
                             list_text(m.get("translations"))))  # the Mara words of this sense (app schema 12, meanings.mara_words)
    return entries, meanings


def load_input(path: pathlib.Path, fmt: str, sha256: str = None):
    raw = path.read_bytes()
    if sha256:
        actual = hashlib.sha256(raw).hexdigest()
        if actual.lower() != sha256.strip().lower():
            sys.exit(f"checksum mismatch: {path} is {actual}, expected {sha256}")
    if path.suffix == ".gz" or raw[:2] == b"\x1f\x8b":
        raw = gzip.decompress(raw)
    data = json.loads(raw.decode("utf-8"))
    if isinstance(data, dict) and "data" in data and isinstance(data["data"], dict):
        data = data["data"]
    if fmt == "auto":
        if isinstance(data, dict) and isinstance(data.get("entries"), list):
            fmt = "snapshot"
        else:
            fmt = "bootstrap" if isinstance(data, dict) and "dictionary" in data else "flat"
    if fmt == "snapshot":
        entries, meanings = snapshot_entries(data)
        return entries, meanings, data.get("data_updated_at")
    entries, meanings = [], []
    if fmt == "bootstrap":
        for e in data["dictionary"]:
            entries.append(e)
        for m in data.get("meanings", []):
            meanings.append((m["id"], m["dictionary_id"], m["definition"], m.get("category"),
                             m.get("examples"), m.get("synonyms"), m.get("antonyms"), None))
    else:
        rows = data["results"] if isinstance(data, dict) else data
        for r in rows:
            entries.append({"id": r["id"], "english_word": r["english_word"], "mara_word": r.get("mara_word") or "",
                            "part_of_speech": r.get("part_of_speech"), "updated_at": r["updated_at"]})
            definition = (r.get("definition") or "").strip()
            if definition:
                # Negative ids can never collide with server-assigned (positive) meaning ids.
                meanings.append((-r["id"], r["id"], definition, None, r.get("example_sentence"), None, None, None))
    return entries, meanings, None


def create_schema(con: sqlite3.Connection, schema_path: pathlib.Path):
    database = json.loads(schema_path.read_text(encoding="utf-8"))["database"]
    for entity in database["entities"]:
        table = entity["tableName"]
        con.execute(entity["createSql"].replace("${TABLE_NAME}", table))
        for index in entity.get("indices", []):
            con.execute(index["createSql"].replace("${TABLE_NAME}", table))
        for trigger in entity.get("contentSyncTriggers", []):
            con.execute(trigger)
    for query in database["setupQueries"]:
        con.execute(query)
    con.execute(f"PRAGMA user_version = {int(database['version'])}")
    return int(database["version"])


def main():
    root = pathlib.Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("input", type=pathlib.Path)
    parser.add_argument("--format", choices=["auto", "snapshot", "bootstrap", "flat"], default="auto")
    parser.add_argument("--sha256", help="expected SHA-256 of INPUT exactly as downloaded (the value GET /api/snapshot reports)")
    parser.add_argument("--label", required=True, help="human-readable dataset name shown in Settings")
    parser.add_argument("--version", type=int, required=True, help="dataset version; must increase for each release")
    parser.add_argument("--complete", action="store_true", help="INPUT is the full dictionary (see above)")
    parser.add_argument("--schema-dir", type=pathlib.Path,
                        default=root / "app/schemas/org.marareih.haolei.data.local.DictionaryDatabase")
    parser.add_argument("--out-dir", type=pathlib.Path, default=root / "app/src/main/assets/databases")
    args = parser.parse_args()

    entries, meanings, clock = load_input(args.input, args.format, args.sha256)
    if not entries:
        sys.exit("input contains no entries - refusing to build an empty dictionary")
    ids = [e["id"] for e in entries]
    if len(ids) != len(set(ids)):
        sys.exit("duplicate entry ids in input")
    known = set(ids)
    orphans = [m for m in meanings if m[1] not in known]
    if orphans:
        sys.exit(f"{len(orphans)} meanings reference unknown entries (first: meaning {orphans[0][0]})")

    # Highest schema version available is the one the app currently expects.
    schema_path = max(args.schema_dir.glob("*.json"), key=lambda p: int(p.stem))
    args.out_dir.mkdir(parents=True, exist_ok=True)
    db_path = args.out_dir / "haolei_seed.db"
    for suffix in ("", "-journal", "-wal", "-shm"):
        pathlib.Path(str(db_path) + suffix).unlink(missing_ok=True)

    con = sqlite3.connect(db_path)
    try:
        con.execute("PRAGMA foreign_keys = ON")
        schema_version = create_schema(con, schema_path)
        con.executemany(
            "INSERT INTO entries (id, english_word, mara_word, word_type, part_of_speech, pronunciation, synonyms, antonyms,"
            " notes, related_words, alternative_spellings, etymology, grammar, status, updated_at)"
            " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            [(e["id"], clean(e["english_word"]), clean(e.get("mara_word") or ""), e.get("word_type"), e.get("part_of_speech"),
              e.get("pronunciation"), e.get("synonyms"), e.get("antonyms"), e.get("notes"), e.get("related_words"),
              e.get("alternative_spellings"), e.get("etymology"), e.get("grammar"), e.get("status") or "approved",
              e["updated_at"]) for e in entries])
        con.executemany("INSERT INTO meanings (id, entry_id, definition, category, example_sentence, synonyms, antonyms, mara_words)"
                        " VALUES (?,?,?,?,?,?,?,?)", meanings)  # FTS triggers index each row
        term_rows = [row for e in entries for row in terms_for(e["id"], clean(e["english_word"]), clean(e.get("mara_word") or ""))]
        con.executemany("INSERT INTO search_terms (entry_id, lang, term, folded, letter, sort_key) VALUES (?,?,?,?,?,?)", term_rows)

        newest = max(e["updated_at"] for e in entries)
        # A snapshot names the server clock it was made at; incremental updates continue from there (API.md, GET /api/snapshot).
        cursor = (max(newest, clock) if clock else newest) if args.complete else None
        con.execute(
            "INSERT INTO sync_state (id, dictionary_version, cursor, bundled_dataset, bundled_version, last_full_sync_at,"
            " last_success_at, last_attempt_at, last_error, last_changes, stale_meaning_entries, index_version)"
            " VALUES (1, ?, ?, ?, ?, 0, 0, 0, NULL, 0, 0, ?)",
            (args.version, cursor, args.label, args.version, INDEX_VERSION))
        con.commit()

        check = con.execute("PRAGMA integrity_check").fetchone()[0]
        fk = con.execute("PRAGMA foreign_key_check").fetchall()
        if check != "ok" or fk:
            sys.exit(f"built database failed verification: integrity={check} fk_violations={len(fk)}")
        con.execute("VACUUM")
    finally:
        con.close()

    manifest = {"version": args.version, "label": args.label, "entryCount": len(entries), "cursor": cursor}
    (args.out_dir / "haolei_seed.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"schema v{schema_version}: {len(entries)} entries, {len(meanings)} meanings, {len(term_rows)} search terms")
    print(f"wrote {db_path} ({db_path.stat().st_size:,} bytes) and manifest (cursor={cursor})")
    if not args.complete:
        print("NOTE: built WITHOUT --complete. This is a partial dataset; the first online sync will fetch a full snapshot.")


if __name__ == "__main__":
    main()
