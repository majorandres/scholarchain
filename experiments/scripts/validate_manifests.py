#!/usr/bin/env python3
"""Validate every experiments/manifests/*.json against experiments/manifest.schema.json.

Run from the repository root (scripts/check.sh gate 4):
    python3 -B -I experiments/scripts/validate_manifests.py [--require-approved] [--manifests-dir DIR]

Standard library only. It implements the JSON Schema keywords the schema uses: type, const, enum,
pattern, minLength, minimum, maximum, minItems, uniqueItems, items, required, properties,
additionalProperties (false or a schema). An unknown keyword that is not an annotation is an error,
so the schema cannot silently use something this file ignores.

On top of the schema it checks what run-experiment.sh checks, plus project rules:
  - estimate <= hard ceiling; emrMinUnits <= emrMaxUnits;
  - runner[0] is a .sh under experiments/ or load-tests/, with no "..", and exists in the tree;
  - id equals the file name; ids and outputPrefixes are unique;
  - the hard ceilings of all manifests sum to at most the schema's x-totalHardCeilingUsd.
approvedCommit: the placeholder (forty zeros) is accepted with a NOTE, because the human fills in
the commit after committing the phase. --require-approved rejects the placeholder (use it before a
real run).

Exit 0: every manifest is valid. Exit 1: a manifest or the schema is invalid. Exit 2: bad usage.
"""
import json
import re
import sys
from pathlib import Path

ANNOTATIONS = {
    "$schema", "$id", "title", "description", "default", "examples",
}
KNOWN = {
    "type", "const", "enum", "pattern", "minLength", "minimum", "maximum", "minItems",
    "uniqueItems", "items", "required", "properties", "additionalProperties",
}


def type_ok(value, name):
    if name == "string":
        return isinstance(value, str)
    if name == "boolean":
        return isinstance(value, bool)
    if name == "integer":
        return isinstance(value, int) and not isinstance(value, bool)
    if name == "number":
        return isinstance(value, (int, float)) and not isinstance(value, bool)
    if name == "array":
        return isinstance(value, list)
    if name == "object":
        return isinstance(value, dict)
    raise ValueError("unsupported type in schema: " + name)


def check(value, schema, path, errors):
    for key in schema:
        if key in ANNOTATIONS or key.startswith("x-") or key in KNOWN:
            continue
        raise ValueError("schema keyword not implemented by this validator: " + key)
    if "type" in schema and not type_ok(value, schema["type"]):
        errors.append("%s: expected %s, got %s" % (path, schema["type"], type(value).__name__))
        return
    if "const" in schema and value != schema["const"]:
        errors.append("%s: must be %r" % (path, schema["const"]))
    if "enum" in schema and value not in schema["enum"]:
        errors.append("%s: must be one of %r" % (path, schema["enum"]))
    if isinstance(value, str):
        if "pattern" in schema and re.search(schema["pattern"], value) is None:
            errors.append("%s: does not match %s" % (path, schema["pattern"]))
        if "minLength" in schema and len(value) < schema["minLength"]:
            errors.append("%s: shorter than %d" % (path, schema["minLength"]))
    if isinstance(value, (int, float)) and not isinstance(value, bool):
        if "minimum" in schema and value < schema["minimum"]:
            errors.append("%s: below %s" % (path, schema["minimum"]))
        if "maximum" in schema and value > schema["maximum"]:
            errors.append("%s: above %s" % (path, schema["maximum"]))
    if isinstance(value, list):
        if "minItems" in schema and len(value) < schema["minItems"]:
            errors.append("%s: fewer than %d items" % (path, schema["minItems"]))
        if schema.get("uniqueItems") and len(set(json.dumps(v, sort_keys=True) for v in value)) != len(value):
            errors.append("%s: items are not unique" % path)
        if "items" in schema:
            for i, item in enumerate(value):
                check(item, schema["items"], "%s[%d]" % (path, i), errors)
    if isinstance(value, dict):
        for name in schema.get("required", []):
            if name not in value:
                errors.append("%s: missing required key %s" % (path, name))
        props = schema.get("properties", {})
        for name, sub in value.items():
            if name in props:
                check(sub, props[name], "%s.%s" % (path, name), errors)
            else:
                extra = schema.get("additionalProperties", True)
                if extra is False:
                    errors.append("%s: unknown key %s" % (path, name))
                elif isinstance(extra, dict):
                    check(sub, extra, "%s.%s" % (path, name), errors)


def rules(manifest, name, root, placeholder, require_approved, errors, notes):
    if manifest.get("id") != name:
        errors.append("id %r must equal the file name %r" % (manifest.get("id"), name))
    cost = manifest.get("cost", {})
    if isinstance(cost.get("estimateUsd"), (int, float)) and isinstance(cost.get("hardCeilingUsd"), (int, float)):
        if cost["estimateUsd"] > cost["hardCeilingUsd"]:
            errors.append("cost.estimateUsd exceeds cost.hardCeilingUsd")
    limits = manifest.get("limits", {})
    if isinstance(limits.get("emrMinUnits"), int) and isinstance(limits.get("emrMaxUnits"), int):
        if limits["emrMinUnits"] > limits["emrMaxUnits"]:
            errors.append("limits.emrMinUnits exceeds limits.emrMaxUnits")
    prefix = manifest.get("outputPrefix", "")
    if ".." in prefix or prefix.startswith("/"):
        errors.append("outputPrefix must be relative and contain no ..")
    runner = manifest.get("runner")
    if isinstance(runner, list) and runner and isinstance(runner[0], str):
        first = runner[0]
        if not (first.startswith("experiments/") or first.startswith("load-tests/")) or not first.endswith(".sh"):
            errors.append("runner[0] must be a .sh file under experiments/ or load-tests/")
        elif ".." in first:
            errors.append("runner[0] must not contain ..")
        elif not (root / first).is_file():
            errors.append("runner[0] does not exist: " + first)
        if not all(isinstance(a, str) for a in runner):
            errors.append("runner must hold only strings")
    approved = manifest.get("approvedCommit")
    if approved == placeholder:
        if require_approved:
            errors.append("approvedCommit is still the placeholder (run experiments/scripts/set-approved-commit.sh)")
        else:
            notes.append("approvedCommit is the placeholder: run-experiment.sh will refuse it until the human fills it")
    snapshot = manifest.get("datasetSnapshot")
    if isinstance(snapshot, dict) and isinstance(snapshot.get("manifest"), str):
        if not (root / snapshot["manifest"]).is_file():
            errors.append("datasetSnapshot.manifest does not exist: " + snapshot["manifest"])


def main(argv):
    require_approved = False
    manifests_dir = None
    args = list(argv)
    while args:
        a = args.pop(0)
        if a == "--require-approved":
            require_approved = True
        elif a == "--manifests-dir" and args:
            manifests_dir = Path(args.pop(0))
        else:
            print("usage: validate_manifests.py [--require-approved] [--manifests-dir DIR]", file=sys.stderr)
            return 2
    root = Path(__file__).resolve().parents[2]
    schema_path = root / "experiments" / "manifest.schema.json"
    mdir = manifests_dir if manifests_dir is not None else root / "experiments" / "manifests"
    try:
        schema = json.loads(schema_path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        print("FAIL: cannot read the schema %s: %s" % (schema_path, e), file=sys.stderr)
        return 1
    placeholder = schema.get("x-approvedCommitPlaceholder", "0" * 40)
    total_cap = schema.get("x-totalHardCeilingUsd")
    files = sorted(mdir.glob("*.json"))
    if not files:
        print("FAIL: no manifests in %s" % mdir, file=sys.stderr)
        return 1
    failed = 0
    total = 0.0
    ids, prefixes = {}, {}
    for f in files:
        errors, notes = [], []
        try:
            manifest = json.loads(f.read_text(encoding="utf-8"))
        except (OSError, ValueError) as e:
            errors.append("not valid JSON: %s" % e)
            manifest = None
        if isinstance(manifest, dict):
            try:
                check(manifest, schema, "$", errors)
            except ValueError as e:
                print("FAIL: " + str(e), file=sys.stderr)
                return 1
            rules(manifest, f.stem, root, placeholder, require_approved, errors, notes)
            ceiling = manifest.get("cost", {}).get("hardCeilingUsd")
            if isinstance(ceiling, (int, float)):
                total += ceiling
            for table, key in ((ids, "id"), (prefixes, "outputPrefix")):
                v = manifest.get(key)
                if v in table:
                    errors.append("%s %r is also used by %s" % (key, v, table[v]))
                else:
                    table[v] = f.name
        elif manifest is not None:
            errors.append("the manifest must be a JSON object")
        if errors:
            failed += 1
            print("FAIL %s" % f.name)
            for e in errors:
                print("  - " + e)
        else:
            print("ok   %s" % f.name)
            for n in notes:
                print("  note: " + n)
    if isinstance(total_cap, (int, float)) and total > total_cap + 1e-9:
        failed += 1
        print("FAIL the hard ceilings sum to %.2f USD, above the total ceiling %.2f USD" % (total, total_cap))
    print("sum of hard ceilings: %.2f USD (total ceiling %s USD)" % (total, total_cap))
    if failed:
        print("RESULT: FAIL %d problem(s)" % failed, file=sys.stderr)
        return 1
    print("RESULT: PASS %d manifest(s) valid" % len(files))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
