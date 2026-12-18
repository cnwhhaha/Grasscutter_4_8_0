"""Descriptor utilities. Field numbers are intentionally excluded from cross-version matching."""
from pathlib import Path
import sys
from dataclasses import dataclass, field
from collections import Counter
import re

REPO = Path(__file__).resolve().parents[2]
WORK = REPO / "analysis/proto48"
sys.path.insert(0, str(WORK / "tools/python-libs"))
from google.protobuf import descriptor_pb2 as pb


def obfuscated(s):
    return re.fullmatch(r"[A-P]{11}", s) is not None


@dataclass
class Field:
    name: str
    number: int
    kind: str
    types: tuple
    oneof: str = ""


@dataclass
class Node:
    name: str
    kind: str
    fields: list = field(default_factory=list)
    values: list = field(default_factory=list)
    parent: str = ""
    cmdid: int = 0
    descriptor: object = None


class Schema:
    def __init__(self, path):
        self.fds = pb.FileDescriptorSet.FromString(Path(path).read_bytes())
        self.nodes = {}
        self.maps = {}
        for f in self.fds.file:
            prefix = f.package
            for m in f.message_type:
                self.message(m, prefix)
            for e in f.enum_type:
                self.enum(e, prefix)
        for n in self.nodes.values():
            if n.kind != "message":
                continue
            for f in n.descriptor.field:
                oneof = n.descriptor.oneof_decl[f.oneof_index].name if f.HasField("oneof_index") else ""
                if f.type_name.lstrip(".") in self.maps:
                    k, v = self.maps[f.type_name.lstrip(".")].field
                    n.fields.append(Field(f.name, f.number, "map", (self.type(k), self.type(v)), oneof))
                else:
                    n.fields.append(Field(f.name, f.number, "repeated" if f.label == 3 else "single", (self.type(f),), oneof))
        self.parents = {}
        for n in self.nodes.values():
            for f in n.fields:
                for t in f.types:
                    if t in self.nodes:
                        self.parents.setdefault(t, []).append((n.name, f))

    def type(self, f):
        return f.type_name.lstrip(".") if f.type in (11, 14) else pb.FieldDescriptorProto.Type.Name(f.type).removeprefix("TYPE_").lower()

    def message(self, m, prefix):
        name = ".".join(filter(None, (prefix, m.name)))
        if m.options.map_entry:
            self.maps[name] = m
            return
        self.nodes[name] = Node(name, "message", parent=prefix, descriptor=m)
        for x in m.nested_type:
            self.message(x, name)
        for e in m.enum_type:
            self.enum(e, name)

    def enum(self, e, prefix):
        name = ".".join(filter(None, (prefix, e.name)))
        self.nodes[name] = Node(name, "enum", parent=prefix, values=[(v.name, v.number) for v in e.value], descriptor=e)


def enum_values(n):
    prefix = n.name.split(".")[-1] + "_"
    return frozenset((name.removeprefix(prefix), value) for name, value in n.values)


def field_shape(f, schema, mapping=None, target=False, names=None):
    def typ(t):
        if t not in schema.nodes:
            return t
        n = schema.nodes[t]
        if mapping is not None:
            if target and t in mapping:
                return "@" + mapping[t]
            if not target and t in mapping.values():
                return "@" + t
        if n.kind == "enum":
            return "enum:" + repr(sorted(enum_values(n)))
        return "message"
    return (f.kind, tuple(typ(t) for t in f.types), bool(f.oneof))


def counter(n, schema, mapping=None, target=False):
    return Counter(field_shape(f, schema, mapping, target) for f in n.fields)


def dump_json(path, value):
    import json
    Path(path).write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
