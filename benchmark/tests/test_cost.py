import pytest

from qalbench.cost import credits_for, price_card, cost_per_thousand_correct_words


def test_credits_round_up_to_started_minute():
    assert credits_for(0) == 0
    assert credits_for(1) == 1
    assert credits_for(60) == 1
    assert credits_for(61) == 2
    assert credits_for(180) == 3


def test_price_card_billing_units():
    card = price_card("google", "chirp_2")
    assert card is not None
    assert card.cost(60) == pytest.approx(card.usd_per_audio_minute)
    assert card.cost(30) == pytest.approx(card.usd_per_audio_minute / 2)


def test_started_15s_billing_rounds_up():
    from qalbench.cost import PriceCard

    card = PriceCard(
        provider="synthetic",
        model="synthetic",
        usd_per_audio_minute=1.0,
        billing_unit="started_15s",
        source_url="test",
        checked_on="2026-01-01",
    )
    assert card.cost(1) == pytest.approx(0.25)
    assert card.cost(16) == pytest.approx(0.5)


def test_cost_per_correct_words_is_none_without_correct_words():
    assert cost_per_thousand_correct_words(1.0, 0) is None
    assert cost_per_thousand_correct_words(1.0, 1000) == pytest.approx(1.0)

