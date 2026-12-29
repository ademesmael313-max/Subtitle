from qalbench.alignment import DELETE, INSERT, MATCH, SUBSTITUTE, align, paired_indices


def test_identical_sequences_have_no_errors():
    result = align(["a", "b"], ["a", "b"])
    assert result.errors == 0
    assert result.error_rate == 0.0
    assert all(op.kind == MATCH for op in result.ops)


def test_substitution_counts_one_error():
    result = align(["a", "b", "c"], ["a", "x", "c"])
    assert (result.hits, result.substitutions, result.deletions, result.insertions) == (2, 1, 0, 0)
    assert result.error_rate == 1 / 3


def test_deletion_is_counted():
    result = align(["a", "b", "c"], ["a", "c"])
    assert result.deletions == 1
    assert result.insertions == 0
    assert result.hits == 2
    assert result.error_rate == 1 / 3


def test_insertion_is_counted():
    result = align(["a", "b"], ["a", "x", "b"])
    assert result.insertions == 1
    assert result.deletions == 0
    assert result.hits == 2


def test_empty_reference_with_hypothesis_is_full_error():
    result = align([], ["a"])
    assert result.error_rate == 1.0
    assert align([], []).error_rate == 0.0


def test_paired_indices_skip_gaps():
    result = align(["a", "b", "c"], ["a", "c"])
    pairs = paired_indices(result)
    assert (0, 0) in pairs and (2, 1) in pairs
    assert all(isinstance(op.kind, str) for op in result.ops)
    assert {op.kind for op in result.ops} <= {MATCH, SUBSTITUTE, DELETE, INSERT}
