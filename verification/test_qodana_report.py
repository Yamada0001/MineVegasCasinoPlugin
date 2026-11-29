"""Offline SARIF fixtures, not actual Qodana scans."""
import copy
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location('qodana_report_tests', Path(__file__).resolve().parents[1] / '.github/scripts/qodana_report.py')
report = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(report)
SHA = 'a' * 40


def fixture(results=None):
    return {'version': '2.1.0', 'runs': [{'tool': {'driver': {'name': 'IU', 'fullName': 'Qodana', 'version': 'test', 'rules': []}, 'extensions': [{'name': 'Java', 'rules': [{'id': 'Rule', 'defaultConfiguration': {'level': 'note'}}]}]}, 'invocations': [{'executionSuccessful': True}], 'versionControlProvenance': [{'revisionId': SHA}], 'results': [] if results is None else results}]}


class ReportTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.path = self.directory / 'scan.sarif.json'

    def analyze(self, value):
        self.path.write_text(json.dumps(value), encoding='utf-8')
        return report.analyze(self.path, SHA)

    def test_empty_successful_run_is_zero(self):
        self.assertEqual(self.analyze(fixture())['active_results'], 0)

    def test_extensions_default_level(self):
        self.assertEqual(self.analyze(fixture([{'ruleId': 'Rule', 'message': {'text': 'test'}}]))['levels']['note'], 1)

    def test_multiple_runs(self):
        value = fixture([{'ruleId': 'A', 'level': 'error', 'message': {'text': 'first'}}])
        value['runs'].append(copy.deepcopy(value['runs'][0]))
        self.assertEqual(self.analyze(value)['levels']['error'], 2)

    def test_suppressed_absent_are_not_active(self):
        rows = [{'ruleId': 'A', 'suppressions': [{'status': 'accepted'}]}, {'ruleId': 'B', 'baselineState': 'absent'}, {'ruleId': 'C', 'suppressions': [{'status': 'rejected'}]}]
        value = self.analyze(fixture(rows))
        self.assertEqual((value['active_results'], value['suppressed_results'], value['absent_results']), (1, 1, 1))

    def test_execution_failure_is_not_zero(self):
        for successful in (False, None):
            with self.subTest(successful=successful):
                value = fixture()
                value['runs'][0]['invocations'][0]['executionSuccessful'] = successful
                with self.assertRaises(ValueError): self.analyze(value)

    def test_missing_invocation_is_not_pass(self):
        value = fixture(); value['runs'][0].pop('invocations')
        with self.assertRaises(ValueError): self.analyze(value)

    def test_empty_runs_rejected(self):
        with self.assertRaises(ValueError): self.analyze({'version': '2.1.0', 'runs': []})

    def test_incomplete_run_rejected(self):
        value = fixture(); value['runs'][0].pop('results')
        with self.assertRaises(ValueError): self.analyze(value)

    def test_wrong_commit_rejected(self):
        value = fixture(); value['runs'][0]['versionControlProvenance'][0]['revisionId'] = 'b' * 40
        with self.assertRaises(ValueError): self.analyze(value)

    def test_tool_failure_rejected(self):
        value = fixture(); value['runs'][0]['invocations'][0]['toolExecutionNotifications'] = [{'level': 'error'}]
        with self.assertRaises(ValueError): self.analyze(value)

    def test_missing_file_rejected(self):
        with self.assertRaises(ValueError): report.analyze(self.path, SHA)

    def test_invalid_json_rejected(self):
        self.path.write_text('{bad', encoding='utf-8')
        with self.assertRaises(ValueError): report.analyze(self.path, SHA)

    def test_duplicate_keys_rejected(self):
        self.path.write_text('{"version":"2.1.0","version":"2.1.0"}', encoding='utf-8')
        with self.assertRaises(ValueError): report.analyze(self.path, SHA)

    def test_markup_and_at_mentions_escaped(self):
        value = self.analyze(fixture([{'ruleId': '<script>|@all', 'message': {'markdown': '<img src=x> `code` | @user'}}]))
        rendered = report.markdown(value)
        self.assertNotIn('<script>', rendered)
        self.assertNotIn('@user', rendered)
        self.assertIn('&lt;img', rendered)

    def test_summary_limits_but_full_report_keeps_all(self):
        value = self.analyze(fixture([{'ruleId': 'A', 'message': {'text': str(n)}} for n in range(40)]))
        self.assertIn('前 20 条', report.markdown(value, 20))
        self.assertIn('| 39 |', report.markdown(value))

    def test_assets_are_recomputed(self):
        self.analyze(fixture())
        result = report.write_assets(self.path, self.directory, SHA)
        self.assertEqual(result, report.verify_assets(self.directory, SHA))
        (self.directory / report.REPORT_NAME).write_text('fake zero findings', encoding='utf-8')
        with self.assertRaises(ValueError): report.verify_assets(self.directory, SHA)

    def test_all_supplied_rules_remain_enabled_in_pipeline(self):
        root = Path(__file__).resolve().parents[1]
        ledger = json.loads((root / 'verification/qodana-fixes.json').read_text(encoding='utf-8'))
        expected = set(ledger['rules'])
        self.assertEqual(expected, {finding['rule'] for finding in ledger['findings']})
        self.assertEqual(sum(ledger['rules'].values()), ledger['finding_count'])
        config = (root / 'qodana.yaml').read_text(encoding='utf-8')
        include = config.split('include:', 1)[1].split('exclude:', 1)[0]
        for rule in expected:
            self.assertIn('- name: ' + rule, include)
        self.assertNotIn('--baseline', (root / '.github/workflows/build-release.yml').read_text(encoding='utf-8'))
        self.assertNotIn('src/main', config.split('exclude:', 1)[1])

    def test_release_excerpt_is_bounded(self):
        value = self.analyze(fixture([{'ruleId': 'A', 'message': {'text': '大' * 2000}} for _ in range(30)]))
        text = report.release_excerpt(value)
        self.assertLessEqual(len(text), 6000)
        self.assertIn('完整问题', text)

    def test_unknown_severity_rejected(self):
        with self.assertRaises(ValueError): self.analyze(fixture([{'level': 'critical'}]))


if __name__ == '__main__':
    unittest.main()
