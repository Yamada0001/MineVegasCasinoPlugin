"""Compare reconstructed JAR structure with the supplied original; never execute plugin code."""
import hashlib
import json
import struct
import sys
import zipfile
from pathlib import Path


class ClassReader:
    def __init__(self, data):
        self.data = data
        self.pos = 0

    def take(self, n):
        value = self.data[self.pos:self.pos + n]
        if len(value) != n:
            raise ValueError("Truncated class file")
        self.pos += n
        return value

    def u1(self):
        return self.take(1)[0]

    def u2(self):
        return struct.unpack(">H", self.take(2))[0]

    def u4(self):
        return struct.unpack(">I", self.take(4))[0]

    def parse(self):
        if self.u4() != 0xCAFEBABE:
            raise ValueError("Invalid class magic")
        minor, major = self.u2(), self.u2()
        count = self.u2()
        cp = [None] * count
        i = 1
        while i < count:
            tag = self.u1()
            if tag == 1:
                cp[i] = (tag, self.take(self.u2()).decode("utf-8", errors="replace"))
            elif tag in (3, 4):
                cp[i] = (tag, self.take(4).hex())
            elif tag in (5, 6):
                cp[i] = (tag, self.take(8).hex())
                i += 1
            elif tag in (7, 8, 16, 19, 20):
                cp[i] = (tag, self.u2())
            elif tag in (9, 10, 11, 12, 17, 18):
                cp[i] = (tag, self.u2(), self.u2())
            elif tag == 15:
                cp[i] = (tag, self.u1(), self.u2())
            else:
                raise ValueError(f"Unsupported constant-pool tag {tag}")
            i += 1

        def text(index):
            return cp[index][1]

        def classname(index):
            return text(cp[index][1]) if index else None

        def attributes():
            attrs = {}
            for _ in range(self.u2()):
                key = text(self.u2())
                attrs[key] = self.take(self.u4())
            return attrs

        def members(is_method=False):
            result = {}
            for _ in range(self.u2()):
                flags = self.u2()
                name, descriptor = text(self.u2()), text(self.u2())
                attrs = attributes()
                if flags & 0x1000 or "Synthetic" in attrs or (is_method and flags & 0x0040):
                    continue
                item = {"access": flags}
                if "ConstantValue" in attrs:
                    entry = cp[struct.unpack(">H", attrs["ConstantValue"])[0]]
                    item["constant"] = text(entry[1]) if entry[0] == 8 else entry[1]
                result[f"{name} {descriptor}"] = item
            return result

        access = self.u2()
        name, super_name = classname(self.u2()), classname(self.u2())
        interfaces = sorted(classname(self.u2()) for _ in range(self.u2()))
        fields, methods = members(), members(True)
        attributes()
        refs = set()
        for entry in cp:
            if entry and entry[0] in (9, 10, 11):
                owner = classname(entry[1])
                nat = cp[entry[2]]
                if not owner.startswith(("com/minevegascasino/", "java/", "javax/", "[")):
                    refs.add(f"{entry[0]} {owner}.{text(nat[1])} {text(nat[2])}")
        return {"name": name, "access": access, "major": major, "minor": minor,
                "super": super_name, "interfaces": interfaces, "fields": fields,
                "methods": methods, "external_refs": refs}


def inventory(path):
    result = {}
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if name.endswith(".class"):
                result[name] = ClassReader(archive.read(name)).parse()
    return result


def verify(original, rebuilt):
    left, right = inventory(original), inventory(rebuilt)
    left_real = {n: c for n, c in left.items() if not c["access"] & 0x1000}
    right_real = {n: c for n, c in right.items() if not c["access"] & 0x1000}
    mismatches = []
    for name in sorted(left_real.keys() & right_real.keys()):
        a, b = left_real[name], right_real[name]
        for facet in ("access", "super", "interfaces", "fields", "methods"):
            if a[facet] != b[facet]:
                mismatches.append({"class": name, "facet": facet,
                                   "original": a[facet], "rebuilt": b[facet]})
    resources = []
    with zipfile.ZipFile(original) as a, zipfile.ZipFile(rebuilt) as b:
        for name in ("plugin.yml", "config.yml", "shop.yml"):
            da = a.read(name)
            db = b.read(name) if name in b.namelist() else b""
            resources.append({"path": name, "identical": da == db,
                              "original_sha256": hashlib.sha256(da).hexdigest(),
                              "rebuilt_sha256": hashlib.sha256(db).hexdigest()})
    refs_a = set().union(*(c["external_refs"] for c in left.values()))
    refs_b = set().union(*(c["external_refs"] for c in right.values()))
    missing = sorted(left_real.keys() - right_real.keys())
    extra = sorted(right_real.keys() - left_real.keys())
    report = {
        "original_sha256": hashlib.sha256(Path(original).read_bytes()).hexdigest(),
        "rebuilt_sha256": hashlib.sha256(Path(rebuilt).read_bytes()).hexdigest(),
        "original_class_count": len(left), "rebuilt_class_count": len(right),
        "original_non_synthetic_class_count": len(left_real),
        "rebuilt_non_synthetic_class_count": len(right_real),
        "original_non_synthetic_method_count": sum(len(c["methods"]) for c in left_real.values()),
        "missing_non_synthetic_classes": missing,
        "extra_non_synthetic_classes": extra,
        "signature_or_constant_mismatches": mismatches,
        "original_class_major_versions": sorted({c["major"] for c in left.values()}),
        "rebuilt_class_major_versions": sorted({c["major"] for c in right.values()}),
        "resources": resources,
        "new_external_member_references": sorted(refs_b - refs_a),
        "removed_external_member_references": sorted(refs_a - refs_b),
        "limitations": [
            "This verifies structure, member signatures, constants and selected resources, not full behavioral equivalence.",
            "Compiler-generated synthetic classes, members and bridge methods are excluded from signature checks.",
            "Manifests and Maven packaging metadata can legitimately differ. Generic signatures and annotations are not compared.",
            "New or removed external references are reported for review, not automatically classified as behavioral differences."
        ]
    }
    report["passed"] = (not missing and not extra and not mismatches
                        and all(r["identical"] for r in resources)
                        and report["original_class_major_versions"] == report["rebuilt_class_major_versions"])
    return report


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        raise SystemExit("Usage: python check_artifact.py ORIGINAL.jar REBUILT.jar [REPORT.json]")
    result = verify(sys.argv[1], sys.argv[2])
    if len(sys.argv) == 4:
        Path(sys.argv[3]).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, ensure_ascii=True, indent=2))
    raise SystemExit(0 if result["passed"] else 1)
