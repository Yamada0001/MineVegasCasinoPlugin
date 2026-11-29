"""Compare reconstructed JAR structure with the supplied original; never execute plugin code."""
import argparse
import hashlib
import json
import re
import struct
import zipfile
from pathlib import Path


class Relocations:
    """Normalize only explicitly mapped plugin classes, including their nested classes."""
    ROOT = "com/minevegascasino/plugin/"

    def __init__(self, path):
        self.path = Path(path).resolve()
        raw = self.path.read_bytes()

        def unique_pairs(pairs):
            result = {}
            for key, value in pairs:
                if key in result:
                    raise ValueError(f"Duplicate package-layout class: {key}")
                result[key] = value
            return result

        layout = json.loads(raw.decode("utf-8-sig"), object_pairs_hook=unique_pairs)
        if not isinstance(layout, dict) or not layout:
            raise ValueError("Package layout must be a nonempty classstem-to-package JSON object")
        self.names = {}
        for stem, package in layout.items():
            if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*", stem):
                raise ValueError(f"Invalid package-layout classstem: {stem!r}")
            if not isinstance(package, str) or (package and not re.fullmatch(
                    r"[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)*", package)):
                raise ValueError(f"Invalid relative package for {stem}: {package!r}")
            if stem == "MineVegasCasinoPlugin" and package:
                raise ValueError("MineVegasCasinoPlugin must remain in the root plugin package")
            if package:
                self.names[self.ROOT + package.replace(".", "/") + "/" + stem] = self.ROOT + stem
        self.sha256 = hashlib.sha256(raw).hexdigest()

    def internal_name(self, name):
        if name is None:
            return None
        if name.startswith("["):
            return self.descriptor(name)
        outer, separator, nested = name.partition("$")
        return self.names.get(outer, outer) + separator + nested

    def descriptor(self, value):
        return re.sub(r"L([^;]+);", lambda match: "L" + self.internal_name(match[1]) + ";", value)

    def archive_path(self, value):
        match = re.fullmatch(r"(META-INF/versions/[0-9]+/)?(.+)\.class", value)
        if not match:
            return value
        return (match[1] or "") + self.internal_name(match[2]) + ".class"


class ClassReader:
    def __init__(self, data, relocations=None):
        self.data = data
        self.pos = 0
        self.relocations = relocations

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
            name = text(cp[index][1]) if index else None
            return self.relocations.internal_name(name) if self.relocations else name

        def descriptor(index):
            value = text(index)
            return self.relocations.descriptor(value) if self.relocations else value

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
                name, member_descriptor = text(self.u2()), descriptor(self.u2())
                attrs = attributes()
                if flags & 0x1000 or "Synthetic" in attrs or (is_method and flags & 0x0040):
                    continue
                item = {"access": flags}
                if "ConstantValue" in attrs:
                    entry = cp[struct.unpack(">H", attrs["ConstantValue"])[0]]
                    item["constant"] = text(entry[1]) if entry[0] == 8 else entry[1]
                key = f"{name} {member_descriptor}"
                if key in result:
                    raise ValueError(f"Member signature collision after normalization: {key}")
                result[key] = item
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
                    refs.add(f"{entry[0]} {owner}.{text(nat[1])} {descriptor(nat[2])}")
        return {"name": name, "access": access, "major": major, "minor": minor,
                "super": super_name, "interfaces": interfaces, "fields": fields,
                "methods": methods, "external_refs": refs}


def inventory(path, relocations=None):
    result = {}
    sources = {}
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            name = entry.filename
            if name.endswith(".class"):
                key = relocations.archive_path(name) if relocations else name
                if key in result:
                    raise ValueError(f"Class path collision in {path}: {sources[key]} and {name} -> {key}")
                result[key] = ClassReader(archive.read(entry), relocations).parse()
                sources[key] = name
    return result


def verify(original, rebuilt, relocated=False, layout_path=None):
    relocations = Relocations(layout_path or Path(__file__).with_name("package_layout.json")) if relocated else None
    left, right = inventory(original, relocations), inventory(rebuilt, relocations)
    left_real = {n: c for n, c in left.items() if not c["access"] & 0x1000}
    right_real = {n: c for n, c in right.items() if not c["access"] & 0x1000}
    mismatches = []
    for name in sorted(left_real.keys() & right_real.keys()):
        a, b = left_real[name], right_real[name]
        for facet in ("name", "access", "super", "interfaces", "fields", "methods"):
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
        "comparison_mode": "relocated" if relocated else "strict",
        "relocations_normalized": relocated,
        "relocation_notice": ("relocations normalized but intentional unrelated changes may still produce mismatches."
                              if relocated else "Strict mode: package relocations are not normalized."),
        "package_layout": ({"path": str(relocations.path), "sha256": relocations.sha256,
                            "relocated_classstem_count": len(relocations.names)} if relocations else None),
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
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("original", metavar="ORIGINAL.jar")
    parser.add_argument("rebuilt", metavar="REBUILT.jar")
    parser.add_argument("report", metavar="REPORT.json", nargs="?")
    parser.add_argument("--relocated", action="store_true",
                        help="Normalize only mapped package relocations; retain all unrelated differences")
    parser.add_argument("--layout", type=Path,
                        help="Classstem-to-relative-package JSON (default: package_layout.json beside this script)")
    args = parser.parse_args()
    if args.layout and not args.relocated:
        parser.error("--layout requires --relocated; default comparison is strict")
    try:
        result = verify(args.original, args.rebuilt, args.relocated, args.layout)
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        parser.exit(2, f"Artifact check error: {error}\n")
    if args.report:
        Path(args.report).write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, ensure_ascii=True, indent=2))
    raise SystemExit(0 if result["passed"] else 1)
