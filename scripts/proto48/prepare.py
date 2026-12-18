"""Compile the original dump and extract exact descriptors embedded in this repository's Java."""
import codecs
import re
import subprocess
import sys
from common import REPO, WORK, pb, dump_json
from grpc_tools import protoc


def prepare_luna():
    for version in ("5.0.0",):
        source = WORK / f"sources/LunaGC_Proto_{version}/deobf/all-in-one.proto"
        original = source.read_text(encoding="utf-8")
        for rich in (False,):
            text = original.replace("CrystalLinkActivityDetailInfocrystal_link_info", "CrystalLinkActivityDetailInfo crystal_link_info")
            if rich:
                tag = [50000]
                def restore(match):
                    tag[0] += 1
                    return match[1].replace("65535", str(tag[0]))
                text = re.sub(r"/\* protected @ 0x[0-9A-Fa-f]+ \*/\s*//([^\n]+)", restore, text)
            seen = {}
            def enumfix(match):
                body = match[0]
                name = re.search(r"enum\s+(\w+)", body)[1]
                if body in seen:
                    return ""
                seen[body] = True
                body = re.sub(r"^(\s*)(\w+)(\s*=)", lambda m: m[1] + (m[2] if m[2].startswith(name + "_") else name + "_" + m[2]) + m[3], body, flags=re.M)
                zero = re.search(r"^\s*\w+\s*=\s*0\s*;[^\n]*", body, re.M)
                if zero:
                    brace = body.index("{") + 1
                    body = body[:brace] + "\n" + zero[0].strip() + "\n" + body[brace:zero.start()] + body[zero.end():]
                return body
            text = re.sub(r"\benum\s+\w+\s*\{[^{}]*\}", enumfix, text)
            name = f"reference-{version}" + ("-rich" if rich else "")
            path = WORK / "sources" / (name + ".proto")
            path.write_text(text, encoding="utf-8")
            rc = protoc.main(["protoc", "-I" + str(path.parent), "--descriptor_set_out=" + str(WORK / (name + ".pb")), str(path)])
            if rc:
                raise RuntimeError(f"Reference failed to compile: {name}")
            print(f"Compiled {name}")


def main():
    source = WORK / "sources/4.8-archive.proto"
    text = source.read_text(encoding="utf-8")
    # The original puts -1 before 0. Proto3 requires 0 first; no enum value changes.
    text = text.replace("KABGBAFFPME_RET_FAIL = -1;\n\tKABGBAFFPME_RET_SUCC = 0;",
                        "KABGBAFFPME_RET_SUCC = 0;\n\tKABGBAFFPME_RET_FAIL = -1;")
    normalized = WORK / "sources/4.8-normalized.proto"
    normalized.write_text(text, encoding="utf-8")
    rc = protoc.main(["protoc", "-I" + str(source.parent), "--descriptor_set_out=" + str(WORK / "raw.pb"), str(normalized)])
    if rc:
        raise RuntimeError("The original protocol did not compile")
    fds = pb.FileDescriptorSet()
    for path in sorted((REPO / "src/generated/main/java/emu/grasscutter/net/proto").glob("*.java")):
        java = path.read_text(encoding="utf-8")
        match = re.search(r"java.lang.String\[\] descriptorData = \{(.*?)\n    \};", java, re.S)
        if not match:
            raise ValueError(f"Descriptor missing: {path}")
        chunks = re.findall(r'"((?:\\.|[^"\\])*)"', match[1])
        data = "".join(codecs.decode(c, "unicode_escape") for c in chunks).encode("latin1")
        d = fds.file.add()
        d.ParseFromString(data)
    (WORK / "reference-java.pb").write_bytes(fds.SerializeToString())
    print(f"Compiled original protocol; extracted {len(fds.file)} Java reference files")
    prepare_luna()


if __name__ == "__main__":
    main()
