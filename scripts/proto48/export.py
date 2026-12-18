"""Emit a wire-compatible protocol, split files, mapping evidence and opcode audit."""
from collections import Counter, defaultdict
import csv
import hashlib
import io
import json
from pathlib import Path
import re
from common import REPO, WORK, Schema, obfuscated, dump_json
from grpc_tools import protoc

OUT = REPO / "protocol/4.8"


def write_csv(path, columns, rows):
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=columns)
        writer.writeheader()
        writer.writerows(rows)


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    t = Schema(WORK / "raw.pb")
    match = json.loads((WORK / "combined.json").read_text(encoding="utf-8"))
    binary = json.loads((WORK / "dump-evidence.json").read_text(encoding="utf-8"))
    evidence = {x["name"]: x for x in binary["messages"]}
    desired = match["types"]
    emitted, collisions = {}, []
    # Keep original nesting. A reference version can place the same enum elsewhere.
    used = defaultdict(set)
    reserved = defaultdict(set)
    for raw, node in t.nodes.items():
        reserved[node.parent].add(raw.split('.')[-1])
    for raw in sorted(t.nodes, key=lambda s: (s.count('.'), list(t.nodes).index(s))):
        node = t.nodes[raw]
        local = desired.get(raw, raw.split('.')[-1])
        if local in used[node.parent] or (local in reserved[node.parent] and local != raw.split('.')[-1]):
            collisions.append({"kind": "type", "raw": raw, "candidate": local})
            local = raw.split('.')[-1]
        used[node.parent].add(local)
        emitted[raw] = (emitted[node.parent] + "." if node.parent else "") + local
    field_names = {}
    for raw, node in t.nodes.items():
        taken = set()
        names = {f.name: match["fields"].get(f.name, f.name) for f in node.fields}
        counts = Counter(v.replace('_', '').lower() for v in names.values())
        for f in node.fields:
            candidate = names[f.name]
            if counts[candidate.replace('_', '').lower()] > 1:
                collisions.append({"kind": "field", "message": raw, "raw": f.name, "candidate": candidate})
                candidate = f.name
            assert candidate not in taken
            taken.add(candidate)
            field_names[(raw, f.number)] = candidate

    def typ(name):
        return emitted.get(name, name)

    def enum(node, indent):
        name = emitted[node.name].split('.')[-1]
        lines = [indent + "// Original: " + node.name, indent + "enum " + name + " {"]
        if node.descriptor.options.allow_alias:
            lines.append(indent + "  option allow_alias = true;")
        prefix = node.name.split('.')[-1] + "_"
        for value, number in node.values:
            renamed = name + "_" + value.removeprefix(prefix)
            lines.append(f"{indent}  {renamed} = {number};")
        lines.append(indent + "}")
        return lines

    def message(node, indent):
        original = node.name
        cmdid = evidence.get(original, {}).get("cmdid")
        lines = [indent + "// Original: " + original + (f" | CmdId: {cmdid} (ARM64 verified)" if cmdid else ""),
                 indent + "message " + emitted[original].split('.')[-1] + " {"]
        for child in t.nodes.values():
            if child.parent == original:
                lines += (message(child, indent + "  ") if child.kind == "message" else enum(child, indent + "  ")) + [""]
        groups = defaultdict(list)
        def declaration(f, oneof=False):
            name = field_names[(original, f.number)]
            if f.kind == "map":
                type_text = "map<" + ", ".join(typ(x) for x in f.types) + ">"
            else:
                type_text = ("repeated " if f.kind == "repeated" else "") + typ(f.types[0])
            return f"{type_text} {name} = {f.number};"
        for f in node.fields:
            if f.oneof:
                groups[f.oneof].append(f)
            else:
                lines.append(indent + "  " + declaration(f))
        for name, fs in groups.items():
            lines.append(indent + "  oneof " + name + " {")
            for f in fs:
                lines.append(indent + "    " + declaration(f, True))
            lines.append(indent + "  }")
        lines.append(indent + "}")
        return lines

    header = ['// Genshin Impact OSRELWin4.8.0; Android 4.8.0_24603909_24822834 cross-check.',
              '// Original dump: Hiro420 / CockRooms / KazusaLoader, via Auscobe/Anime-Game-Proto-Archive.',
              '// Readable names are structural inferences; unresolved or conflicting names are preserved.',
              '// See mapping.json and README.md for confidence and limitations.',
              'syntax = "proto3";', 'option java_package = "emu.grasscutter.net.proto";', '']
    top = [node for node in t.nodes.values() if not node.parent]
    rendered = {node.name: "\n".join(message(node, "") if node.kind == "message" else enum(node, "")) + "\n" for node in top}
    full = OUT / "4.8.deobfuscated.proto"
    full.write_text("\n".join(header) + "\n" + "\n".join(rendered.values()), encoding="utf-8")
    assert protoc.main(["protoc", "-I" + str(OUT), "--descriptor_set_out=" + str(OUT / "4.8.descriptor.pb"), str(full)]) == 0

    split = OUT / "split"
    split.mkdir(exist_ok=True)
    graph = {}
    for node in top:
        deps = set()
        for child in t.nodes.values():
            if child.name == node.name or child.name.startswith(node.name + "."):
                for f in child.fields:
                    deps.update(x.split('.')[0] for x in f.types if x in t.nodes and x.split('.')[0] != node.name)
        graph[node.name] = deps
    # Strongly connected components must share a .proto file; protobuf disallows
    # cyclic imports even when a monolithic protocol supports recursive messages.
    indices, low, stack, onstack, components = {}, {}, [], set(), []
    def visit(v):
        indices[v] = low[v] = len(indices)
        stack.append(v)
        onstack.add(v)
        for w in sorted(graph[v]):
            if w not in indices:
                visit(w)
                low[v] = min(low[v], low[w])
            elif w in onstack:
                low[v] = min(low[v], indices[w])
        if low[v] == indices[v]:
            comp = []
            while True:
                w = stack.pop()
                onstack.remove(w)
                comp.append(w)
                if w == v:
                    break
            components.append(sorted(comp))
    for name in graph:
        if name not in indices:
            visit(name)
    filenames = {}
    recursive = []
    for comp in components:
        filename = emitted[comp[0]] + ".proto"
        if len(comp) > 1:
            recursive.append(comp)
        for name in comp:
            filenames[name] = filename
    for comp in components:
        filename = filenames[comp[0]]
        imports = sorted({filenames[d] for n in comp for d in graph[n] if d not in comp})
        content = "\n".join(header + [f'import "{d}";' for d in imports]) + "\n\n" + "\n".join(rendered[n] for n in comp)
        (split / filename).write_text(content, encoding="utf-8")
    split_files = sorted(set(filenames.values()))
    assert protoc.main(["protoc", "-I" + str(split), "--descriptor_set_out=" + str(OUT / "4.8.split.descriptor.pb")] + [str(split / f) for f in split_files]) == 0

    cmdids = []
    for row in binary["messages"]:
        if row["cmdid"]:
            raw = row["name"]
            cmdids.append({"cmdid": row["cmdid"], "name": emitted[raw], "original": raw, "name_resolved": not obfuscated(emitted[raw]),
                           "cmdid_verified": True, "arm64_rva": row["cmdid_rva"], "arm64_bytes": row["cmdid_bytes"]})
    cmdids.sort(key=lambda x: x["cmdid"])
    assert len({x["cmdid"] for x in cmdids}) == len(cmdids)
    dump_json(OUT / "cmdids.json", cmdids)
    write_csv(OUT / "cmdids.csv", list(cmdids[0]), cmdids)
    java = (REPO / "src/main/java/emu/grasscutter/net/packet/PacketOpcodes.java").read_text(encoding="utf-8")
    current = {name: int(value) for name, value in re.findall(r"public static final int (\w+) = (\d+);", java)}
    readable = {row["name"]: row for row in cmdids if row["name_resolved"]}
    audit = [{"name": name, "repository_cmdid": value, "cmdid_4_8": readable[name]["cmdid"] if name in readable else "",
              "status": ("same" if value == readable[name]["cmdid"] else "different") if name in readable else "unresolved",
              "original_4_8_type": readable[name]["original"] if name in readable else ""} for name, value in current.items() if name not in ("NONE", "Loop_4_7_0")]
    write_csv(OUT / "repository-opcode-diff.csv", list(audit[0]), audit)
    constants = ["// Inferred message names; all numeric IDs independently checked against ARM64.",
                 "// Integration reference. Review unresolved protocol fields before replacing server code.",
                 "package emu.grasscutter.net.packet;", "", "public final class PacketOpcodes48 {", "    private PacketOpcodes48() {}"]
    for name, row in sorted(readable.items()):
        constants.append(f"    public static final int {name} = {row['cmdid']}; // {row['original']}")
    constants.append("}")
    (OUT / "PacketOpcodes48.java").write_text("\n".join(constants) + "\n", encoding="utf-8")

    mappings = {"type_names": emitted, "type_evidence": match["type_evidence"], "type_conflicts": match["type_conflicts"],
                "field_names": {raw: {str(f.number): {"original": f.name, "name": field_names[(raw, f.number)]} for f in node.fields} for raw, node in t.nodes.items() if node.kind == "message"},
                "field_token_evidence": match["field_evidence"], "field_conflicts": match["field_conflicts"], "name_collisions_reverted": collisions,
                "unchanged_layout_evidence": match["unchanged_layout_evidence"], "split_files": filenames, "recursive_components": recursive}
    dump_json(OUT / "mapping.json", mappings)
    type_translations = {raw: name for raw, name in emitted.items() if raw != name and not obfuscated(name.split('.')[-1])}
    field_translations = {raw: name for raw, name in match["fields"].items() if raw != name}
    flat_options = defaultdict(set)
    for raw, name in type_translations.items():
        flat_options[raw].add(name)
        flat_options[raw.split('.')[-1]].add(name.split('.')[-1])
    for raw, name in field_translations.items():
        flat_options[raw].add(name)
    dump_json(OUT / "typeTranslations.json", type_translations)
    dump_json(OUT / "fieldTranslations.json", field_translations)
    dump_json(OUT / "nameTranslations.json", {raw: next(iter(options)) for raw, options in sorted(flat_options.items()) if len(options) == 1})
    dump_json(OUT / "translation-conflicts.json", {raw: sorted(options) for raw, options in flat_options.items() if len(options) > 1})
    unresolved = [{"original": raw, "kind": node.kind, "cmdid": evidence.get(raw, {}).get("cmdid", 0),
                   "reason": "conflicting-references" if raw in match["type_conflicts"] else "insufficient-unique-evidence"}
                  for raw, node in t.nodes.items() if obfuscated(emitted[raw].split('.')[-1])]
    write_csv(OUT / "unresolved-types.csv", list(unresolved[0]), unresolved)
    stats = {"messages": sum(n.kind == "message" for n in t.nodes.values()), "enums": sum(n.kind == "enum" for n in t.nodes.values()),
             "fields": sum(len(n.fields) for n in t.nodes.values()),
             "readable_messages": sum(n.kind == "message" and not obfuscated(emitted[raw].split('.')[-1]) for raw, n in t.nodes.items()),
             "readable_enums": sum(n.kind == "enum" and not obfuscated(emitted[raw].split('.')[-1]) for raw, n in t.nodes.items()),
             "readable_field_occurrences": sum(not obfuscated(field_names[(raw, f.number)]) for raw, n in t.nodes.items() for f in n.fields),
             "cmdids": len(cmdids), "readable_cmdids": len(readable), "split_files": len(split_files), "recursive_components": len(recursive),
             "opcode_audit": dict(Counter(x['status'] for x in audit)), "reverted_name_collisions": len(collisions)}
    dump_json(OUT / "stats.json", stats)
    print(json.dumps(stats, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
