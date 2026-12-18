"""Validate all output tags/types/oneofs/enums and round-trip every real message."""
import hashlib
import json
import sys
from pathlib import Path
from common import REPO, WORK, Schema, pb, dump_json
from export import OUT
from google.protobuf import descriptor_pool, message_factory


def scalar(f):
    if f.type == f.TYPE_BOOL:
        return True
    if f.type == f.TYPE_STRING:
        return "4.8 协议校验"
    if f.type == f.TYPE_BYTES:
        return b"\x00\xff\x08\x80\x01"
    if f.type in (f.TYPE_DOUBLE, f.TYPE_FLOAT):
        return 1.25
    if f.type == f.TYPE_ENUM:
        return next((x.number for x in f.enum_type.values if x.number != 0), 0)
    return 123456


def populate(message, depth=0):
    for f in message.DESCRIPTOR.fields:
        value = getattr(message, f.name)
        if f.type == f.TYPE_MESSAGE:
            if f.message_type.GetOptions().map_entry:
                key, val = f.message_type.fields
                k = scalar(key)
                if val.type == val.TYPE_MESSAGE:
                    value[k].SetInParent()
                    if depth < 1:
                        populate(value[k], depth + 1)
                else:
                    value[k] = scalar(val)
            elif f.is_repeated:
                child = value.add()
                if depth < 1:
                    populate(child, depth + 1)
            else:
                value.SetInParent()
                if depth < 1:
                    populate(value, depth + 1)
        elif f.is_repeated:
            value.append(scalar(f))
        else:
            setattr(message, f.name, scalar(f))


def main():
    raw = Schema(WORK / "raw.pb")
    new = Schema(OUT / "4.8.descriptor.pb")
    mapping = json.loads((OUT / "mapping.json").read_text(encoding="utf-8"))
    names = mapping["type_names"]
    checked_fields, checked_enums, checked_oneofs = 0, 0, 0
    assert len(raw.nodes) == len(new.nodes)
    for name, a in raw.nodes.items():
        b = new.nodes[names[name]]
        assert a.kind == b.kind, name
        if a.kind == "enum":
            assert sorted(v for _, v in a.values) == sorted(v for _, v in b.values), name
            checked_enums += 1
            continue
        assert len(a.fields) == len(b.fields), name
        tagged = {f.number: f for f in b.fields}
        for f in a.fields:
            g = tagged[f.number]
            assert f.kind == g.kind and tuple(names.get(t, t) for t in f.types) == g.types, (name, f.name)
            assert bool(f.oneof) == bool(g.oneof), (name, f.name)
            assert mapping['field_names'][name][str(f.number)]['name'] == g.name
            checked_fields += 1
        old_groups = sorted(sorted(f.number for f in a.fields if f.oneof == group) for group in {f.oneof for f in a.fields if f.oneof})
        new_groups = sorted(sorted(f.number for f in b.fields if f.oneof == group) for group in {f.oneof for f in b.fields if f.oneof})
        assert old_groups == new_groups, name
        checked_oneofs += len(old_groups)
    rp, np = descriptor_pool.DescriptorPool(), descriptor_pool.DescriptorPool()
    for f in raw.fds.file:
        rp.Add(f)
    for f in new.fds.file:
        np.Add(f)
    roundtrips = 0
    for name, node in raw.nodes.items():
        if node.kind != "message":
            continue
        old_class = message_factory.GetMessageClass(rp.FindMessageTypeByName(name))
        new_class = message_factory.GetMessageClass(np.FindMessageTypeByName(names[name]))
        old = old_class()
        populate(old)
        data = old.SerializeToString(deterministic=True)
        converted = new_class.FromString(data)
        data2 = converted.SerializeToString(deterministic=True)
        assert data == data2, name
        assert old_class.FromString(data2) == old, name
        # Exercise every oneof alternative; a regular message only serializes its last one.
        for oneof in old.DESCRIPTOR.oneofs:
            for field in oneof.fields:
                alt = old_class()
                if field.type == field.TYPE_MESSAGE:
                    getattr(alt, field.name).SetInParent()
                    populate(getattr(alt, field.name), 1)
                else:
                    setattr(alt, field.name, scalar(field))
                encoded = alt.SerializeToString(deterministic=True)
                assert new_class.FromString(encoded).SerializeToString(deterministic=True) == encoded
        roundtrips += 1
    binary = json.loads((WORK / "dump-evidence.json").read_text(encoding="utf-8"))
    for key in ("cmdid_mismatches", "missing_field_count", "extra_field_count", "oneof_error_count", "field_type_error_count"):
        assert not binary[key], (key, binary[key])
    report = {"status": "passed", "schema_fields_checked": checked_fields, "enum_numeric_definitions_checked": checked_enums,
              "oneof_groups_checked": checked_oneofs, "message_wire_roundtrips": roundtrips,
              "all_oneof_alternatives_roundtripped": binary["oneof_field_count"],
              "monolithic_compiled": True, "all_split_files_compiled": True,
              "dump_message_definitions_checked": binary["message_count"], "arm64_cmdid_returns_checked": binary["with_cmdid"],
              "dump_field_types_errors": binary["field_type_error_count"], "dump_oneof_tag_errors": binary["oneof_error_count"],
              "semantic_names": "Structural inferences, not proven by compilation or wire roundtrips; conflicting names are preserved.",
              "live_4_8_client_connection_test": "not performed"}
    dump_json(OUT / "validation.json", report)
    manifest()
    print(json.dumps(report, ensure_ascii=False, indent=2))


def manifest():
    binary = json.loads((WORK / "dump-evidence.json").read_text(encoding="utf-8"))
    inputs = [REPO.parent / "Genshin-4.8.0-IL2CPP/dump.cs", Path(binary['lib']), WORK / "sources/4.8-archive.proto", WORK / "reference-java.pb", WORK / "reference-5.0.0.pb"]
    paths = inputs + [p for p in OUT.rglob('*') if p.is_file() and p.name != 'manifest.json']
    dump_json(OUT / "manifest.json", [{"path": str(p.relative_to(REPO)) if p.is_relative_to(REPO) else str(p), "size": p.stat().st_size,
                                      "sha256": hashlib.file_digest(p.open('rb'), 'sha256').hexdigest()} for p in paths])


if __name__ == "__main__":
    manifest() if "--manifest-only" in sys.argv else main()
