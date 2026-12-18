"""Independently verify the Windows proto archive using the local Android ARM64 client."""
import argparse
from collections import Counter
from pathlib import Path
import re
import struct
import sys
from common import REPO, WORK, Schema, dump_json


def blocks(path):
    text = Path(path).read_text(encoding="utf-8")
    result = {}
    for b in re.split(r"(?=^// Namespace:)", text, flags=re.M):
        m = re.search(r"^[^\n]*\b(?:class|enum|struct) ([\w.]+)[^\n]*// TypeDefIndex: (\d+)", b, re.M)
        if m:
            result[m[1]] = (int(m[2]), b)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dump", type=Path, default=REPO.parent / "Genshin-4.8.0-IL2CPP/dump.cs")
    parser.add_argument("--lib", type=Path, default=REPO.parent / "Genshin+Impact_4.8.0_24603909_24822834_APKPure_dump/lib/arm64-v8a/libil2cpp.so")
    args = parser.parse_args()
    data = args.lib.read_bytes()
    # Read the ELF program headers directly; no dependency on hardcoded virtual offsets.
    assert data[:5] == b"\x7fELF\x02"
    phoff = struct.unpack_from("<Q", data, 32)[0]
    phentsize, phnum = struct.unpack_from("<HH", data, 54)
    segments = [struct.unpack_from("<IIQQQQQQ", data, phoff + phentsize * i) for i in range(phnum)]
    def offset(va):
        for typ, flags, off, addr, _, size, _, _ in segments:
            if typ == 1 and addr <= va < addr + size:
                return off + va - addr
        raise ValueError(hex(va))
    def constant_return(va):
        # Accept only an immediate move to w0 and a RET. Do not infer from arbitrary immediates.
        a, b = struct.unpack_from("<II", data, offset(va))
        if a & 0xFFE0001F == 0x52800000 and b == 0xD65F03C0:
            return (a >> 5) & 0xFFFF
        return None
    schema = Schema(WORK / "raw.pb")
    archive = (WORK / "sources/4.8-archive.proto").read_text(encoding="utf-8")
    cmdids = {name: int(cmd) for cmd, name in re.findall(r"// CmdId: (\d+)[^\n]*\nmessage (\w+)", archive)}
    dump = blocks(args.dump)
    dump_names = {}
    for name in schema.nodes:
        if name in dump:
            dump_names[name] = name
        elif "." in name:
            parent, leaf = name.rsplit(".", 1)
            candidates = [x for x in dump if x.startswith(parent + ".") and x.endswith("." + leaf)]
            if len(candidates) == 1:
                dump_names[name] = candidates[0]
    results = []
    mismatches = []
    for name, n in schema.nodes.items():
        if n.kind != "message":
            continue
        index, block = dump[dump_names[name]]
        fields = {m[2]: {"type": m[1], "offset": m[3]} for m in re.finditer(r"^\s*(?:private|public|protected|internal) (?!static)(?:readonly )?([^\n;]+?) (\w+); // (0x[0-9A-F]+)", block, re.M)}
        missing = [f.name for f in n.fields if not f.oneof and f.name not in fields]
        extras = [f for f in fields if f not in {x.name for x in n.fields}]
        oneof_fields = [f for f in n.fields if f.oneof]
        case_values = {}
        case_storage = []
        object_storage = []
        for f in extras:
            typ = fields[f]["type"]
            if typ == "object":
                object_storage.append(f)
            elif typ in dump:
                enum_block = dump[typ][1]
                values = re.findall(r"public const [^\n]+? (\w+) = (\d+);", enum_block)
                if values:
                    case_storage.append(f)
                    case_values.update({name.replace('_', '').lower(): int(value) for name, value in values})
        oneof_errors = []
        for f in oneof_fields:
            actual = case_values.get(f.name.replace('_', '').lower())
            if actual != f.number:
                oneof_errors.append({"field": f.name, "tag": f.number, "case_value": actual})
        extra = [f for f in extras if f not in case_storage + object_storage]
        aliases = {"uint32": "uint", "uint64": "ulong", "int32": "int", "int64": "long", "fixed32": "uint", "fixed64": "ulong",
                   "sint32": "int", "sint64": "long", "sfixed32": "int", "sfixed64": "long", "bytes": "EHBHLMPOMGO"}
        def cs_type(t):
            return aliases.get(t, dump_names.get(t, t))
        type_errors = []
        for f in n.fields:
            if f.oneof or f.name not in fields:
                continue
            cs = fields[f.name]["type"]
            if f.kind == "single":
                ok = cs == cs_type(f.types[0])
            elif f.kind == "map":
                ok = any(cs == prefix + "<" + ", ".join(cs_type(t) for t in f.types) + ">" for prefix in ("HHMBGEIIAIB", "BKJCHNNCCIP"))
            else:
                ok = any(cs == prefix + "<" + cs_type(f.types[0]) + ">" for prefix in ("HEHALKBCPEL", "BJCMDAEOILM"))
            if not ok:
                type_errors.append({"field": f.name, "proto": [f.kind, f.types], "dump": cs})
        methods = re.findall(r"// RVA: (0x[0-9A-F]+)[^\n]*\n\s*// MethodIndex:[^\n]*Slot: (\d+)\n\s*([^\n]+)", block)
        cmd_method = next(((int(va, 16), sig) for va, slot, sig in methods if slot == "10"), None)
        value = constant_return(cmd_method[0]) if cmd_method else 0
        expected = cmdids.get(name, 0)
        if value != expected:
            mismatches.append({"name": name, "archive": expected, "arm64": value})
        results.append({"name": name, "type_index": index, "cmdid": value, "cmdid_rva": hex(cmd_method[0]) if cmd_method else None,
                        "cmdid_bytes": data[offset(cmd_method[0]):offset(cmd_method[0])+8].hex() if cmd_method else None,
                        "fields": fields, "missing_fields": missing, "extra_fields": extra,
                        "oneof_field_count": len(oneof_fields), "oneof_errors": oneof_errors, "field_type_errors": type_errors,
                        "methods": {slot: {"rva": va, "signature": sig} for va, slot, sig in methods}})
    report = {"dump": str(args.dump), "lib": str(args.lib), "message_count": len(results), "with_cmdid": sum(bool(x['cmdid']) for x in results),
              "cmdid_mismatches": mismatches, "missing_field_count": sum(len(x['missing_fields']) for x in results),
              "extra_field_count": sum(len(x['extra_fields']) for x in results), "messages": results}
    report["oneof_field_count"] = sum(x["oneof_field_count"] for x in results)
    report["oneof_error_count"] = sum(len(x["oneof_errors"]) for x in results)
    report["field_type_error_count"] = sum(len(x["field_type_errors"]) for x in results)
    # A named engine conversion supplies semantic evidence absent from the dump's
    # obfuscated members. AArch64 returns Vector3 as the HFA registers s0/s1/s2.
    text = args.dump.read_text(encoding="utf-8")
    conv = re.search(r"// RVA: (0x[0-9A-F]+)[^\n]*\n\s*// MethodIndex:[^\n]*\n\s*public static Vector3 FromProto\(BNLPFBMPCMG protoVec\)", text)
    assert conv
    va = int(conv[1], 16)
    pair, load = struct.unpack_from("<II", data, offset(va) + 28)
    assert pair & 0xFFC00000 == 0x2D400000 and pair & 31 == 0 and (pair >> 10) & 31 == 1 and (pair >> 5) & 31 == 1
    assert ((pair >> 15) & 127) * 4 == 0x1C
    assert load & 0xFFC00000 == 0xBD400000 and load & 31 == 2 and (load >> 5) & 31 == 1 and ((load >> 10) & 4095) * 4 == 0x24
    vector = next(x for x in results if x["name"] == "BNLPFBMPCMG")
    inverse = {int(v["offset"], 16): k for k, v in vector["fields"].items()}
    report["semantic_field_anchors"] = {inverse[off]: {"name": name, "message": "BNLPFBMPCMG", "method": "Vector3 FromProto(BNLPFBMPCMG protoVec)", "rva": hex(va), "offset": hex(off), "register": f"s{i}"}
                                       for i, (off, name) in enumerate(((0x1C, "x"), (0x20, "y"), (0x24, "z")))}
    dump_json(WORK / "dump-evidence.json", report)
    print({k: v for k, v in report.items() if k != "messages"})


if __name__ == "__main__":
    main()
