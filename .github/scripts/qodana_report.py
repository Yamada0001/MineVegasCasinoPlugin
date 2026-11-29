"""Validate a fresh Qodana SARIF and render truthful, bounded release notes."""
from __future__ import annotations
import collections
import hashlib
import html
import json
from pathlib import Path
import re

SARIF_NAME = 'qodana.sarif.json'
REPORT_NAME = 'QODANA_REPORT.md'
SUMMARY_NAME = 'qodana-summary.json'
ASSETS = {SARIF_NAME, REPORT_NAME, SUMMARY_NAME}
LEVELS = {'error', 'warning', 'note', 'none'}


def unique(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError('Duplicate JSON key: ' + key)
        result[key] = value
    return result


def escaped(value):
    text = html.escape(str(value), quote=False).replace('|', '&#124;').replace('`', '&#96;')
    text = re.sub(r'\s+', ' ', text).replace('@', '&#64;')
    for character in '[]()*_~\\':
        text = text.replace(character, '&#' + str(ord(character)) + ';')
    return text


def analyze(path: Path, commit: str) -> dict:
    if not re.fullmatch('[0-9a-f]{40}', commit):
        raise ValueError('Expected full commit SHA')
    if not path.is_file() or path.is_symlink() or not 0 < path.stat().st_size <= 64 * 1024 * 1024:
        raise ValueError('Missing, unsafe or oversized Qodana SARIF; scan is not a pass')
    data = path.read_bytes()
    sarif = json.loads(data.decode('utf-8-sig'), object_pairs_hook=unique)
    if sarif.get('version') != '2.1.0' or not isinstance(sarif.get('runs'), list) or not sarif['runs']:
        raise ValueError('A nonempty SARIF 2.1.0 run inventory is required')
    rows, tools = [], []
    levels = collections.Counter({key: 0 for key in sorted(LEVELS)})
    rules = collections.Counter()
    active = suppressed = absent = 0
    for run in sarif['runs']:
        driver = run.get('tool', {}).get('driver', {})
        if not isinstance(driver, dict) or not driver.get('name') or 'results' not in run or not isinstance(run['results'], list):
            raise ValueError('Malformed or incomplete SARIF run')
        if 'qodana' not in (str(driver.get('name', '')) + str(driver.get('fullName', ''))).lower() and driver.get('name') not in {'IU', 'IC'}:
            raise ValueError('Report is not from Qodana JVM')
        invocations = run.get('invocations', [])
        if not invocations or any(i.get('executionSuccessful') is not True for i in invocations):
            raise ValueError('Qodana did not confirm a successful invocation')
        for invocation in invocations:
            if any(n.get('level') == 'error' for n in invocation.get('toolExecutionNotifications', [])):
                raise ValueError('Qodana reported an analysis execution error')
        for provenance in run.get('versionControlProvenance', []):
            revision = provenance.get('revisionId')
            if revision and revision != commit:
                raise ValueError('Qodana report belongs to a different commit')
        tools.append({'name': str(driver['name']), 'version': str(driver.get('version', 'unknown'))})
        descriptors = {}
        for component in [driver, *run.get('tool', {}).get('extensions', [])]:
            for rule in component.get('rules', []):
                descriptors[rule.get('id')] = rule
        for result in run['results']:
            if not isinstance(result, dict):
                raise ValueError('Invalid SARIF result')
            rule = result.get('ruleId') or result.get('rule', {}).get('id') or '(unspecified rule)'
            level = result.get('level', descriptors.get(rule, {}).get('defaultConfiguration', {}).get('level', 'warning'))
            if level not in LEVELS:
                raise ValueError('Invalid SARIF severity')
            message = result.get('message', {})
            message = message.get('text', message.get('markdown', '(message unavailable)'))
            if not isinstance(message, str):
                raise ValueError('Invalid SARIF message')
            suppression = any(s.get('status') in {'accepted', 'underReview'} for s in result.get('suppressions', []))
            is_absent = result.get('baselineState') == 'absent'
            location = result.get('locations', [{}]) or [{}]
            physical = location[0].get('physicalLocation', {})
            uri = physical.get('artifactLocation', {}).get('uri', '(location unavailable)')
            line = physical.get('region', {}).get('startLine')
            if line is not None and (type(line) is not int or line < 1):
                raise ValueError('Invalid SARIF line number')
            rows.append({'rule': str(rule), 'level': level, 'message': message,
                         'path': str(uri), 'line': line, 'suppressed': suppression, 'absent': is_absent})
            if is_absent:
                absent += 1
            elif suppression:
                suppressed += 1
            else:
                active += 1
                levels[level] += 1
                rules[str(rule)] += 1
    return {'schema': 1, 'commit': commit, 'sarif_sha256': hashlib.sha256(data).hexdigest(),
            'tools': tools, 'total_results': len(rows), 'active_results': active,
            'suppressed_results': suppressed, 'absent_results': absent,
            'levels': dict(levels), 'rules': dict(sorted(rules.items())), 'findings': rows}


def markdown(summary, limit=None):
    lines = ['## Qodana 检测结果', '', '- Commit: `' + summary['commit'] + '`',
             '- 扫描执行成功；不代表代码无漏洞或已完成实服验证。',
             f"- 有效问题：**{summary['active_results']}**；全部记录：{summary['total_results']}；抑制：{summary['suppressed_results']}；baseline absent：{summary['absent_results']}",
             '- 严重级别：' + ' / '.join(f'{k}: {v}' for k, v in summary['levels'].items()), '',
             '| 规则 | 有效问题数 |', '| --- | ---: |']
    lines += [f'| {escaped(rule)} | {count} |' for rule, count in summary['rules'].items()]
    lines += ['', '| 级别 | 规则 | 位置 | 状态 | 问题 |', '| --- | --- | --- | --- | --- |']
    rows = summary['findings'] if limit is None else summary['findings'][:limit]
    for row in rows:
        state = 'absent' if row['absent'] else 'suppressed' if row['suppressed'] else 'active'
        location = row['path'] + (':' + str(row['line']) if row['line'] else '')
        message = row['message'] if limit is None else row['message'][:400]
        lines.append('| ' + ' | '.join(escaped(v) for v in [row['level'], row['rule'], location, state, message]) + ' |')
    if limit is not None and len(summary['findings']) > limit:
        lines += ['', f'正文仅列前 {limit} 条；完整问题见 qodana.sarif.json 附件；QODANA_REPORT.md 保留在 Actions 构建产物中。']
    return '\n'.join(lines) + '\n'


def release_excerpt(summary):
    text = markdown(summary, limit=20)
    if len(text) > 6000:
        return text[:5800] + '\n\n摘要已截断；完整问题见 qodana.sarif.json 附件；QODANA_REPORT.md 保留在 Actions 构建产物中。\n'
    return text


def write_assets(source, directory, commit):
    summary = analyze(source, commit)
    (directory / SARIF_NAME).write_bytes(source.read_bytes())
    (directory / REPORT_NAME).write_text(markdown(summary), encoding='utf-8', newline='\n')
    (directory / SUMMARY_NAME).write_text(json.dumps(summary, ensure_ascii=False, sort_keys=True, indent=2) + '\n', encoding='utf-8', newline='\n')
    return summary


def verify_assets(directory, commit):
    summary = analyze(directory / SARIF_NAME, commit)
    saved = json.loads((directory / SUMMARY_NAME).read_text(encoding='utf-8'), object_pairs_hook=unique)
    if saved != summary or (directory / REPORT_NAME).read_text(encoding='utf-8') != markdown(summary):
        raise ValueError('Qodana summary does not match its SARIF')
    return summary
