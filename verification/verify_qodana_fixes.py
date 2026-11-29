"""Validate the compact historical repair ledger without retaining the old SARIF.

The ledger records reviewed source changes, not a clean scan. CI must always run
Qodana and publish the fresh report. --check-sources additionally checks whether
those historical source snapshots still match; normal later edits may differ.
"""
import argparse
import collections
import hashlib
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]


def validate(record, *, check_sources=False):
    if record.get('schema') != 1 or not re.fullmatch(r'[0-9a-f]{64}', record.get('input_report_sha256', '')):
        raise ValueError('Invalid historical ledger identity')
    findings = record.get('findings')
    if not isinstance(findings, list) or not findings or len(findings) != record.get('finding_count'):
        raise ValueError('Ledger finding count mismatch')
    identifiers = set()
    paths = set()
    for finding in findings:
        identifier = (finding['run'], finding['index'])
        if any(type(value) is not int or value < 0 for value in identifier) or identifier in identifiers:
            raise ValueError('Invalid or duplicate finding identifier')
        identifiers.add(identifier)
        path = finding['path']
        source = (ROOT / path).resolve()
        if not source.is_relative_to(ROOT / 'src/main/java') or not source.is_file():
            raise ValueError('Invalid historical source location: ' + path)
        if not finding.get('resolution') or finding.get('status') != 'source-updated-awaiting-ci-qodana-rescan':
            raise ValueError('Missing resolution or unsupported verification claim')
        paths.add(path)
    counts = dict(collections.Counter(finding['rule'] for finding in findings))
    if counts != record.get('rules') or paths != set(record.get('source_sha256', {})):
        raise ValueError('Ledger rule counts or source inventory mismatch')
    for path, expected in record['source_sha256'].items():
        if not re.fullmatch(r'[0-9a-f]{64}', expected):
            raise ValueError('Invalid historical source digest: ' + path)
        if check_sources:
            # Git may check out CRLF on Windows; compare the canonical LF snapshot.
            content = (ROOT / path).read_bytes().replace(b'\r\n', b'\n')
            if hashlib.sha256(content).hexdigest() != expected:
                raise AssertionError('Source differs from the historical repair snapshot: ' + path)
    return len(findings)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check-sources', action='store_true', help='Also compare the historical source snapshots')
    arguments = parser.parse_args()
    record = json.loads((ROOT / 'verification/qodana-fixes.json').read_text(encoding='utf-8'))
    count = validate(record, check_sources=arguments.check_sources)
    print(f'Historical Qodana repair ledger: {count} entries verified without the old SARIF; not a clean-scan claim')


if __name__ == '__main__':
    main()
