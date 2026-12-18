"""Combine readable names; keep conflicts explicit and learn unchanged internal layouts."""
from collections import Counter, defaultdict
import json
from common import WORK, Schema, obfuscated, counter, dump_json


def main():
    target = Schema(WORK / "raw.pb")
    files = ["matches-java.json", "matches-5.0.json", "matches.json"]
    runs = {name: json.loads((WORK / name).read_text(encoding="utf-8")) for name in files}
    type_votes = defaultdict(lambda: defaultdict(list))
    field_votes = defaultdict(lambda: defaultdict(list))
    for filename, run in runs.items():
        for raw, name in run["types"].items():
            if not any(obfuscated(p) for p in name.split('.')):
                type_votes[raw][name.split('.')[-1]].append((filename, name, run["type_evidence"][raw]))
        for raw, name in run["fields"].items():
            if raw not in run["field_conflicts"]:
                field_votes[raw][name].append((filename, run["field_evidence"][raw]))
    types, proofs, type_conflicts = {}, {}, {}
    for raw, options in type_votes.items():
        # Nested vs top-level reference placement is not an identity conflict.
        if len(options) == 1:
            name, evidence = next(iter(options.items()))
            types[raw], proofs[raw] = name, evidence
        else:
            type_conflicts[raw] = options
    # Even a consistent vote cannot give two siblings the same name.
    reverse = defaultdict(list)
    for raw, name in types.items():
        reverse[(target.nodes[raw].parent, name)].append(raw)
    for key, raws in reverse.items():
        if len(raws) > 1:
            for raw in raws:
                type_conflicts[raw] = {types.pop(raw): proofs.pop(raw)}
    fields, field_proofs, field_conflicts = {}, {}, {}
    for raw, options in field_votes.items():
        if not obfuscated(raw):
            fields[raw] = raw
            field_proofs[raw] = [{"source": "original-4.8-name"}]
            continue
        canonical = defaultdict(list)
        for name, proof in options.items():
            canonical[name.replace('_', '').lower()].append((name, proof))
        if len(canonical) == 1:
            name, proof = next(iter(canonical.values()))[0]
            fields[raw], field_proofs[raw] = name, proof
        else:
            field_conflicts[raw] = options
    # A full matched internal message sometimes has an unchanged tag layout.
    # Require >=3 independently named anchors with identical tags, no differing
    # tag among known names, and every overlapping tag to have the same type.
    # No packet can acquire a name from tags, and no CMDID is used as a version bridge.
    stable = []
    schemas = {name: Schema(WORK / name) for name in ("reference-java.pb", "reference-5.0.0.pb")}
    votes = defaultdict(lambda: defaultdict(list))
    for raw, name in types.items():
        a = target.nodes[raw]
        if a.kind != "message":
            continue
        for filename, refname, proof in proofs[raw]:
            source = proof["source"]
            r = schemas[source]
            b = r.nodes[refname]
            bytag = {f.number: f for f in b.fields}
            anchors = 0
            valid = True
            pairs = []
            for f in a.fields:
                g = bytag.get(f.number)
                if g is None:
                    continue
                ft = tuple(types.get(t, "message" if t in target.nodes and target.nodes[t].kind == "message" else "enum" if t in target.nodes else t) for t in f.types)
                gt = tuple(t.split('.')[-1] if t in r.nodes and not obfuscated(t.split('.')[-1]) else "message" if t in r.nodes and r.nodes[t].kind == "message" else "enum" if t in r.nodes else t for t in g.types)
                for x, y in zip(ft, gt):
                    if x != y and x not in ("message", "enum") and y not in ("message", "enum"):
                        valid = False
                if f.kind != g.kind:
                    valid = False
                known = fields.get(f.name)
                if known and not obfuscated(g.name):
                    if known.replace('_', '').lower() != g.name.replace('_', '').lower():
                        valid = False
                    else:
                        anchors += 1
                pairs.append((f, g))
            if not valid or anchors < 3 or len(pairs) < .85 * max(len(a.fields), len(b.fields)):
                continue
            stable.append({"target": raw, "reference": refname, "source": source, "anchors": anchors, "overlapping_fields": len(pairs)})
            for f, g in pairs:
                if not obfuscated(g.name) and obfuscated(f.name):
                    votes[f.name][g.name].append({"source": "unchanged-layout-with-named-anchors", "target": raw, "reference": refname, "tag": f.number, "reference_source": source})
    for raw, options in votes.items():
        if len(options) == 1:
            name, proof = next(iter(options.items()))
            old = fields.get(raw)
            if old and old.replace('_', '').lower() != name.replace('_', '').lower():
                field_conflicts[raw] = {old: field_proofs[raw], name: proof}
                fields.pop(raw, None)
            elif raw not in field_conflicts:
                fields[raw], field_proofs[raw] = name, proof
        else:
            field_conflicts[raw] = options
            fields.pop(raw, None)
    binary = json.loads((WORK / "dump-evidence.json").read_text(encoding="utf-8"))
    for raw, proof in binary["semantic_field_anchors"].items():
        assert raw not in fields or fields[raw] == proof["name"]
        fields[raw] = proof["name"]
        field_proofs[raw] = [{"source": "arm64-vector-return-registers", **proof}]
    result = {"types": types, "type_evidence": proofs, "fields": fields, "field_evidence": field_proofs,
              "type_conflicts": type_conflicts, "field_conflicts": field_conflicts, "unchanged_layout_evidence": stable}
    dump_json(WORK / "combined.json", result)
    seeds = dict(result)
    seeds["types"] = {raw: evidence[0][1] for raw, evidence in proofs.items()}
    seeds["type_evidence"] = {raw: evidence[0][2] for raw, evidence in proofs.items()}
    dump_json(WORK / "combined-seeds.json", seeds)
    print("Readable types", len(types), "field tokens", len(fields), "conflicting types", len(type_conflicts), "conflicting fields", len(field_conflicts), "stable layouts", len(stable))


if __name__ == "__main__":
    main()
