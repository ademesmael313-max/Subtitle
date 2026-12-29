from qalbench.normalize import RELAXED, STRICT, normalize_text, tokenize


def test_amharic_wordspace_splits_words():
    text = "ሰላም፡ እኔ ሰላም ነኝ።"
    assert tokenize(text, "am", STRICT) == ["ሰላም", "እኔ", "ሰላም", "ነኝ"]


def test_amharic_homophones_fold_only_in_relaxed_mode():
    strict = tokenize("ሀበሸ ሐበሸ ኀበሸ", "am", STRICT)
    relaxed = tokenize("ሀበሸ ሐበሸ ኀበሸ", "am", RELAXED)
    assert strict == ["ሀበሸ", "ሐበሸ", "ኀበሸ"]
    # ሸ also folds to ሰ in the relaxed metric.
    assert relaxed == ["ሀበሰ", "ሀበሰ", "ሀበሰ"]


def test_tigrinya_homophones_are_never_folded():
    # ሀ and ሐ are distinct phonemes in Tigrinya.
    assert tokenize("ሀበሸ ሐበሸ", "ti", RELAXED) == ["ሀበሸ", "ሐበሸ"]


def test_oromo_intraword_apostrophe_is_kept():
    assert tokenize("Akkam bultan, gaafa c'ima keenya?", "om", STRICT) == [
        "akkam",
        "bultan",
        "gaafa",
        "c'ima",
        "keenya",
    ]


def test_english_apostrophe_is_kept_for_contractions():
    assert tokenize("Don't stop—it's fine.", "en", STRICT) == ["don't", "stop", "it's", "fine"]


def test_latin_words_inside_amharic_survive():
    text = "ይህ new feature ነው።"
    assert tokenize(text, "am", STRICT) == ["ይህ", "new", "feature", "ነው"]


def test_ethiopic_digits_convert():
    assert tokenize("ዓመት ፳፻፴፭", "am", STRICT) == ["ዓመት", "2035"]


def test_numbers_collapse_only_in_relaxed_mode():
    assert tokenize("in 2024 we shipped 3 things", "en", STRICT) == ["in", "2024", "we", "shipped", "3", "things"]
    assert tokenize("in 2024 we shipped 3 things", "en", RELAXED) == ["in", "<num>", "we", "shipped", "<num>", "things"]


def test_zero_width_and_nbsp_are_removed():
    assert normalize_text("a\u200bb\u00a0c", "en", STRICT) == "ab c"


def test_empty_input_is_safe():
    assert normalize_text("", "am") == ""
    assert tokenize(None, "am") == []  # type: ignore[arg-type]
