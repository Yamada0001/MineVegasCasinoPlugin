"""Trace every finding in the supplied report to a changed source, not a fabricated rescan.

This finite coverage check is weaker than a fresh Qodana scan. It preserves the
input SARIF, records that limitation, and never converts missing analysis to zero.
"""
import argparse
import collections
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXPLANATIONS = {
    'RawUseOfParameterizedType': 'Use concrete generic element/key/value types and diamond constructors; javac rawtypes/unchecked checks also run.',
    'RedundantCast': 'Remove casts after restoring the actual generic and array return types.',
    'MathClampMigration': 'Use Java 21 Math.clamp with the original limits; signed zero/NaN behavior is preserved where the original ternary differs.',
    'NullableProblems': 'Declare the inherited nonnull contract, including the array rather than its elements; bound inventory getters require a nonnull inventory.',
    'CatchMayIgnoreException': 'Handle invalid input or record an actionable diagnostic rather than silently swallowing the exception.',
    'DataFlowIssue': 'Cache nullable API results, check player/seat identity before use, and remove bounds proven redundant by the preceding clamp.',
    'SequencedCollectionMethodCanBeUsed': 'Use getFirst/getLast for ordered collection endpoints.',
    'DefaultNotLastCaseInSwitch': 'Move the fallback after named cases or use an exhaustive enum switch.',
    'ManualMinMaxCalculation': 'Use the math API, preserving NaN and negative zero when required.',
    'SizeReplaceableByIsEmpty': 'Use the collection or StringBuilder emptiness API without reversing the condition.',
    'UnnecessaryUnaryMinus': 'Replace addition of a negative increment with subtraction; verify the original overflow-dependent RNG sequence.',
    'ClassCanBeRecord': 'Use records for immutable holders; preserve Pending identity equality for compare-and-remove operations.',
    'IntegerDivisionInFloatingPointContext': 'Compute integer grid rows explicitly before float conversion; do not introduce fractional machine coordinates.',
    'PointlessArithmeticExpression': 'Remove redundant zero additions without changing the remaining coordinate expression.',
    'ConstantValue': 'Remove proven redundant null checks and simplify the single-deck card initialization.',
    'DuplicateBranchesInSwitch': 'Group equivalent switch cases and retain the original fallback result.',
    'FieldCanBeLocal': 'Keep constructor-only state in a local variable and remove an unused animation cache.',
    'IfStatementWithIdenticalBranches': 'Move the common fallback outside the branch.',
    'EnhancedSwitchMigration': 'Use exhaustive switch expressions or arrow cases with the same enum mapping.',
    'NonStrictComparisonCanBeEquality': 'Use equality for values already proven nonnegative.',
    'SimplifiableConditionalExpression': 'Replace the boolean ternary with equivalent short-circuit logic.',
    'ManualArrayCopy': 'Use System.arraycopy for the original source, offset and exact card count.',
    'ManualArrayToCollectionCopy': 'Use Collections.addAll while keeping entity ordering and null filtering unchanged.',
    'ReadWriteStringCanBeUsed': 'Use Files.writeString with explicit UTF-8 instead of an intermediate byte array.',
    'UnnecessarySemicolon': 'Remove the trailing semicolon in enums without members.',
    'UseBulkOperation': 'Use bulk collection addition for the same entity ID sequence.',
    'ComparatorCombinators': 'Use Comparator.comparingInt for quack ticks.',
    'ExtractMethodRecommender': 'Extract the one-shot asynchronous health snapshot completion callback.',
    'FieldMayBeFinal': 'Make the constructor-assigned quack list final.',
    'IfCanBeSwitch': 'Use the Java 21 type-pattern switch, retaining subtype ordering.',
    'Java8MapApi': 'Use computeIfAbsent on the lobby map.',
    'JavaExistingMethodCanBeUsed': 'Delegate roulette probability counting to count; share the identical plinko/wheel cell calculation.',
    'NonAtomicOperationOnVolatileField': 'Use AtomicLong.incrementAndGet/get for the spawn generation token.',
    'SuspiciousMethodCalls': 'Use Map.Entry<UUID,Long> so the name lookup receives a UUID key.',
    'UnnecessaryReturn': 'Remove the terminal return from the void lobby-start method.',
    'UnusedAssignment': 'Declare progress inside the loop where it is first calculated.'
}


def build_record():
    report_path = ROOT / 'qodana.sarif.json'
    data = report_path.read_bytes()
    document = json.loads(data.decode('utf-8-sig'))
    findings = []
    source_hashes = {}
    for run_index, run in enumerate(document['runs']):
        for index, result in enumerate(run.get('results', [])):
            location = result['locations'][0]['physicalLocation']
            path = location['artifactLocation']['uri']
            source = (ROOT / path).resolve()
            if not source.is_relative_to(ROOT / 'src/main/java'):
                raise ValueError('Unexpected finding source: ' + path)
            text = source.read_text(encoding='utf-8')
            context = location.get('contextRegion', {}).get('snippet', {}).get('text', '')
            if not context or context in text:
                raise AssertionError(f'Supplied finding still has its original source context: {run_index}:{index} {path}')
            rule = result['ruleId']
            if rule not in EXPLANATIONS:
                raise ValueError('Finding has no reviewed resolution: ' + rule)
            source_hashes[path] = hashlib.sha256(source.read_bytes()).hexdigest()
            findings.append({'run': run_index, 'index': index, 'rule': rule, 'path': path,
                             'original_line': location['region']['startLine'],
                             'status': 'source-updated-awaiting-ci-qodana-rescan',
                             'resolution': EXPLANATIONS[rule]})
    return {'schema': 1, 'input_report_sha256': hashlib.sha256(data).hexdigest(),
            'finding_count': len(findings), 'rules': dict(sorted(collections.Counter(f['rule'] for f in findings).items())),
            'scope': 'Only the supplied SARIF findings, not all possible inspections.',
            'verification_limit': 'A changed context is not proof of a clean scan. Local javac and semantic regression checks supplement review. The installed IDE exported no original-rule rows on a rerun but also logged inspection export errors; that run is not accepted as exhaustive Qodana verification. CI runs a fresh Qodana engine and publishes its real results.',
            'source_sha256': source_hashes, 'findings': findings}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write', action='store_true', help='Write the reviewed finite processing ledger')
    arguments = parser.parse_args()
    record = build_record()
    path = ROOT / 'verification/qodana-fixes.json'
    if arguments.write:
        path.write_text(json.dumps(record, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    else:
        saved = json.loads(path.read_text(encoding='utf-8'))
        if saved != record:
            raise AssertionError('Qodana processing ledger is stale; review changes before regenerating it')
    print(f"Qodana finding ledger: {record['finding_count']} supplied findings covered; real CI rescan still required")


if __name__ == '__main__':
    main()
