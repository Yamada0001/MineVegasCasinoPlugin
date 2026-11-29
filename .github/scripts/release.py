#!/usr/bin/env python3
"""Prepare verified Maven artifacts; publish them using gh without replacing assets.

Only the Python standard library is required. `prepare` evaluates Maven metadata
and snapshots ce-latest assets through gh but never builds or tests. CI uses a
read-only GH_TOKEN for preparation; only `publish` receives contents:write and
permits push/workflow_dispatch on the default main branch.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from urllib.parse import urlencode
import zipfile


class ReleaseError(RuntimeError):
    """A validation failure that must not be repaired by overwriting a release."""


SHA_PATTERN = re.compile(r"[0-9a-f]{40}\Z")
VERSION_PATTERN = re.compile(r"[0-9][A-Za-z0-9]*(?:[._+-][A-Za-z0-9]+)*\Z")
NAME_PATTERN = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,79}\Z")
COORDINATE_PATTERN = re.compile(r"[A-Za-z0-9_]+(?:[.-][A-Za-z0-9_]+)*\Z")
ANSI_PATTERN = re.compile(r"\x1b\[[0-?]*[ -/]*[@-~]")
NOTES_NAME = "RELEASE_NOTES.md"
SUMS_NAME = "SHA256SUMS"
MANIFEST_NAME = "release.json"

# Also works when this script is loaded by the offline tests using importlib.
sys.path.insert(0, str(Path(__file__).resolve().parent))
import qodana_report


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ReleaseError(message)


def safe_version(value: str) -> str:
    require(isinstance(value, str) and len(value) <= 80
            and VERSION_PATTERN.fullmatch(value) is not None,
            "Maven version must be a safe, numeric-leading release identifier")
    return value


def safe_name(value: str) -> str:
    require(isinstance(value, str) and NAME_PATTERN.fullmatch(value) is not None
            and ".." not in value and not value.endswith("."),
            "Plugin name must be a safe ASCII filename component")
    return value


def safe_repository(value: str) -> str:
    parts = value.split("/") if isinstance(value, str) else []
    require(len(parts) == 2 and all(re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}", p)
                                  and ".." not in p for p in parts),
            "Repository must have the form owner/repository")
    return value


def context_from_env(environment: dict[str, str] | None = None) -> dict:
    environment = os.environ if environment is None else environment
    values = {}
    for key in ("SHA", "REPOSITORY", "REF", "EVENT", "RUN_ID"):
        value = environment.get("RELEASE_" + key, "")
        require(bool(value), "Missing CI environment variable RELEASE_" + key)
        values[key] = value
    require(SHA_PATTERN.fullmatch(values["SHA"]) is not None, "Expected a full lowercase commit SHA")
    safe_repository(values["REPOSITORY"])
    ref = values["REF"]
    require(len(ref) <= 512 and re.fullmatch(r"refs/(?:heads|tags|pull)/[A-Za-z0-9_./+-]+", ref)
            is not None and ".." not in ref and "//" not in ref
            and not ref.endswith(("/", ".")), "Unsafe or unsupported Git ref")
    require(values["EVENT"] in {"push", "pull_request", "workflow_dispatch"},
            "Unsupported workflow event")
    require(re.fullmatch(r"[1-9][0-9]{0,19}", values["RUN_ID"]) is not None, "Unsafe workflow run ID")
    return {
        "commit": values["SHA"],
        "short_sha": values["SHA"][:7],
        "repository": values["REPOSITORY"],
        "ref": ref,
        "event": values["EVENT"],
        "run_id": values["RUN_ID"],
        "run_url": "https://github.com/" + values["REPOSITORY"] + "/actions/runs/" + values["RUN_ID"],
    }


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def run_checked(arguments: list[str], *, cwd: Path | None = None) -> str:
    try:
        result = subprocess.run(arguments, cwd=cwd, capture_output=True, text=True,
                                encoding="utf-8", errors="replace", check=False, timeout=180)
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise ReleaseError("Could not run " + arguments[0] + ": " + str(exc)) from exc
    require(result.returncode == 0, arguments[0] + " failed: " + result.stderr[-1500:])
    return result.stdout


def maven_value(root: Path, expression: str) -> str:
    executable = shutil.which("mvn")
    require(executable is not None, "Maven must be installed for prepare")
    result = run_checked([executable, "--batch-mode", "--no-transfer-progress", "-q",
                          "help:evaluate", "-Dexpression=" + expression, "-DforceStdout"], cwd=root)
    result = ANSI_PATTERN.sub("", result).strip()
    require(bool(result) and "\n" not in result and "\r" not in result
            and "null object" not in result, "Maven did not resolve " + expression)
    return result


def descriptor_scalar(text: str, key: str) -> str:
    # Deliberately accept only simple top-level scalars, not general YAML syntax.
    rows = re.findall(r"^" + re.escape(key) + r":[ \t]*(.*)$", text.replace("\r\n", "\n"), re.MULTILINE)
    require(len(rows) == 1, "JAR plugin.yml must contain one top-level " + key)
    match = re.fullmatch(r"([\"']?)([A-Za-z0-9][A-Za-z0-9_.+-]*)\1(?:[ \t]+#.*)?[ \t]*", rows[0])
    require(match is not None, "Unsupported or unsafe plugin.yml " + key)
    return match.group(2)


def read_jar_identity(jar: Path, group_id: str, artifact_id: str) -> tuple[str, str]:
    with zipfile.ZipFile(jar) as archive:
        descriptor_path = "META-INF/maven/" + group_id + "/" + artifact_id + "/pom.properties"
        for entry in ("plugin.yml", descriptor_path):
            require(archive.namelist().count(entry) == 1, "JAR has missing or duplicate " + entry)
            require(archive.getinfo(entry).file_size <= 65536, "JAR metadata exceeds safe size")
        descriptor = archive.read("plugin.yml").decode("utf-8-sig")
        properties = {}
        for line in archive.read(descriptor_path).decode("utf-8").splitlines():
            if line.strip() and not line.lstrip().startswith(("#", "!")):
                key, separator, value = line.partition("=")
                require(bool(separator) and key.strip() not in properties, "Unsupported Maven properties")
                properties[key.strip()] = value.strip()
        require(properties.get("groupId") == group_id and properties.get("artifactId") == artifact_id,
                "Actual JAR Maven coordinates do not match evaluated project")
        version = safe_version(properties.get("version", ""))
        require(descriptor_scalar(descriptor, "version") == version,
                "Filtered plugin descriptor version does not match actual Maven JAR version")
        return safe_name(descriptor_scalar(descriptor, "name")), version


def release_names(plugin_name: str, version: str, commit: str) -> tuple[str, str, list[str]]:
    title = safe_name(plugin_name) + "-" + safe_version(version) + "-" + commit[:7]
    tag = "v" + version + "-" + commit[:7]
    return title, tag, [title + ".jar", title + "-sources.jar"]


def render_checksums(digests: dict[str, dict]) -> str:
    return "".join(digests[name]["sha256"] + "  " + name + "\n" for name in sorted(digests))


def render_notes(metadata: dict, binary_digests: dict[str, dict]) -> str:
    return (
        "# " + metadata["title"] + "\n\n"
        "- Plugin: `" + metadata["plugin_name"] + "`\n"
        "- Maven version (verified inside the JAR): `" + metadata["version"] + "`\n"
        "- Commit: `" + metadata["commit"] + "`\n"
        "- Short SHA: `" + metadata["short_sha"] + "`\n"
        "- Ref: `" + metadata["ref"] + "`\n"
        "- Event: `" + metadata["event"] + "`\n"
        "- Workflow run: " + metadata["run_url"] + "\n"
        "- Build: Temurin JDK 25; Java 21 bytecode\n"
        "- Verification: Maven clean verify; verification/verify_build.py; Python unit tests\n\n"
        "## SHA-256\n\n```text\n" + render_checksums(binary_digests) + "```\n\n"
        "Public Assets contain only the plugin JAR, `qodana.sarif.json` and the CE snapshot. "
        "Source JAR, `SHA256SUMS`, rendered reports and preparation metadata remain in the Actions artifact. "
        "Assets are never replaced automatically.\n\n"
        "## CE resource snapshot\n\n"
        "- Source: https://github.com/" + CE_REPOSITORY + "/releases/tag/" + CE_TAG + "\n"
        "- Pinned release ID: `" + str(metadata["ce_release"]["release_id"]) + "`\n\n"
        + metadata["qodana_notes"]
    )


def file_record(path: Path) -> dict:
    return {"sha256": sha256(path), "size": path.stat().st_size}


CE_REPOSITORY = "Yamada0001/MineVegasCasinoPlugin"
CE_TAG = "ce-latest"
MAX_CE_ASSETS = 16
MAX_CE_BYTES = 64 * 1024 * 1024


def ce_inventory(github: GitHub) -> dict:
    """Resolve the explicitly requested moving tag, never the stable Latest alias."""
    source = github.api("repos/" + CE_REPOSITORY + "/releases/tags/" + CE_TAG)
    require(isinstance(source, dict) and type(source.get("id")) is int and source["id"] > 0
            and source.get("tag_name") == CE_TAG and source.get("draft") is False,
            "The requested ce-latest release is missing or invalid")
    rows = remote_assets(github, {"repository": CE_REPOSITORY}, source["id"])
    require(0 < len(rows) <= MAX_CE_ASSETS, "ce-latest must have a bounded nonempty asset inventory")
    assets = []
    names, identities = set(), set()
    for row in rows:
        require(isinstance(row, dict), "Invalid CE asset inventory entry")
        name = safe_name(row.get("name"))
        require(name.casefold() not in names and type(row.get("id")) is int
                and row["id"] > 0 and row["id"] not in identities, "Duplicate or invalid CE asset identity")
        require(row.get("state") == "uploaded" and type(row.get("size")) is int
                and 0 < row["size"] <= MAX_CE_BYTES, "CE asset is incomplete or oversized")
        digest = row.get("digest")
        require(isinstance(digest, str) and re.fullmatch(r"sha256:[0-9a-f]{64}", digest) is not None,
                "CE asset requires a GitHub SHA-256 digest")
        names.add(name.casefold())
        identities.add(row["id"])
        assets.append({"id": row["id"], "name": name, "size": row["size"], "sha256": digest[7:]})
    require(sum(asset["size"] for asset in assets) <= 2 * MAX_CE_BYTES, "CE assets exceed the transfer budget")
    return {"release_id": source["id"], "assets": sorted(assets, key=lambda asset: asset["name"])}


def fetch_ce_assets(github: GitHub, output: Path, reserved: set[str]) -> dict:
    """Snapshot exact upstream bytes and fail closed if the moving release changes."""
    inventory = ce_inventory(github)
    reserved = {name.casefold() for name in reserved}
    for asset in inventory["assets"]:
        require(asset["name"].casefold() not in reserved, "CE asset collides with a local release file")
        payload = github.asset_bytes(CE_REPOSITORY, asset["id"])
        require(len(payload) == asset["size"] and hashlib.sha256(payload).hexdigest() == asset["sha256"],
                "CE asset download checksum or size mismatch: " + asset["name"])
        (output / asset["name"]).write_bytes(payload)
    require(ce_inventory(github) == inventory, "ce-latest changed during preparation; rerun with a fresh snapshot")
    return inventory


def ce_asset_names(metadata: dict, reserved: set[str]) -> set[str]:
    source = metadata.get("ce_release")
    require(isinstance(source, dict) and set(source) == {"release_id", "assets"}
            and type(source["release_id"]) is int and source["release_id"] > 0
            and isinstance(source["assets"], list) and 0 < len(source["assets"]) <= MAX_CE_ASSETS,
            "Invalid CE source manifest")
    names, identities = set(), set()
    folded = {name.casefold() for name in reserved}
    total = 0
    for asset in source["assets"]:
        require(isinstance(asset, dict) and set(asset) == {"id", "name", "size", "sha256"},
                "Invalid CE asset manifest")
        name = safe_name(asset["name"])
        require(name.casefold() not in folded and type(asset["id"]) is int and asset["id"] > 0
                and asset["id"] not in identities, "Duplicate or colliding CE manifest asset")
        require(type(asset["size"]) is int and 0 < asset["size"] <= MAX_CE_BYTES
                and isinstance(asset["sha256"], str)
                and re.fullmatch(r"[0-9a-f]{64}", asset["sha256"]) is not None, "Invalid CE checksum record")
        folded.add(name.casefold())
        names.add(name)
        identities.add(asset["id"])
        total += asset["size"]
    require(total <= 2 * MAX_CE_BYTES, "CE manifest exceeds the transfer budget")
    return names


def published_assets(metadata: dict) -> dict:
    """Only the plugin, original SARIF and pinned CE assets are public attachments."""
    names = {metadata["title"] + ".jar", qodana_report.SARIF_NAME}
    names.update(asset["name"] for asset in metadata["ce_release"]["assets"])
    return {name: metadata["assets"][name] for name in sorted(names)}


def prepare(root: Path, output: Path, environment: dict[str, str] | None = None,
            github: GitHub | None = None) -> dict:
    root = root.resolve(strict=True)
    output = output if output.is_absolute() else root / output
    output = output.resolve()
    require(output.is_relative_to(root) and output != root, "Asset output must stay inside the project")
    require(not output.exists(), "Asset output already exists; refusing to overwrite it")
    metadata = {"schema": 2, **context_from_env(environment)}
    environment = os.environ if environment is None else environment
    report_path = environment.get("RELEASE_QODANA_SARIF")
    require(bool(report_path), "A fresh Qodana report is required; RELEASE_QODANA_SARIF is missing")
    scan_summary = qodana_report.analyze(Path(report_path), metadata["commit"])
    metadata["qodana_notes"] = qodana_report.release_excerpt(scan_summary)
    group_id = maven_value(root, "project.groupId")
    artifact_id = maven_value(root, "project.artifactId")
    for value in (group_id, artifact_id):
        require(COORDINATE_PATTERN.fullmatch(value) is not None, "Unsafe Maven coordinate")
    expected_version = safe_version(maven_value(root, "project.version"))
    final_name = maven_value(root, "project.build.finalName")
    require(len(final_name) <= 180 and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.+-]*", final_name)
            is not None and ".." not in final_name, "Unsafe Maven finalName")
    build_dir = Path(maven_value(root, "project.build.directory"))
    if not build_dir.is_absolute():
        build_dir = root / build_dir
    build_dir = build_dir.resolve()
    require(build_dir.is_relative_to(root), "Maven build directory must stay inside the project")
    jar = build_dir / (final_name + ".jar")
    sources = build_dir / (final_name + "-sources.jar")
    for path in (jar, sources):
        require(path.is_file() and not path.is_symlink(), "Missing regular Maven artifact: " + path.name)
        require(zipfile.is_zipfile(path), "Artifact is not a valid JAR: " + path.name)
    plugin_name, version = read_jar_identity(jar, group_id, artifact_id)
    require(version == expected_version, "Actual JAR version does not match Maven project.version")
    with zipfile.ZipFile(sources) as archive:
        require(any(name.endswith(".java") for name in archive.namelist()), "Sources JAR has no Java sources")
    title, tag, binary_names = release_names(plugin_name, version, metadata["commit"])
    metadata.update(plugin_name=plugin_name, version=version, group_id=group_id,
                    artifact_id=artifact_id, title=title, tag=tag)
    output.mkdir()  # Refuse any existing directory, including another preparation's output.
    try:
        for source, name in zip((jar, sources), binary_names):
            shutil.copyfile(source, output / name)
        qodana_report.write_assets(Path(report_path), output, metadata["commit"])
        binary_assets = {name: file_record(output / name) for name in binary_names}
        assets = {**binary_assets, **{name: file_record(output / name) for name in qodana_report.ASSETS}}
        metadata["ce_release"] = fetch_ce_assets(GitHub() if github is None else github, output,
                                                set(assets) | {NOTES_NAME, SUMS_NAME, MANIFEST_NAME})
        for asset in metadata["ce_release"]["assets"]:
            assets[asset["name"]] = file_record(output / asset["name"])
        metadata["assets"] = assets
        (output / NOTES_NAME).write_text(render_notes(metadata, published_assets(metadata)), encoding="utf-8", newline="\n")
        assets[NOTES_NAME] = file_record(output / NOTES_NAME)
        (output / SUMS_NAME).write_text(render_checksums(assets), encoding="utf-8", newline="\n")
        assets[SUMS_NAME] = file_record(output / SUMS_NAME)
        metadata["assets"] = assets
        (output / MANIFEST_NAME).write_text(json.dumps(metadata, indent=2, sort_keys=True) + "\n",
                                             encoding="utf-8", newline="\n")
    except BaseException:
        shutil.rmtree(output)
        raise
    return metadata


def unique_json(pairs: list[tuple[str, object]]) -> dict:
    result = {}
    for key, value in pairs:
        require(key not in result, "Duplicate JSON key: " + key)
        result[key] = value
    return result


def load_assets(directory: Path, context: dict) -> dict:
    manifest_path = directory / MANIFEST_NAME
    require(manifest_path.is_file() and not manifest_path.is_symlink(), "Missing regular release manifest")
    require(manifest_path.stat().st_size <= 65536, "Release manifest is too large")
    metadata = json.loads(manifest_path.read_text(encoding="utf-8"), object_pairs_hook=unique_json)
    expected_fields = {"schema", "plugin_name", "version", "group_id", "artifact_id", "title", "tag", "assets", "qodana_notes", "ce_release"} | set(context)
    require(isinstance(metadata, dict) and set(metadata) == expected_fields and metadata.get("schema") == 2,
            "Unsupported release manifest schema")
    for key, value in context.items():
        require(metadata.get(key) == value, "Artifact CI context mismatch: " + key)
    title, tag, binary_names = release_names(metadata["plugin_name"], metadata["version"], context["commit"])
    require(metadata["title"] == title and metadata["tag"] == tag, "Inconsistent release title or tag")
    for key in ("group_id", "artifact_id"):
        require(isinstance(metadata[key], str) and COORDINATE_PATTERN.fullmatch(metadata[key]) is not None,
                "Unsafe Maven coordinate in manifest")
    expected_names = set(binary_names) | {NOTES_NAME, SUMS_NAME, MANIFEST_NAME} | qodana_report.ASSETS
    ce_names = ce_asset_names(metadata, expected_names)
    expected_names = (expected_names - {MANIFEST_NAME}) | ce_names
    assets = metadata["assets"]
    require(isinstance(assets, dict) and set(assets) == expected_names, "Unexpected manifest asset list")
    require({p.name for p in directory.iterdir()} == expected_names | {MANIFEST_NAME},
            "Asset directory contains missing or unexpected files")
    for name, record in assets.items():
        path = directory / name
        require(path.is_file() and not path.is_symlink(), "Asset is not a regular file: " + name)
        require(isinstance(record, dict) and set(record) == {"sha256", "size"}
                and type(record["size"]) is int and record["size"] >= 0
                and isinstance(record["sha256"], str)
                and re.fullmatch(r"[0-9a-f]{64}", record["sha256"]) is not None,
                "Invalid asset checksum record")
        require(file_record(path) == record, "Local artifact checksum mismatch: " + name)
    for asset in metadata["ce_release"]["assets"]:
        require(assets[asset["name"]] == {key: asset[key] for key in ("size", "sha256")},
                "CE source and local asset records disagree")
    scan_summary = qodana_report.verify_assets(directory, context["commit"])
    require(metadata["qodana_notes"] == qodana_report.release_excerpt(scan_summary), "Qodana release text mismatch")
    plugin_name, version = read_jar_identity(directory / binary_names[0], metadata["group_id"], metadata["artifact_id"])
    require((plugin_name, version) == (metadata["plugin_name"], metadata["version"]), "JAR identity mismatch")
    require((directory / NOTES_NAME).read_text(encoding="utf-8") ==
            render_notes(metadata, published_assets(metadata)), "Release notes mismatch")
    require((directory / SUMS_NAME).read_text(encoding="utf-8") ==
            render_checksums({name: assets[name] for name in assets if name != SUMS_NAME}),
            "SHA256SUMS does not match the artifact manifest")
    return metadata


class GitHub:
    """All GitHub I/O uses gh; no shell interpolation or raw HTTP client."""

    def _run(self, arguments: list[str], *, allow_missing: bool = False, binary: bool = False):
        try:
            result = subprocess.run(["gh", *arguments], capture_output=True, check=False,
                                    text=not binary, timeout=180)
        except (OSError, subprocess.TimeoutExpired) as exc:
            raise ReleaseError("GitHub CLI failed: " + str(exc)) from exc
        error = result.stderr.decode("utf-8", errors="replace") if binary else result.stderr
        if allow_missing and result.returncode != 0 and "(HTTP 404)" in error:
            return None
        require(result.returncode == 0, "GitHub CLI failed: " + error[-1500:])
        return result.stdout

    def api(self, endpoint: str, *, method: str = "GET", fields: dict | None = None,
            allow_missing: bool = False):
        arguments = ["api", "--hostname", "github.com", "--method", method, endpoint]
        for key, value in (fields or {}).items():
            if type(value) is bool:
                arguments.extend(["--field", key + "=" + str(value).lower()])
            else:
                arguments.extend(["--raw-field", key + "=" + value])
        result = self._run(arguments, allow_missing=allow_missing)
        return None if result is None else json.loads(result, object_pairs_hook=unique_json)

    def upload_asset(self, repository: str, release_id: int, path: Path) -> None:
        endpoint = ("https://uploads.github.com/repos/" + safe_repository(repository)
                    + "/releases/" + str(release_id) + "/assets?" + urlencode({"name": path.name}))
        self._run(["api", "--hostname", "github.com", "--method", "POST", endpoint,
                   "--header", "Content-Type: application/octet-stream", "--input", str(path)])

    def asset_bytes(self, repository: str, asset_id: int) -> bytes:
        return self._run(["api", "--hostname", "github.com", "repos/" + repository + "/releases/assets/" + str(asset_id),
                          "--header", "Accept: application/octet-stream"], binary=True)


def is_current_main(github: GitHub, metadata: dict) -> bool:
    repository = "repos/" + metadata["repository"]
    project = github.api(repository)
    require(isinstance(project, dict) and project.get("default_branch") == "main",
            "Only a repository whose default branch is main can publish")
    head = github.api(repository + "/git/ref/heads/main")
    require(isinstance(head, dict) and isinstance(head.get("object"), dict)
            and head["object"].get("type") == "commit", "Cannot resolve remote main head")
    return head["object"].get("sha") == metadata["commit"]


def check_tag(github: GitHub, metadata: dict) -> bool:
    repository = "repos/" + metadata["repository"]
    reference = github.api(repository + "/git/ref/tags/" + metadata["tag"], allow_missing=True)
    if reference is None:
        return False
    target = reference.get("object", {})
    seen = set()
    for _ in range(8):
        object_sha = target.get("sha", "")
        require(isinstance(object_sha, str) and SHA_PATTERN.fullmatch(object_sha) is not None,
                "Tag has an invalid target SHA")
        if target.get("type") == "commit":
            require(object_sha == metadata["commit"], "Existing tag points at a different commit; refusing to move it")
            return True
        require(target.get("type") == "tag" and object_sha not in seen, "Cannot resolve tag to a commit")
        seen.add(object_sha)
        target = github.api(repository + "/git/tags/" + object_sha).get("object", {})
    raise ReleaseError("Annotated tag chain is too deep")


def validate_release(release: dict, metadata: dict) -> None:
    require(isinstance(release, dict) and type(release.get("id")) is int and release["id"] > 0,
            "Invalid GitHub release identity")
    require(release.get("tag_name") == metadata["tag"] and release.get("name") == metadata["title"],
            "Existing release title or tag differs; refusing to replace it")
    require(type(release.get("draft")) is bool and release.get("prerelease") is False,
            "Existing release must not be a prerelease")
    body = release.get("body")
    require(isinstance(body, str) and body.replace("\r\n", "\n").rstrip("\n") == metadata["notes"].rstrip("\n"),
            "Existing release notes differ; refusing to replace them")


def remote_assets(github: GitHub, metadata: dict, release_id: int) -> list[dict]:
    assets = []
    for page in range(1, 11):
        batch = github.api("repos/" + metadata["repository"] + "/releases/" + str(release_id)
                           + "/assets?per_page=100&page=" + str(page))
        require(isinstance(batch, list), "Invalid GitHub asset inventory")
        assets.extend(batch)
        if len(batch) < 100:
            return assets
    raise ReleaseError("Remote asset inventory exceeds the safety budget")


def verify_remote_assets(github: GitHub, metadata: dict, release: dict) -> set[str]:
    seen = set()
    expected = published_assets(metadata)
    for asset in remote_assets(github, metadata, release["id"]):
        name = asset.get("name")
        require(name in expected and name not in seen, "Release has an unexpected or duplicate asset")
        require(asset.get("state") == "uploaded" and asset.get("size") == expected[name]["size"]
                and type(asset.get("id")) is int and asset["id"] > 0,
                "Remote asset is incomplete or has a different size: " + name)
        digest = asset.get("digest")
        if digest is None:
            digest = "sha256:" + hashlib.sha256(github.asset_bytes(metadata["repository"], asset["id"])).hexdigest()
        require(digest == "sha256:" + expected[name]["sha256"],
                "Remote asset checksum mismatch; never overwrite: " + name)
        seen.add(name)
    if not release["draft"]:
        require(seen == set(expected), "Published release is missing immutable assets; manual review required")
    return set(expected) - seen


def ensure_latest(github: GitHub, metadata: dict, release: dict) -> None:
    require(release["draft"] is False and release["prerelease"] is False,
            "Release is not public and stable after publication")
    latest = github.api("repos/" + metadata["repository"] + "/releases/latest")
    require(isinstance(latest, dict) and latest.get("id") == release["id"],
            "Existing release is not Latest; refusing an implicit metadata replacement")


def find_release(github: GitHub, repository: str, tag: str) -> dict | None:
    """The tag endpoint may omit drafts. List visible releases to recover one safely."""
    release = github.api(repository + "/releases/tags/" + tag, allow_missing=True)
    if release is not None:
        return release
    matches = []
    for page in range(1, 101):
        batch = github.api(repository + "/releases?per_page=100&page=" + str(page))
        require(isinstance(batch, list) and len(batch) <= 100, "Invalid GitHub release inventory")
        for candidate in batch:
            require(isinstance(candidate, dict), "Invalid GitHub release inventory entry")
            if candidate.get("tag_name") == tag:
                matches.append(candidate)
        if len(batch) < 100:
            require(len(matches) <= 1, "Multiple releases use this tag; manual review required")
            return matches[0] if matches else None
    raise ReleaseError("Release inventory exceeds the safe search limit; manual review required")


def publish(directory: Path, environment: dict[str, str] | None = None,
            github: GitHub | None = None) -> bool:
    environment = os.environ if environment is None else environment
    context = context_from_env(environment)
    require(context["event"] in {"push", "workflow_dispatch"} and context["ref"] == "refs/heads/main",
            "Publishing is restricted to push/workflow_dispatch on main; PRs are build-only")
    require(bool(environment.get("GH_TOKEN")), "GH_TOKEN is required only for the release job")
    metadata = load_assets(directory, context)
    metadata["notes"] = (directory / NOTES_NAME).read_text(encoding="utf-8")
    github = GitHub() if github is None else github
    if not is_current_main(github, metadata):
        print("Skip publication: this build is no longer the main head.")
        return False
    repository = "repos/" + metadata["repository"]
    tag_exists = check_tag(github, metadata)
    release = find_release(github, repository, metadata["tag"])
    if release is not None:
        require(tag_exists, "Existing release has no matching tag; manual review required")
        validate_release(release, metadata)
        missing = verify_remote_assets(github, metadata, release)
        if not release["draft"]:
            ensure_latest(github, metadata, release)
            print("Existing release and every asset verified; no mutation performed.")
            return True
    else:
        if not is_current_main(github, metadata):
            print("Skip publication: main advanced before release creation.")
            return False
        if not tag_exists:
            github.api(repository + "/git/refs", method="POST",
                       fields={"ref": "refs/tags/" + metadata["tag"], "sha": metadata["commit"]})
            require(check_tag(github, metadata), "New tag was not observed after creation")
        # Use the creation response's exact ID: a newly created draft may not yet
        # be visible through tag or list queries (observed on GitHub Actions).
        release = github.api(repository + "/releases", method="POST", fields={
            "tag_name": metadata["tag"], "target_commitish": metadata["commit"],
            "name": metadata["title"], "body": metadata["notes"], "draft": True, "prerelease": False,
        })
        validate_release(release, metadata)
        require(release["draft"], "New release unexpectedly became public before assets were verified")
        missing = verify_remote_assets(github, metadata, release)
    release_endpoint = repository + "/releases/" + str(release["id"])
    # A draft is recoverable only when all metadata and every existing byte match.
    for name in sorted(missing):
        if not is_current_main(github, metadata):
            print("Leave draft untouched: main advanced before the next asset upload.")
            return False
        github.upload_asset(metadata["repository"], release["id"], directory / name)
    release = github.api(release_endpoint)
    validate_release(release, metadata)
    require(not verify_remote_assets(github, metadata, release), "Draft is missing assets after upload")
    require(check_tag(github, metadata), "Release tag disappeared before publication")
    # GitHub provides no atomic compare-and-swap between a branch head and Latest.
    # Check immediately before the final mutation, in addition to job concurrency.
    if not is_current_main(github, metadata):
        print("Leave verified draft unpublished: main advanced before the Latest update.")
        return False
    release = github.api(release_endpoint, method="PATCH", fields={
        "draft": False, "prerelease": False, "make_latest": "true",
    })
    validate_release(release, metadata)
    require(not verify_remote_assets(github, metadata, release), "Published asset verification failed")
    ensure_latest(github, metadata, release)
    print("Published stable Latest release: " + metadata["title"])
    return True


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    preparing = commands.add_parser("prepare", help="Package already-built, already-verified Maven JARs")
    preparing.add_argument("--root", type=Path, default=Path("."))
    preparing.add_argument("--output", type=Path, default=Path("release-assets"))
    publishing = commands.add_parser("publish", help="Publish verified assets using the GitHub CLI")
    publishing.add_argument("--assets", type=Path, default=Path("release-assets"))
    arguments = parser.parse_args(argv)
    try:
        if arguments.command == "prepare":
            metadata = prepare(arguments.root, arguments.output)
            print("Prepared " + metadata["title"] + " with checksums and release notes.")
        else:
            publish(arguments.assets)
        return 0
    except (ReleaseError, OSError, ValueError, zipfile.BadZipFile, KeyError, TypeError) as exc:
        print("Release stopped safely: " + str(exc), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
