"""Offline release safety tests; no credentials, network, Maven build, or Git mutation."""

from __future__ import annotations

import contextlib
import copy
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock
import zipfile


ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location("casino_release", ROOT / ".github/scripts/release.py")
release = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(release)
COMMIT = "a" * 40
OTHER_COMMIT = "b" * 40
VERSION = "1.2.3-rc.1+build.7"


def ci_environment(**changes):
    values = {
        "RELEASE_SHA": COMMIT,
        "RELEASE_REPOSITORY": "example/project",
        "RELEASE_REF": "refs/heads/main",
        "RELEASE_EVENT": "push",
        "RELEASE_RUN_ID": "123456",
        "GH_TOKEN": "offline-test-token",
    }
    values.update(changes)
    return values


class FakeGitHub:
    """A strict in-memory API model, not evidence of a live GitHub publication."""

    def __init__(self, metadata, directory):
        self.metadata = metadata
        self.directory = directory
        self.tag_target = None
        self.annotated_targets = {}
        self.release = None
        self.assets = []
        self.mutations = []
        self.requests = []
        self.head = COMMIT
        self.default_branch = "main"
        self.head_checks = 0
        self.stale_at_head_check = None
        self.latest_id = None
        self.downloads = []
        self.download_overrides = {}

    def seed_release(self, *, draft=False, names=None):
        self.tag_target = {"type": "commit", "sha": COMMIT}
        self.release = {
            "id": 17,
            "tag_name": self.metadata["tag"],
            "name": self.metadata["title"],
            "draft": draft,
            "prerelease": False,
            "target_commitish": COMMIT,
            "body": (self.directory / release.NOTES_NAME).read_text(encoding="utf-8"),
        }
        if names is None:
            names = release.published_assets(self.metadata)
        self.assets = [self.record(name, i + 1) for i, name in enumerate(names)]
        if not draft:
            self.latest_id = 17

    def record(self, name, asset_id):
        record = self.metadata["assets"][name]
        return {"id": asset_id, "name": name, "state": "uploaded", "size": record["size"],
                "digest": "sha256:" + record["sha256"]}

    def api(self, endpoint, *, method="GET", fields=None, allow_missing=False):
        self.requests.append((method, endpoint))
        base = "repos/" + self.metadata["repository"]
        if method == "POST" and endpoint == base + "/git/refs":
            if self.tag_target is not None:
                raise AssertionError("Never replace an existing ref")
            if fields != {"ref": "refs/tags/" + self.metadata["tag"], "sha": COMMIT}:
                raise AssertionError("Unexpected tag creation")
            self.mutations.append(("tag", copy.deepcopy(fields)))
            self.tag_target = {"type": "commit", "sha": fields["sha"]}
            return {"object": copy.deepcopy(self.tag_target)}
        if method == "POST" and endpoint == base + "/releases":
            expected = {"tag_name": self.metadata["tag"], "target_commitish": COMMIT,
                        "name": self.metadata["title"],
                        "body": (self.directory / release.NOTES_NAME).read_text(encoding="utf-8"),
                        "draft": True, "prerelease": False}
            if fields != expected or self.release is not None or self.tag_target is None:
                raise AssertionError("Creation must be a new draft using a verified existing tag")
            self.mutations.append(("release", "create", self.metadata["tag"]))
            self.seed_release(draft=True, names=[])
            return copy.deepcopy(self.release)
        if method == "PATCH" and endpoint == base + "/releases/17":
            if fields != {"draft": False, "prerelease": False, "make_latest": "true"} or self.release is None:
                raise AssertionError("Publication must use the fixed release ID and explicit stable Latest fields")
            self.mutations.append(("release", "edit", 17))
            self.release["draft"] = False
            self.release["prerelease"] = False
            self.latest_id = 17
            return copy.deepcopy(self.release)
        if method != "GET":
            raise AssertionError("Unexpected API mutation: " + endpoint)
        if endpoint == base:
            return {"default_branch": self.default_branch}
        if endpoint == base + "/git/ref/heads/main":
            self.head_checks += 1
            sha = OTHER_COMMIT if self.stale_at_head_check is not None and self.head_checks >= self.stale_at_head_check else self.head
            return {"object": {"type": "commit", "sha": sha}}
        if endpoint == base + "/git/ref/tags/" + self.metadata["tag"]:
            if self.tag_target is None:
                if not allow_missing:
                    raise AssertionError("Missing tag must be explicitly handled")
                return None
            return {"object": copy.deepcopy(self.tag_target)}
        if endpoint.startswith(base + "/git/tags/"):
            return {"object": copy.deepcopy(self.annotated_targets[endpoint.rsplit("/", 1)[-1]])}
        if endpoint == base + "/releases/tags/" + self.metadata["tag"]:
            if self.release is None or self.release["draft"]:
                if not allow_missing:
                    raise AssertionError("The tag endpoint does not expose drafts")
                return None
            return copy.deepcopy(self.release)
        if endpoint.startswith(base + "/releases?per_page=100&page="):
            page = int(endpoint.rsplit("=", 1)[-1])
            return [copy.deepcopy(self.release)] if self.release is not None and page == 1 else []
        if endpoint == base + "/releases/17":
            if self.release is None:
                raise AssertionError("Release does not exist")
            return copy.deepcopy(self.release)
        if endpoint.startswith(base + "/releases/17/assets?per_page=100&page="):
            page = int(endpoint.rsplit("=", 1)[-1])
            return copy.deepcopy(self.assets[(page - 1) * 100:page * 100])
        if endpoint == base + "/releases/latest":
            return {"id": self.latest_id}
        raise AssertionError("Unexpected API read: " + endpoint)

    def upload_asset(self, repository, release_id, path):
        if repository != self.metadata["repository"] or release_id != 17:
            raise AssertionError("Uploads must use the fixed repository and release ID")
        name = Path(path).name
        if any(asset["name"] == name for asset in self.assets):
            raise AssertionError("Never replace a remote asset")
        self.mutations.append(("release", "upload", release_id, str(path)))
        self.assets.append(self.record(name, len(self.assets) + 1))

    def asset_bytes(self, repository, asset_id):
        self.downloads.append(asset_id)
        if asset_id in self.download_overrides:
            return self.download_overrides[asset_id]
        asset = next(asset for asset in self.assets if asset["id"] == asset_id)
        return (self.directory / asset["name"]).read_bytes()


class ReleaseFixture(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="casino-release-tests-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.target = self.root / "target"
        self.target.mkdir()
        self.final_name = "maven-custom-final-name"
        self.jar = self.target / (self.final_name + ".jar")
        self.sources = self.target / (self.final_name + "-sources.jar")
        self.write_jar()
        with zipfile.ZipFile(self.sources, "w") as archive:
            archive.writestr("example/Main.java", "package example; public class Main {}")
        self.values = {
            "project.groupId": "example.group",
            "project.artifactId": "actual-artifact",
            "project.version": VERSION,
            "project.build.finalName": self.final_name,
            "project.build.directory": str(self.target),
        }
        report = self.root / "fresh-test-qodana.sarif.json"
        report.write_text(json.dumps({"version": "2.1.0", "runs": [{"tool": {"driver": {"name": "Qodana", "version": "fixture"}}, "invocations": [{"executionSuccessful": True}], "versionControlProvenance": [{"revisionId": COMMIT}], "results": []}]}), encoding="utf-8")
        self.environment = ci_environment(RELEASE_QODANA_SARIF=str(report))
        self.directory = self.root / "release-assets"
        self.ce_payload = b"offline CE resource fixture"
        self.ce_asset = {"id": 91, "name": "MineVegasCasino-CE-2.zip", "state": "uploaded",
                         "size": len(self.ce_payload), "digest": "sha256:" + hashlib.sha256(self.ce_payload).hexdigest()}
        self.ce_source = {"id": 23, "tag_name": release.CE_TAG, "draft": False, "prerelease": True}
        self.ce_github = mock.Mock()
        self.ce_github.api.side_effect = self.ce_api
        self.ce_github.asset_bytes.return_value = self.ce_payload
        self.metadata = self.prepare()

    def ce_api(self, endpoint):
        base = "repos/" + release.CE_REPOSITORY
        if endpoint == base + "/releases/tags/" + release.CE_TAG:
            return copy.deepcopy(self.ce_source)
        if endpoint == base + "/releases/23/assets?per_page=100&page=1":
            return [copy.deepcopy(self.ce_asset)]
        raise AssertionError("Unexpected CE API read: " + endpoint)

    def write_jar(self, *, version=VERSION, plugin_name="ActualPlugin", descriptor_version=None, crlf=False):
        with zipfile.ZipFile(self.jar, "w") as archive:
            separator = "\r\n" if crlf else "\n"
            archive.writestr("plugin.yml", separator.join([
                "name: '" + plugin_name + "'", "version: \"" + (descriptor_version or version) + "\"", "main: example.Main", "",
            ]))
            archive.writestr("META-INF/maven/example.group/actual-artifact/pom.properties",
                             "groupId=example.group\nartifactId=actual-artifact\nversion=" + version + "\n")
            archive.writestr("example/Main.class", b"\xca\xfe\xba\xbe\x00\x00\x00\x41")

    def prepare(self, *, output=Path("release-assets"), environment=None):
        with mock.patch.object(release, "maven_value", side_effect=lambda root, key: self.values[key]):
            return release.prepare(self.root, output, environment or self.environment, self.ce_github)

    def publish(self, github, environment=None):
        with contextlib.redirect_stdout(io.StringIO()):
            return release.publish(self.directory, environment or self.environment, github)


class PrepareTests(ReleaseFixture):
    def test_qodana_report_is_required(self):
        environment = dict(self.environment)
        environment.pop("RELEASE_QODANA_SARIF")
        with self.assertRaises(release.ReleaseError):
            self.prepare(output=Path("no-scan-assets"), environment=environment)

    def test_stale_qodana_commit_is_rejected(self):
        report_path = Path(self.environment["RELEASE_QODANA_SARIF"])
        report_data = json.loads(report_path.read_text(encoding="utf-8"))
        report_data["runs"][0]["versionControlProvenance"][0]["revisionId"] = OTHER_COMMIT
        report_path.write_text(json.dumps(report_data), encoding="utf-8")
        with self.assertRaises(ValueError):
            self.prepare(output=Path("stale-scan-assets"))

    def test_reported_warning_is_in_release_body_and_complete_assets(self):
        report_path = Path(self.environment["RELEASE_QODANA_SARIF"])
        report_data = json.loads(report_path.read_text(encoding="utf-8"))
        report_data["runs"][0]["results"] = [{"ruleId": "TestRule", "level": "warning", "message": {"text": "visible warning"}}]
        report_path.write_text(json.dumps(report_data), encoding="utf-8")
        metadata = self.prepare(output=Path("with-scan-assets"))
        directory = self.root / "with-scan-assets"
        body = (directory / release.NOTES_NAME).read_text(encoding="utf-8")
        self.assertIn("visible warning", body)
        self.assertIn("warning: 1", body)
        self.assertTrue(release.qodana_report.ASSETS <= metadata["assets"].keys())
        self.assertEqual(metadata, release.load_assets(directory, release.context_from_env(self.environment)))

    def test_metadata_uses_actual_maven_jar_and_descriptor(self):
        metadata = self.metadata
        self.assertEqual(metadata["plugin_name"], "ActualPlugin")
        self.assertEqual(metadata["version"], VERSION)
        self.assertEqual(metadata["commit"], COMMIT)
        self.assertEqual(metadata["short_sha"], "aaaaaaa")
        self.assertEqual(metadata["title"], "ActualPlugin-" + VERSION + "-aaaaaaa")
        self.assertEqual(metadata["tag"], "v" + VERSION + "-aaaaaaa")
        self.assertEqual(metadata["run_url"], "https://github.com/example/project/actions/runs/123456")
        self.assertEqual(len(metadata["assets"]), 8)
        self.assertEqual(len(release.published_assets(metadata)), 3)
        restored = release.load_assets(self.directory, release.context_from_env(self.environment))
        self.assertEqual(restored, metadata)
        self.assertEqual((self.directory / (metadata["title"] + ".jar")).read_bytes(), self.jar.read_bytes())

    def test_prepare_only_evaluates_metadata_never_builds_or_tests(self):
        with mock.patch.object(release, "maven_value", side_effect=lambda root, key: self.values[key]) as evaluator:
            with mock.patch.object(release.subprocess, "run") as process:
                release.prepare(self.root, Path("other-assets"), self.environment, self.ce_github)
        process.assert_not_called()
        self.assertEqual({call.args[1] for call in evaluator.call_args_list}, set(self.values))

    def test_token_is_never_written_into_artifacts(self):
        for name in (release.MANIFEST_NAME, release.NOTES_NAME, release.SUMS_NAME):
            self.assertNotIn(self.environment["GH_TOKEN"], (self.directory / name).read_text(encoding="utf-8"))

    def test_checksums_and_notes_cover_artifacts(self):
        notes = (self.directory / release.NOTES_NAME).read_text(encoding="utf-8")
        for value in (COMMIT, "aaaaaaa", VERSION, "refs/heads/main", "/actions/runs/123456", "JDK 25", "Java 21"):
            self.assertIn(value, notes)
        sums = (self.directory / release.SUMS_NAME).read_text(encoding="utf-8").splitlines()
        self.assertEqual(len(sums), 7)
        for row in sums:
            digest, name = row.split("  ", 1)
            self.assertEqual(digest, hashlib.sha256((self.directory / name).read_bytes()).hexdigest())

    def test_rejects_existing_output_without_modifying_it(self):
        before = (self.directory / release.MANIFEST_NAME).read_bytes()
        with self.assertRaisesRegex(release.ReleaseError, "already exists"):
            self.prepare()
        self.assertEqual((self.directory / release.MANIFEST_NAME).read_bytes(), before)

    def test_rejects_descriptor_version_disagreement(self):
        self.write_jar(descriptor_version="9.9.9")
        with self.assertRaisesRegex(release.ReleaseError, "descriptor version"):
            self.prepare(output=Path("bad-assets"))
        self.assertFalse((self.root / "bad-assets").exists())

    def test_rejects_stale_jar_version(self):
        self.values["project.version"] = "2.0.0"
        with self.assertRaisesRegex(release.ReleaseError, "project.version"):
            self.prepare(output=Path("bad-assets"))

    def test_accepts_crlf_descriptor(self):
        self.write_jar(crlf=True)
        self.assertEqual(self.prepare(output=Path("crlf-assets"))["plugin_name"], "ActualPlugin")

    def test_requires_sources_jar(self):
        self.sources.unlink()
        with self.assertRaisesRegex(release.ReleaseError, "Missing regular Maven artifact"):
            self.prepare(output=Path("bad-assets"))

    def test_rejects_empty_sources_jar(self):
        with zipfile.ZipFile(self.sources, "w") as archive:
            archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n")
        with self.assertRaisesRegex(release.ReleaseError, "no Java sources"):
            self.prepare(output=Path("bad-assets"))

    def test_rejects_unsafe_final_name(self):
        self.values["project.build.finalName"] = "../../secret"
        with self.assertRaisesRegex(release.ReleaseError, "finalName"):
            self.prepare(output=Path("bad-assets"))

    def test_rejects_output_outside_project(self):
        with self.assertRaisesRegex(release.ReleaseError, "inside the project"):
            self.prepare(output=self.root.parent / "outside-release-assets")

    def test_rejects_tampered_file(self):
        (self.directory / release.NOTES_NAME).write_text("changed", encoding="utf-8")
        with self.assertRaisesRegex(release.ReleaseError, "checksum mismatch"):
            release.load_assets(self.directory, release.context_from_env(self.environment))

    def test_rejects_manifest_traversal_asset(self):
        metadata = copy.deepcopy(self.metadata)
        metadata["assets"]["../../secret"] = metadata["assets"].pop(release.NOTES_NAME)
        (self.directory / release.MANIFEST_NAME).write_text(json.dumps(metadata), encoding="utf-8")
        with self.assertRaisesRegex(release.ReleaseError, "Unexpected manifest asset"):
            release.load_assets(self.directory, release.context_from_env(self.environment))

    def test_rejects_extra_artifact_file(self):
        (self.directory / "unexpected.txt").write_text("not a release asset", encoding="utf-8")
        with self.assertRaisesRegex(release.ReleaseError, "unexpected files"):
            release.load_assets(self.directory, release.context_from_env(self.environment))

    def test_rejects_duplicate_json_keys(self):
        with self.assertRaisesRegex(release.ReleaseError, "Duplicate JSON key"):
            json.loads('{"schema":1,"schema":1}', object_pairs_hook=release.unique_json)


class CeAssetTests(ReleaseFixture):
    def test_snapshot_uses_exact_requested_tag_and_verified_bytes(self):
        self.assertEqual((self.directory / self.ce_asset["name"]).read_bytes(), self.ce_payload)
        self.assertEqual(self.metadata["ce_release"]["release_id"], 23)
        self.ce_github.asset_bytes.assert_called_once_with(release.CE_REPOSITORY, 91)
        endpoints = [call.args[0] for call in self.ce_github.api.call_args_list]
        self.assertTrue(all("/releases/latest" not in endpoint for endpoint in endpoints))
        self.assertEqual(endpoints.count("repos/" + release.CE_REPOSITORY + "/releases/tags/ce-latest"), 2)

    def test_public_allowlist_excludes_internal_build_material(self):
        names = set(release.published_assets(self.metadata))
        self.assertEqual(names, {self.metadata["title"] + ".jar", "qodana.sarif.json", self.ce_asset["name"]})
        for name in (release.NOTES_NAME, release.SUMS_NAME, release.MANIFEST_NAME,
                     release.qodana_report.REPORT_NAME, release.qodana_report.SUMMARY_NAME,
                     self.metadata["title"] + "-sources.jar"):
            self.assertNotIn(name, names)
            self.assertTrue((self.directory / name).is_file())

    def test_bad_download_fails_and_removes_preparation_output(self):
        self.ce_github.asset_bytes.return_value = b"tampered"
        with self.assertRaisesRegex(release.ReleaseError, "checksum or size mismatch"):
            self.prepare(output=Path("bad-ce"))
        self.assertFalse((self.root / "bad-ce").exists())

    def test_changed_upstream_snapshot_is_not_silently_used(self):
        inventory = release.ce_inventory(self.ce_github)
        changed = copy.deepcopy(inventory)
        changed["assets"][0]["id"] = 92
        with mock.patch.object(release, "ce_inventory", side_effect=[inventory, changed]):
            with self.assertRaisesRegex(release.ReleaseError, "changed during preparation"):
                self.prepare(output=Path("moving-ce"))
        self.assertFalse((self.root / "moving-ce").exists())

    def test_multiple_current_assets_are_all_included(self):
        inventory = release.ce_inventory(self.ce_github)
        extra = dict(inventory["assets"][0], id=92, name="CE-extra.zip")
        inventory["assets"].append(extra)
        with mock.patch.object(release, "ce_inventory", return_value=inventory):
            metadata = self.prepare(output=Path("multi-ce"))
        self.assertEqual(len(release.published_assets(metadata)), 4)
        self.assertEqual(release.load_assets(self.root / "multi-ce", release.context_from_env(self.environment)), metadata)

    def test_release_metadata_must_identify_public_ce_tag(self):
        for field, value in (("id", True), ("id", 0), ("draft", True), ("tag_name", "other")):
            with self.subTest(field=field):
                original = dict(self.ce_source)
                self.ce_source[field] = value
                with self.assertRaisesRegex(release.ReleaseError, "missing or invalid"):
                    release.ce_inventory(self.ce_github)
                self.ce_source = original

    def test_asset_validation_rejects_unsafe_incomplete_and_oversized_records(self):
        cases = (("name", "../escape.zip"), ("name", "--option.zip"), ("state", "starter"),
                 ("id", True), ("id", 0), ("size", True), ("size", 0),
                 ("size", release.MAX_CE_BYTES + 1), ("digest", None), ("digest", "sha256:invalid"))
        for field, value in cases:
            with self.subTest(field=field, value=value):
                original = dict(self.ce_asset)
                self.ce_asset[field] = value
                with self.assertRaises(release.ReleaseError):
                    release.ce_inventory(self.ce_github)
                self.ce_asset = original

    def test_empty_and_duplicate_asset_inventories_fail_closed(self):
        original = self.ce_api
        for rows in ([], [self.ce_asset, self.ce_asset]):
            with self.subTest(rows=len(rows)):
                self.ce_github.api.side_effect = lambda endpoint: copy.deepcopy(rows) if "/assets?" in endpoint else original(endpoint)
                with self.assertRaises(release.ReleaseError):
                    release.ce_inventory(self.ce_github)
        self.ce_github.api.side_effect = original

    def test_ce_cannot_overwrite_plugin_reports_or_internal_files(self):
        for name in (release.MANIFEST_NAME, "QODANA_REPORT.md", "qodana.sarif.json",
                     self.metadata["title"] + ".jar", "sha256sums"):
            with self.subTest(name=name):
                self.ce_asset["name"] = name
                with self.assertRaisesRegex(release.ReleaseError, "collides|safe ASCII"):
                    self.prepare(output=Path("colliding-ce"))
                self.assertFalse((self.root / "colliding-ce").exists())

    def test_manifest_source_checksum_must_match_local_asset_record(self):
        metadata = copy.deepcopy(self.metadata)
        metadata["ce_release"]["assets"][0]["sha256"] = "0" * 64
        (self.directory / release.MANIFEST_NAME).write_text(json.dumps(metadata), encoding="utf-8")
        with self.assertRaisesRegex(release.ReleaseError, "records disagree"):
            release.load_assets(self.directory, release.context_from_env(self.environment))

    def test_manifest_ce_names_cannot_escape_output_directory(self):
        metadata = copy.deepcopy(self.metadata)
        metadata["ce_release"]["assets"][0]["name"] = "../../escape"
        (self.directory / release.MANIFEST_NAME).write_text(json.dumps(metadata), encoding="utf-8")
        with self.assertRaises(release.ReleaseError):
            release.load_assets(self.directory, release.context_from_env(self.environment))


class InputSafetyTests(unittest.TestCase):
    def test_descriptor_comments_require_yaml_whitespace(self):
        self.assertEqual(release.descriptor_scalar("name: ActualPlugin # comment\r\n", "name"), "ActualPlugin")
        with self.assertRaises(release.ReleaseError):
            release.descriptor_scalar("name: ActualPlugin#not-a-comment\n", "name")

    def test_safe_versions(self):
        for value in ("1", "1.2.3", "1.1.3-reconstructed", VERSION, "1.0-SNAPSHOT", "25.1_2"):
            with self.subTest(value=value):
                self.assertEqual(release.safe_version(value), value)

    def test_unsafe_versions(self):
        for value in ("", "../1", "1/2", "1..2", "-1", "1.", "1\n2", "1;touch pwned",
                      "1$(id)", "1`id`", "1#fragment", "1 space", "1:2", "1\\2", "1" * 81):
            with self.subTest(value=value):
                with self.assertRaises(release.ReleaseError):
                    release.safe_version(value)

    def test_unsafe_plugin_names(self):
        for value in ("../evil", "-option", "Plugin$(id)", "Plugin/name", "Plugin\nname", "Plugin."):
            with self.subTest(value=value):
                with self.assertRaises(release.ReleaseError):
                    release.safe_name(value)

    def test_unsafe_context(self):
        for key, value in (("RELEASE_SHA", "aaa"), ("RELEASE_REPOSITORY", "owner/repo;whoami"),
                           ("RELEASE_REF", "refs/heads/main\nwhoami"), ("RELEASE_RUN_ID", "123$(id)"),
                           ("RELEASE_EVENT", "pull_request_target"), ("RELEASE_REPOSITORY", "../repo")):
            with self.subTest(key=key, value=value):
                with self.assertRaises(release.ReleaseError):
                    release.context_from_env(ci_environment(**{key: value}))

    @mock.patch.object(release.subprocess, "run")
    @mock.patch.object(release.shutil, "which", return_value="/usr/bin/mvn")
    def test_maven_evaluation_is_argument_vector_only(self, which, process):
        process.return_value = subprocess.CompletedProcess([], 0, "\x1b[0m1.2.3\x1b[0m", "")
        self.assertEqual(release.maven_value(ROOT, "project.version"), "1.2.3")
        arguments = process.call_args.args[0]
        self.assertEqual(arguments[-1], "-DforceStdout")
        self.assertIn("help:evaluate", arguments)
        self.assertNotIn("shell", process.call_args.kwargs)
        self.assertNotIn("verify", arguments)
        self.assertNotIn("clean", arguments)

    @mock.patch.object(release.subprocess, "run")
    def test_github_cli_uses_fixed_host_no_shell_and_raw_fields(self, process):
        process.return_value = subprocess.CompletedProcess([], 0, '{"ok":true}', "")
        github = release.GitHub()
        self.assertEqual(github.api("repos/example/project/git/refs", method="POST",
                                    fields={"ref": "refs/tags/v1-aaaaaaa", "sha": COMMIT}), {"ok": True})
        self.assertEqual(process.call_args.args[0][:4], ["gh", "api", "--hostname", "github.com"])
        self.assertIn("ref=refs/tags/v1-aaaaaaa", process.call_args.args[0])
        self.assertNotIn("shell", process.call_args.kwargs)

    def test_upload_uses_fixed_release_id_without_cli_tag_lookup(self):
        with mock.patch.object(release.subprocess, "run") as process:
            process.return_value = subprocess.CompletedProcess([], 0, "{}", "")
            release.GitHub().upload_asset("example/project", 17, Path("assets/name+tag.zip"))
        arguments = process.call_args.args[0]
        self.assertEqual(arguments[:6], ["gh", "api", "--hostname", "github.com", "--method", "POST"])
        self.assertIn("https://uploads.github.com/repos/example/project/releases/17/assets?name=name%2Btag.zip", arguments)
        self.assertIn("Content-Type: application/octet-stream", arguments)
        self.assertEqual(arguments[-2:], ["--input", str(Path("assets/name+tag.zip"))])

    def test_boolean_api_fields_are_typed_for_draft_creation(self):
        with mock.patch.object(release.subprocess, "run") as process:
            process.return_value = subprocess.CompletedProcess([], 0, '{"id":17}', "")
            release.GitHub().api("repos/example/project/releases", method="POST",
                                 fields={"draft": True, "prerelease": False, "name": "Draft"})
        arguments = process.call_args.args[0]
        self.assertEqual(arguments[arguments.index("draft=true") - 1], "--field")
        self.assertEqual(arguments[arguments.index("prerelease=false") - 1], "--field")
        self.assertEqual(arguments[arguments.index("name=Draft") - 1], "--raw-field")

    @mock.patch.object(release.subprocess, "run")
    def test_only_explicit_404_is_treated_as_missing(self, process):
        github = release.GitHub()
        process.return_value = subprocess.CompletedProcess([], 1, "", "gh: Not Found (HTTP 404)")
        self.assertIsNone(github.api("repos/example/project", allow_missing=True))
        for error in ("gh: Forbidden (HTTP 403)", "gh: Bad credentials (HTTP 401)", "network unavailable"):
            process.return_value = subprocess.CompletedProcess([], 1, "", error)
            with self.assertRaises(release.ReleaseError):
                github.api("repos/example/project", allow_missing=True)


class PublishTests(ReleaseFixture):
    def setUp(self):
        super().setUp()
        self.github = FakeGitHub(self.metadata, self.directory)

    def test_new_release_is_draft_until_all_assets_verified_then_latest(self):
        self.assertTrue(self.publish(self.github))
        self.assertFalse(self.github.release["draft"])
        self.assertFalse(self.github.release["prerelease"])
        self.assertEqual(self.github.latest_id, 17)
        uploads = [row for row in self.github.mutations if row[:2] == ("release", "upload")]
        self.assertEqual(len(uploads), 3)
        self.assertEqual({Path(row[3]).name for row in uploads}, set(release.published_assets(self.metadata)))
        self.assertEqual(self.github.mutations[-1][:3], ("release", "edit", 17))
        self.assertNotIn("--clobber", repr(self.github.mutations))

    def test_created_draft_uses_response_id_without_eventually_consistent_lookup(self):
        original = self.github.api
        def api(endpoint, **kwargs):
            if endpoint == "repos/example/project/releases/tags/" + self.metadata["tag"]:
                return None
            if "/releases?per_page=" in endpoint:
                return []
            return original(endpoint, **kwargs)
        self.github.api = api
        self.assertTrue(self.publish(self.github))
        self.assertEqual(len(self.github.assets), 3)
        self.assertFalse(self.github.release["draft"])

    def test_internal_material_is_never_accepted_as_a_public_attachment(self):
        self.github.seed_release()
        self.github.assets.append(self.github.record(release.SUMS_NAME, 99))
        with self.assertRaisesRegex(release.ReleaseError, "unexpected or duplicate"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_draft_lookup_uses_inventory_and_id_after_tag_404(self):
        self.github.seed_release(draft=True, names=[])
        self.assertTrue(self.publish(self.github))
        base = "repos/" + self.metadata["repository"]
        self.assertIn(("GET", base + "/releases?per_page=100&page=1"), self.github.requests)
        self.assertIn(("GET", base + "/releases/17"), self.github.requests)
        self.assertFalse(any(row[:2] == ("release", "create") for row in self.github.mutations))

    def test_draft_lookup_paginates(self):
        github = mock.Mock()
        draft = {"id": 23, "tag_name": self.metadata["tag"], "draft": True}
        github.api.side_effect = [None, [{"tag_name": "other-" + str(n)} for n in range(100)], [draft]]
        self.assertEqual(release.find_release(github, "repos/example/project", self.metadata["tag"]), draft)
        self.assertEqual(github.api.call_args.args[0], "repos/example/project/releases?per_page=100&page=2")

    def test_draft_lookup_rejects_ambiguous_inventory(self):
        github = mock.Mock()
        github.api.side_effect = [None, [{"tag_name": self.metadata["tag"]}, {"tag_name": self.metadata["tag"]}]]
        with self.assertRaisesRegex(release.ReleaseError, "Multiple releases"):
            release.find_release(github, "repos/example/project", self.metadata["tag"])

    def test_manual_main_dispatch_can_publish(self):
        self.environment["RELEASE_EVENT"] = "workflow_dispatch"
        metadata = self.prepare(output=Path("dispatch-assets"))
        self.directory = self.root / "dispatch-assets"
        github = FakeGitHub(metadata, self.directory)
        self.assertTrue(self.publish(github))

    def test_pull_request_or_other_branch_cannot_publish(self):
        for changes in ({"RELEASE_EVENT": "pull_request"}, {"RELEASE_REF": "refs/heads/feature"},
                        {"RELEASE_REF": "refs/tags/v1"}):
            with self.subTest(changes=changes):
                with self.assertRaisesRegex(release.ReleaseError, "build-only"):
                    self.publish(self.github, ci_environment(**changes))
        self.assertEqual(self.github.requests, [])
        self.assertEqual(self.github.mutations, [])

    def test_missing_token_blocks_before_network(self):
        with self.assertRaisesRegex(release.ReleaseError, "GH_TOKEN"):
            self.publish(self.github, ci_environment(GH_TOKEN=""))
        self.assertEqual(self.github.requests, [])

    def test_context_mismatch_blocks_before_network(self):
        with self.assertRaisesRegex(release.ReleaseError, "context mismatch"):
            self.publish(self.github, ci_environment(RELEASE_RUN_ID="987654"))
        self.assertEqual(self.github.requests, [])

    def test_old_commit_skips_without_any_mutation(self):
        self.github.head = OTHER_COMMIT
        self.assertFalse(self.publish(self.github))
        self.assertEqual(self.github.mutations, [])

    def test_non_main_default_branch_cannot_publish(self):
        self.github.default_branch = "trunk"
        with self.assertRaisesRegex(release.ReleaseError, "default branch is main"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_existing_immutable_release_is_verified_not_replaced(self):
        self.github.seed_release()
        before = copy.deepcopy(self.github.assets)
        self.assertTrue(self.publish(self.github))
        self.assertEqual(self.github.assets, before)
        self.assertEqual(self.github.mutations, [])

    def test_release_notes_allow_api_newline_normalization(self):
        self.github.seed_release()
        self.github.release["body"] = self.github.release["body"].rstrip("\n").replace("\n", "\r\n")
        self.assertTrue(self.publish(self.github))
        self.assertEqual(self.github.mutations, [])

    def test_existing_wrong_commit_tag_is_never_moved(self):
        self.github.seed_release()
        self.github.tag_target["sha"] = OTHER_COMMIT
        with self.assertRaisesRegex(release.ReleaseError, "different commit"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_annotated_tag_is_peeled_to_actual_commit(self):
        self.github.seed_release()
        self.github.tag_target = {"type": "tag", "sha": OTHER_COMMIT}
        self.github.annotated_targets[OTHER_COMMIT] = {"type": "commit", "sha": COMMIT}
        self.assertTrue(self.publish(self.github))
        self.assertEqual(self.github.mutations, [])

    def test_cyclic_annotated_tag_is_rejected(self):
        self.github.tag_target = {"type": "tag", "sha": OTHER_COMMIT}
        self.github.annotated_targets[OTHER_COMMIT] = {"type": "tag", "sha": OTHER_COMMIT}
        with self.assertRaisesRegex(release.ReleaseError, "resolve tag"):
            self.publish(self.github)

    def test_existing_tag_without_release_is_reused_without_ref_write(self):
        self.github.tag_target = {"type": "commit", "sha": COMMIT}
        self.assertTrue(self.publish(self.github))
        self.assertFalse(any(row[0] == "tag" for row in self.github.mutations))

    def test_release_without_tag_fails_closed(self):
        self.github.seed_release(draft=True)
        self.github.tag_target = None
        with self.assertRaisesRegex(release.ReleaseError, "no matching tag"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_wrong_asset_checksum_does_not_overwrite(self):
        self.github.seed_release()
        self.github.assets[0]["digest"] = "sha256:" + "0" * 64
        with self.assertRaisesRegex(release.ReleaseError, "checksum mismatch"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_wrong_asset_size_is_rejected(self):
        self.github.seed_release()
        self.github.assets[0]["size"] += 1
        with self.assertRaisesRegex(release.ReleaseError, "different size"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_missing_digest_is_verified_by_gh_download(self):
        self.github.seed_release()
        self.github.assets[0].pop("digest")
        self.assertTrue(self.publish(self.github))
        self.assertEqual(self.github.downloads, [1])
        self.assertEqual(self.github.mutations, [])

    def test_missing_digest_with_wrong_remote_bytes_is_rejected(self):
        self.github.seed_release()
        self.github.assets[0].pop("digest")
        self.github.download_overrides[1] = b"different bytes"
        with self.assertRaisesRegex(release.ReleaseError, "checksum mismatch"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_published_missing_asset_requires_manual_review(self):
        self.github.seed_release()
        self.github.assets.pop()
        with self.assertRaisesRegex(release.ReleaseError, "missing immutable assets"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_unexpected_asset_is_rejected(self):
        self.github.seed_release()
        self.github.assets[0]["name"] = "unexpected.jar"
        with self.assertRaisesRegex(release.ReleaseError, "unexpected or duplicate"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_duplicate_asset_is_rejected(self):
        self.github.seed_release()
        self.github.assets.append(copy.deepcopy(self.github.assets[0]))
        with self.assertRaisesRegex(release.ReleaseError, "unexpected or duplicate"):
            self.publish(self.github)

    def test_draft_resumes_by_uploading_only_verified_missing_assets(self):
        existing = next(iter(self.metadata["assets"]))
        self.github.seed_release(draft=True, names=[existing])
        original = copy.deepcopy(self.github.assets[0])
        self.assertTrue(self.publish(self.github))
        self.assertEqual(self.github.assets[0], original)
        uploads = [row for row in self.github.mutations if row[:2] == ("release", "upload")]
        self.assertEqual(len(uploads), 2)
        self.assertNotIn(existing, [Path(row[3]).name for row in uploads])

    def test_incomplete_draft_asset_is_not_deleted_or_replaced(self):
        self.github.seed_release(draft=True)
        self.github.assets[0]["state"] = "starter"
        with self.assertRaisesRegex(release.ReleaseError, "incomplete"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_draft_with_different_metadata_requires_manual_review(self):
        for field, value in (("name", "different title"), ("body", "different notes"), ("prerelease", True)):
            with self.subTest(field=field):
                self.github.seed_release(draft=True)
                self.github.release[field] = value
                with self.assertRaises(release.ReleaseError):
                    self.publish(self.github)
                self.assertEqual(self.github.mutations, [])

    def test_existing_non_latest_release_is_not_silently_promoted(self):
        self.github.seed_release()
        self.github.latest_id = 99
        with self.assertRaisesRegex(release.ReleaseError, "not Latest"):
            self.publish(self.github)
        self.assertEqual(self.github.mutations, [])

    def test_head_advance_before_creation_prevents_tag_and_draft(self):
        self.github.stale_at_head_check = 2
        self.assertFalse(self.publish(self.github))
        self.assertEqual(self.github.mutations, [])

    def test_head_advance_before_final_update_leaves_verified_draft(self):
        self.github.seed_release(draft=True)
        self.github.stale_at_head_check = 2
        self.assertFalse(self.publish(self.github))
        self.assertTrue(self.github.release["draft"])
        self.assertIsNone(self.github.latest_id)
        self.assertEqual(self.github.mutations, [])

    def test_head_advance_during_asset_upload_stops_before_latest(self):
        self.github.seed_release(draft=True, names=[])
        self.github.stale_at_head_check = 3
        self.assertFalse(self.publish(self.github))
        self.assertTrue(self.github.release["draft"])
        self.assertEqual(len(self.github.assets), 1)
        self.assertFalse(any(row[:2] == ("release", "edit") for row in self.github.mutations))


class WorkflowTests(unittest.TestCase):
    def test_actions_are_immutable_and_credential_persistence_is_disabled(self):
        workflow = (ROOT / ".github/workflows/build-release.yml").read_text(encoding="utf-8")
        import re
        uses = re.findall(r"uses: ([^\n]+)", workflow)
        self.assertEqual(len(uses), 7)
        for action in uses:
            self.assertRegex(action, r"^(?:actions/[a-z-]+|JetBrains/qodana-action)@[0-9a-f]{40} # v[0-9]+\.[0-9]+\.[0-9]+$")
        self.assertEqual(workflow.count("persist-credentials: false"), 2)
        self.assertNotIn("pull_request_target", workflow)
        self.assertNotRegex(workflow, r"run:.*\$\{\{")

    def test_build_and_release_have_separate_permissions_and_token_scope(self):
        workflow = (ROOT / ".github/workflows/build-release.yml").read_text(encoding="utf-8")
        build, publisher = workflow.split("\n  release:\n", 1)
        self.assertIn("permissions: {}", build)
        self.assertIn("contents: read", build)
        self.assertNotIn("contents: write", build)
        self.assertEqual(build.count("GH_TOKEN:"), 1)
        prepare_step = build.split("      - name: Prepare immutable release assets", 1)[1].split("      - name:", 1)[0]
        self.assertIn("GH_TOKEN: ${{ github.token }}", prepare_step)
        self.assertIn("contents: write", publisher)
        self.assertEqual(publisher.count("GH_TOKEN:"), 1)
        self.assertIn("cancel-in-progress: false", publisher)
        self.assertIn("github.ref == 'refs/heads/main'", publisher)
        self.assertIn("github.event.repository.default_branch == 'main'", publisher)
        self.assertIn("github.event_name == 'push'", publisher)
        self.assertIn("github.event_name == 'workflow_dispatch'", publisher)
        self.assertIn("java-version: '25'", build)
        self.assertIn("branches: ['**']", build)
        self.assertIn("timeout-minutes: 50", build)
        self.assertIn("timeout-minutes: 15", publisher)
        self.assertIn("-Dmaven.compiler.release=21 clean verify", build)
        self.assertIn("python3 verification/verify_build.py", build)


if __name__ == "__main__":
    unittest.main()
