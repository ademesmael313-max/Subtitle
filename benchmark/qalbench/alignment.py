"""Token alignment used by every metric in the harness.

A single Levenshtein alignment drives word error rate, character error rate,
per-word confidence and timestamp matching, so the numbers can never disagree
about which hypothesis word corresponds to which reference word.
"""

from __future__ import annotations

from dataclasses import dataclass

MATCH = "="
SUBSTITUTE = "sub"
DELETE = "del"
INSERT = "ins"


@dataclass(frozen=True)
class EditOp:
    kind: str
    ref_index: int | None
    hyp_index: int | None


@dataclass
class Alignment:
    ref: list[str]
    hyp: list[str]
    ops: list[EditOp]

    @property
    def hits(self) -> int:
        return sum(1 for op in self.ops if op.kind == MATCH)

    @property
    def substitutions(self) -> int:
        return sum(1 for op in self.ops if op.kind == SUBSTITUTE)

    @property
    def deletions(self) -> int:
        return sum(1 for op in self.ops if op.kind == DELETE)

    @property
    def insertions(self) -> int:
        return sum(1 for op in self.ops if op.kind == INSERT)

    @property
    def errors(self) -> int:
        return self.substitutions + self.deletions + self.insertions

    @property
    def error_rate(self) -> float:
        """Errors divided by reference length; 0.0 when reference is empty."""
        if not self.ref:
            return 0.0 if not self.hyp else 1.0
        return self.errors / len(self.ref)


def align(ref: list[str], hyp: list[str]) -> Alignment:
    """Levenshtein alignment with a deterministic backtrace.

    Tie-breaking order on equal cost: match, substitute, delete, insert.  The
    order only affects *which* of several equally bad alignments is reported,
    never the error count.
    """
    n, m = len(ref), len(hyp)
    # cost[i][j] = edit distance between ref[:i] and hyp[:j]
    cost = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(1, n + 1):
        cost[i][0] = i
    for j in range(1, m + 1):
        cost[0][j] = j
    for i in range(1, n + 1):
        ref_token = ref[i - 1]
        row, prev = cost[i], cost[i - 1]
        for j in range(1, m + 1):
            substitution = prev[j - 1] + (0 if ref_token == hyp[j - 1] else 1)
            row[j] = min(substitution, prev[j] + 1, row[j - 1] + 1)

    ops: list[EditOp] = []
    i, j = n, m
    while i > 0 or j > 0:
        if i > 0 and j > 0:
            substitution = cost[i - 1][j - 1] + (0 if ref[i - 1] == hyp[j - 1] else 1)
            if substitution == cost[i][j]:
                kind = MATCH if ref[i - 1] == hyp[j - 1] else SUBSTITUTE
                ops.append(EditOp(kind, i - 1, j - 1))
                i, j = i - 1, j - 1
                continue
        if i > 0 and cost[i - 1][j] + 1 == cost[i][j]:
            ops.append(EditOp(DELETE, i - 1, None))
            i -= 1
            continue
        ops.append(EditOp(INSERT, None, j - 1))
        j -= 1
    ops.reverse()
    return Alignment(ref=ref, hyp=hyp, ops=ops)


def paired_indices(alignment: Alignment) -> list[tuple[int, int]]:
    """Reference/hypothesis index pairs for matched or substituted tokens."""
    return [
        (op.ref_index, op.hyp_index)
        for op in alignment.ops
        if op.kind in (MATCH, SUBSTITUTE) and op.ref_index is not None and op.hyp_index is not None
    ]
