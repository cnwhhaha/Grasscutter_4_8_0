"""Conservative graph matching against the repository's readable protocol descriptors.

Never match field tags across client versions: both tags and names change. Only
enum values, type graphs, oneof shape and independently learned field identifiers
are used. All accepted matches and rejected ambiguous candidates are recorded.
"""
from collections import Counter, defaultdict
import argparse
import hashlib
import json
from common import WORK, Schema, enum_values, field_shape, counter, obfuscated, dump_json


class Matcher:
    def __init__(self, reference="reference-java.pb", seeds=()):
        self.t = Schema(WORK / "raw.pb")
        self.r = Schema(WORK / reference)
        self.origins = {name: reference for name in self.r.nodes}
        evidence = json.loads((WORK / "dump-evidence.json").read_text(encoding="utf-8"))
        for row in evidence["messages"]:
            self.t.nodes[row["name"]].cmdid = row["cmdid"] or 0
        self.mapping = {}
        self.reverse = {}
        self.proof = {}
        self.field_names = {}
        self.field_proof = {}
        self.conflicts = {}
        for n in self.t.nodes.values():
            for f in n.fields:
                if not obfuscated(f.name):
                    self.field_names[f.name] = f.name
                    self.field_proof[f.name] = [{"source": "original-4.8-name"}]
        for path in seeds:
            seed = json.loads((WORK / path).read_text(encoding="utf-8"))
            for token, name in seed["fields"].items():
                if token not in seed["field_conflicts"]:
                    self.field_names[token] = name
                    self.field_proof[token] = seed["field_evidence"][token]
            for a, b in seed["types"].items():
                if b in self.r.nodes and not any(obfuscated(part) for part in b.split(".")):
                    x, y = self.t.nodes[a], self.r.nodes[b]
                    cx, cy = counter(x, self.t), counter(y, self.r)
                    if x.kind == "enum" or sum((cx & cy).values()) >= max(len(x.fields), len(y.fields)) * .8:
                        self.put(a, b, "cross-reference-seed", seed["type_evidence"][a])

    def put(self, target, reference, method, details=None):
        if target in self.mapping or reference in self.reverse:
            return False
        self.mapping[target] = reference
        self.reverse[reference] = target
        self.proof[target] = {"reference": reference, "source": self.origins[reference], "method": method, "details": details}
        return True

    def command_compatible(self, a, b):
        if a.parent or b.parent:
            return bool(a.parent) == bool(b.parent)
        if obfuscated(b.name):
            return True
        return bool(a.cmdid) == b.name.endswith(("Req", "Rsp", "Notify"))

    def enums(self):
        ts = [n for n in self.t.nodes.values() if n.kind == "enum"]
        rs = [n for n in self.r.nodes.values() if n.kind == "enum"]
        candidates = {}
        for a in ts:
            av = enum_values(a)
            options = []
            for b in rs:
                bv = enum_values(b)
                if av == bv and len(av) >= 2:
                    options.append(b.name)
            if not options:
                for b in rs:
                    bv = enum_values(b)
                    common = av & bv
                    if len(common) >= 3 and len(common) / len(av | bv) >= .75:
                        options.append(b.name)
            if len(options) == 1:
                candidates[a.name] = options[0]
        votes = Counter(candidates.values())
        for a, b in candidates.items():
            if votes[b] == 1:
                self.put(a, b, "enum-values", sorted(enum_values(self.t.nodes[a]) & enum_values(self.r.nodes[b])))

    def shapes(self, schema, target, depth=0):
        result = {}
        for name, n in schema.nodes.items():
            if target and name in self.mapping:
                result[name] = "@" + self.mapping[name]
            elif not target and name in self.reverse:
                result[name] = "@" + name
            elif n.kind == "enum":
                result[name] = "E" + repr(sorted(enum_values(n)))
            else:
                result[name] = "M"
        for _ in range(depth + 1):
            nxt = {}
            for name, n in schema.nodes.items():
                if result[name].startswith("@") or n.kind == "enum":
                    nxt[name] = result[name]
                    continue
                groups = defaultdict(list)
                fields = []
                for f in n.fields:
                    sig = (f.kind, tuple(result.get(x, x) for x in f.types))
                    if f.oneof:
                        groups[f.oneof].append(sig)
                    else:
                        fields.append(sig)
                sig = (sorted(fields), sorted(sorted(g) for g in groups.values()))
                nxt[name] = "M" + hashlib.sha256(repr(sig).encode()).hexdigest()
            result = nxt
        return result

    def exact(self, depth):
        t = self.shapes(self.t, True, depth)
        r = self.shapes(self.r, False, depth)
        ti, ri = defaultdict(list), defaultdict(list)
        for name, sig in t.items():
            if name not in self.mapping and self.t.nodes[name].kind == "message":
                ti[sig].append(name)
        for name, sig in r.items():
            if name not in self.reverse and self.r.nodes[name].kind == "message":
                ri[sig].append(name)
        added = 0
        for sig, names in ti.items():
            refs = ri[sig]
            if len(names) != 1 or len(refs) != 1:
                continue
            a, b = self.t.nodes[names[0]], self.r.nodes[refs[0]]
            if not self.command_compatible(a, b):
                continue
            # A single scalar or empty message has no identity evidence.
            anchored = sum(any(x in self.mapping for x in f.types) for f in a.fields)
            if len(a.fields) < 5 and not anchored:
                continue
            added += self.put(a.name, b.name, "unique-type-graph", {"depth": depth, "fields": len(a.fields), "anchors": anchored})
        return added

    def learn_fields(self):
        votes = defaultdict(lambda: defaultdict(set))
        sources = defaultdict(list)
        for a, b in self.mapping.items():
            x, y = self.t.nodes[a], self.r.nodes[b]
            if x.kind != "message":
                continue
            left, right = defaultdict(list), defaultdict(list)
            for f in x.fields:
                left[field_shape(f, self.t, self.mapping, True)].append(f)
            for f in y.fields:
                right[field_shape(f, self.r, self.mapping, False)].append(f)
            for shape, fields in left.items():
                others = right[shape]
                if len(fields) != 1 or len(others) != 1:
                    continue
                f, g = fields[0], others[0]
                if not obfuscated(g.name):
                    votes[f.name][g.name].add(a)
                    sources[(f.name, g.name)].append({"target": a, "reference": b, "field": g.name})
        for token, options in votes.items():
            if len(options) == 1:
                name = next(iter(options))
                if token not in self.field_names:
                    self.field_names[token] = name
                    self.field_proof[token] = sources[(token, name)]
                elif self.field_names[token] != name and self.field_names[token].replace('_', '').lower() != name.replace('_', '').lower():
                    self.conflicts[token] = {"old": self.field_names[token], "new": name}
            else:
                self.conflicts[token] = {k: sorted(v) for k, v in options.items()}

    def compatible_field(self, a, b, relax_oneof=False):
        if a.kind != b.kind or (not relax_oneof and bool(a.oneof) != bool(b.oneof)):
            return False
        known = self.field_names.get(a.name)
        if known and not obfuscated(b.name) and known != b.name:
            return False
        for t, r in zip(a.types, b.types):
            if t not in self.t.nodes or r not in self.r.nodes:
                if t != r:
                    return False
            else:
                x, y = self.t.nodes[t], self.r.nodes[r]
                if x.kind != y.kind:
                    return False
                if t in self.mapping and self.mapping[t] != r:
                    return False
                if r in self.reverse and self.reverse[r] != t:
                    return False
                if x.kind == "enum" and not (enum_values(x) & enum_values(y)):
                    return False
        return True

    def overlap(self, a, b):
        # Maximum bipartite matching handles indistinguishable scalar fields
        # without pretending their order or tag is a semantic identifier.
        relax = not any(f.oneof for f in b.fields)
        edges = [[i for i, g in enumerate(b.fields) if self.compatible_field(f, g, relax)] for f in a.fields]
        taken = {}
        def visit(i, seen):
            for j in edges[i]:
                if j in seen:
                    continue
                seen.add(j)
                if j not in taken or visit(taken[j], seen):
                    taken[j] = i
                    return True
            return False
        return sum(visit(i, set()) for i in sorted(range(len(edges)), key=lambda i: len(edges[i])))

    def field_pairs(self, a, b):
        # Match all fields by type and learned name, requiring a unique partner.
        pairs = []
        for f in a.fields:
            gs = [g for g in b.fields if self.compatible_field(f, g)]
            if len(gs) == 1:
                g = gs[0]
                fs = [h for h in a.fields if self.compatible_field(h, g)]
                if len(fs) == 1:
                    pairs.append((f, g))
        return pairs

    def propagation(self):
        proposals = defaultdict(lambda: defaultdict(list))
        for a, b in list(self.mapping.items()):
            x, y = self.t.nodes[a], self.r.nodes[b]
            if x.kind != "message":
                continue
            for f, g in self.field_pairs(x, y):
                for t, r in zip(f.types, g.types):
                    if t in self.t.nodes and r in self.r.nodes and t not in self.mapping and r not in self.reverse:
                        if self.t.nodes[t].kind == self.r.nodes[r].kind and self.command_compatible(self.t.nodes[t], self.r.nodes[r]):
                            proposals[t][r].append({"from": a, "field": f.name, "reference_field": g.name})
        counts = Counter(next(iter(v)) for v in proposals.values() if len(v) == 1)
        added = 0
        for a, options in proposals.items():
            if len(options) == 1:
                b, reasons = next(iter(options.items()))
                if counts[b] == 1:
                    x, y = self.t.nodes[a], self.r.nodes[b]
                    if x.kind == "message":
                        # Ensure the child itself has a compatible type multiset.
                        cx = Counter(field_shape(f, self.t) for f in x.fields)
                        cy = Counter(field_shape(f, self.r) for f in y.fields)
                        overlap = sum((cx & cy).values())
                        if overlap < min(len(x.fields), len(y.fields)) * .8:
                            continue
                    added += self.put(a, b, "unique-reference-edge", reasons)
        return added

    def named_fields(self):
        # Inverse propagation: known field tokens + resolved child types identify parents.
        index = defaultdict(set)
        for n in self.r.nodes.values():
            if n.kind == "message" and n.name not in self.reverse:
                for f in n.fields:
                    if not obfuscated(f.name):
                        index[(f.kind, f.name)].add(n.name)
        candidates = {}
        for n in self.t.nodes.values():
            if n.kind != "message" or n.name in self.mapping or not n.fields:
                continue
            anchors = [f for f in n.fields if f.name in self.field_names]
            # Common retcode/uid alone never identifies a packet.
            if len(anchors) < 2:
                continue
            sets = [index[(f.kind, self.field_names[f.name])] for f in anchors]
            # A known 4.8 field can be absent from the older reference. Require
            # multiple independent labels, then validate the entire type graph.
            votes = Counter(b for group in sets for b in group)
            options = {b for b, count in votes.items() if count >= max(2, len(anchors) - 2)}
            good = []
            for b in options:
                r = self.r.nodes[b]
                if not self.command_compatible(n, r):
                    continue
                if abs(len(n.fields) - len(r.fields)) > max(3, len(n.fields) * .2):
                    continue
                overlap = self.overlap(n, r)
                if overlap < max(len(n.fields), len(r.fields)) * .85:
                    continue
                if len(anchors) == 2 and overlap != len(n.fields):
                    continue
                good.append(b)
            if len(good) == 1:
                candidates[n.name] = (good[0], [self.field_names[f.name] for f in anchors])
        counts = Counter(v[0] for v in candidates.values())
        return sum(self.put(a, b, "unique-field-and-type-set", anchors) for a, (b, anchors) in candidates.items() if counts[b] == 1)

    def run(self, output="matches.json"):
        self.enums()
        print("enum seeds", len(self.mapping), flush=True)
        for iteration in range(40):
            before = len(self.mapping)
            for depth in (2, 1, 0):
                self.exact(depth)
            self.learn_fields()
            self.propagation()
            self.named_fields()
            self.learn_fields()
            print("round", iteration, "types", len(self.mapping), "field tokens", len(self.field_names), "conflicts", len(self.conflicts), flush=True)
            if len(self.mapping) == before:
                break
        report = {"types": self.mapping, "type_evidence": self.proof, "fields": self.field_names,
                  "field_evidence": self.field_proof, "field_conflicts": self.conflicts}
        dump_json(WORK / output, report)
        print("methods", Counter(v["method"] for v in self.proof.values()))
        print("readable types", sum(not obfuscated(v.split('.')[-1]) for v in self.mapping.values()))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--reference", default="reference-java.pb")
    parser.add_argument("--seeds", action="append", default=[])
    parser.add_argument("--output", default="matches.json")
    args = parser.parse_args()
    Matcher(args.reference, args.seeds).run(args.output)
