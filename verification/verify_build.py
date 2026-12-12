"""Verify the packaged plugin and run the same standalone regression checks locally and in CI.

Usage: mvn --batch-mode --no-transfer-progress clean verify
       python verification/verify_build.py
Requires the JDK and Maven used for the build; no Python packages are required.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
BASE = "com/minevegascasino/plugin"
CHECKS = {
    "MachineIndexProperties.java": "com.minevegascasino.plugin.machine.MachineIndexProperties",
    "OddsProperties.java": "OddsProperties",
    "HistoryProperties.java": "HistoryProperties",
    "CommandChecks.java": "CommandChecks",
    "LanguageChecks.java": "LanguageChecks",
    "HardeningChecks.java": "com.minevegascasino.plugin.economy.HardeningChecks",
    "ShopChecks.java": "com.minevegascasino.plugin.shop.ShopChecks",
    "QodanaChecks.java": "QodanaChecks",
    "TextApiChecks.java": "TextApiChecks",
    "ManagementChecks.java": "ManagementChecks",
    "ArcadeCoreChecks.java": "com.minevegascasino.plugin.games.arcade.core.ArcadeCoreChecks",
    "ResultPropertyChecks.java": "com.minevegascasino.plugin.games.shared.ResultPropertyChecks",
    "ArcadePaymentChecks.java": "com.minevegascasino.plugin.games.arcade.ArcadePaymentChecks",
    "MachineLifecycleChecks.java": "MachineLifecycleChecks",
    "ArcadeAdapterChecks.java": "com.minevegascasino.plugin.games.arcade.ArcadeAdapterChecks",
    "ArcadeIconChecks.java": "com.minevegascasino.plugin.games.arcade.ArcadeIconChecks",
    "ArcadeVisualChecks.java": "com.minevegascasino.plugin.verification.ArcadeVisualChecks",
    "RoyaleMotionChecks.java": "com.minevegascasino.plugin.verification.RoyaleMotionChecks",
}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def command(arguments: list[str]) -> None:
    shown = arguments.copy()
    if "-cp" in shown:
        shown[shown.index("-cp") + 1] = "<verified JAR and dependency classpath>"
    print("+ " + " ".join(shown), flush=True)
    subprocess.run(arguments, cwd=ROOT, check=True)


def descriptor_value(text: str, key: str) -> str:
    match = re.search(r"(?m)^" + re.escape(key) + r":\s*(.+?)\s*$", text)
    require(match is not None, f"Missing descriptor key: {key}")
    return match.group(1).strip().strip("\"'")


def verify_packages(plugin: zipfile.ZipFile, sources: zipfile.ZipFile) -> None:
    layout = json.loads((ROOT / "verification/package_layout.json").read_text(encoding="utf-8"))
    source_root = ROOT / "src/main/java"
    actual_files = {file.relative_to(source_root).as_posix() for file in source_root.rglob("*.java")}
    expected_files = set()
    for name, package in layout.items():
        directory = BASE + ("/" + package.replace(".", "/") if package else "")
        source_name = f"{directory}/{name}.java"
        class_name = f"{directory}/{name}.class"
        expected_files.add(source_name)
        require(class_name in plugin.namelist(), f"Missing relocated class: {class_name}")
        require(source_name in sources.namelist(), f"Missing source attachment: {source_name}")
        content = (source_root / source_name).read_bytes()
        require(sources.read(source_name) == content, f"Stale source attachment: {source_name}")
        declared = re.search(rb"(?m)^package ([\w.]+);", content)
        require(declared is not None and declared.group(1).decode() == directory.replace("/", "."),
                f"Package/path mismatch: {source_name}")
        if package:
            require(f"{BASE}/{name}.class" not in plugin.namelist(), f"Old class leaked into clean JAR: {name}")
    require(actual_files == expected_files,
            f"Package inventory mismatch: missing={expected_files-actual_files}, extra={actual_files-expected_files}")
    for name in plugin.namelist():
        if name.endswith(".class"):
            data = plugin.read(name)
            magic, minor, major = struct.unpack(">IHH", data[:8])
            require(magic == 0xCAFEBABE and major == 65, f"Expected Java 21 bytecode: {name}: {major}")
    print(f"PackageChecks: {len(layout)} classes, source attachment and Java 21 bytecode verified", flush=True)


def verify_artifacts() -> Path:
    project = ET.parse(ROOT / "pom.xml").getroot()
    artifact = project.findtext("m:artifactId", namespaces=NS)
    version = project.findtext("m:version", namespaces=NS)
    require(bool(artifact and version), "Project artifactId/version missing")
    plugin_path = ROOT / "target" / f"{artifact}-{version}.jar"
    source_path = ROOT / "target" / f"{artifact}-{version}-sources.jar"
    require(plugin_path.is_file() and source_path.is_file(), "Run mvn clean verify before this script")
    with zipfile.ZipFile(plugin_path) as plugin, zipfile.ZipFile(source_path) as sources:
        descriptor = plugin.read("plugin.yml").decode("utf-8")
        require(descriptor_value(descriptor, "version") == version, "POM and packaged plugin version differ")
        require(descriptor_value(descriptor, "main") == "com.minevegascasino.plugin.MineVegasCasinoPlugin",
                "Plugin entrypoint changed")
        require("${project.version}" not in descriptor, "plugin.yml was not Maven-filtered")
        resources = ["config.yml", "shop.yml", "games.yml", "arcade-models.json", "lang/stock-defaults-7612177.json"] + [path.relative_to(ROOT / "src/main/resources").as_posix() for path in (ROOT / "src/main/resources/lang").rglob("*.yml")]
        for resource in resources:
            expected = (ROOT / "src/main/resources" / resource).read_bytes()
            require(plugin.read(resource) == expected, f"Resource was filtered or changed: {resource}")
        verify_packages(plugin, sources)
    print(f"ArtifactChecks: {plugin_path.name}, version and unfiltered language resources verified", flush=True)
    return plugin_path


def verify_java(jar: Path) -> None:
    classpath_file = ROOT / "target/verification-classpath.txt"
    maven = shutil.which("mvn.cmd") if os.name == "nt" else shutil.which("mvn")
    require(maven is not None, "Maven is not available on PATH")
    command([maven, "--batch-mode", "--no-transfer-progress", "-q", "dependency:build-classpath",
             "-Dmdep.outputFile=target/verification-classpath.txt"])
    dependencies = classpath_file.read_text(encoding="utf-8").strip()
    require(bool(dependencies), "Empty dependency classpath")
    classpath = os.pathsep.join([str(jar), dependencies])
    lint_output = ROOT / "target/lint-checks"
    lint_output.mkdir(parents=True, exist_ok=True)
    production_sources = [str(path) for path in (ROOT / "src/main/java").rglob("*.java")]
    command(["javac", "--release", "21", "-encoding", "UTF-8", "-Xlint:rawtypes,unchecked,cast,deprecation", "-Werror",
             "-cp", dependencies, "-d", str(lint_output), *production_sources])
    output = ROOT / "target/standalone-checks"
    output.mkdir(parents=True, exist_ok=True)
    # Only the verifier files compile here. The plugin comes from the distributable JAR,
    # not target/classes, so stale classes cannot make this check pass.
    filenames = [str(ROOT / "verification" / filename) for filename in CHECKS]
    command(["javac", "--release", "21", "-encoding", "UTF-8", "-cp", classpath, "-d", str(output), *filenames])
    for name in CHECKS.values():
        command(["java", "-Dfile.encoding=UTF-8", "-cp", str(output) + os.pathsep + classpath, name])
    command(["javac", "--release", "21", "-encoding", "UTF-8", "-d", str(output),
             str(ROOT / "verification/CompareCore.java")])


def main() -> None:
    jar = verify_artifacts()
    verify_java(jar)
    # The local pairing tool refuses to use a stale report for a different JAR.
    report = {"schema": 1, "status": "passed", "jar": jar.name,
              "jar_sha256": hashlib.sha256(jar.read_bytes()).hexdigest(), "checks": list(CHECKS.values()),
              "live_server_started": False, "live_vault_provider_started": False,
              "python_tests": "run separately; not claimed by this Java/JAR report"}
    (ROOT / "target/build-verification.json").write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    print("Build verification passed. No Minecraft server or live Vault provider was started.", flush=True)


if __name__ == "__main__":
    try:
        main()
    except (AssertionError, OSError, subprocess.CalledProcessError, zipfile.BadZipFile) as error:
        print(f"Build verification failed: {error}", file=sys.stderr)
        raise SystemExit(1)
