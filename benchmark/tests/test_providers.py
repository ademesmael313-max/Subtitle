import pytest

from qalbench.providers import ProviderError, build_provider, default_models, provider_names
from qalbench.providers.azure_speech import AzureSpeechProvider
from qalbench.providers.google_stt import GoogleSttProvider
from qalbench.providers.openai_whisper import OpenAiTranscribeProvider


def test_registry_contains_every_adapter():
    assert set(provider_names()) == {
        "dryrun",
        "google",
        "deepgram",
        "openai",
        "assemblyai",
        "azure",
        "addis",
        "elevenlabs",
    }


def test_unknown_provider_is_an_error():
    with pytest.raises(ProviderError, match="unknown provider"):
        build_provider("nope")


def test_google_documents_amharic_and_oromo_but_not_tigrinya():
    provider = GoogleSttProvider()
    assert provider.language_code("am") == "am-ET"
    assert provider.language_code("om") == "om-ET"
    assert provider.language_code("ti") is None
    supported, reason = provider.supports("ti")
    assert supported is False
    assert "does not document support" in reason


def test_azure_documents_amharic_and_somali():
    provider = AzureSpeechProvider()
    assert provider.language_code("am") == "am-ET"
    assert provider.language_code("so") == "so-SO"
    assert provider.language_code("om") is None


def test_openai_current_model_has_no_word_timestamps():
    provider = OpenAiTranscribeProvider()
    assert provider.model == "gpt-transcribe"
    assert provider.supports_word_timestamps is False
    legacy = OpenAiTranscribeProvider(model="whisper-1")
    assert legacy.supports_word_timestamps is True


def test_missing_credential_is_reported_as_unsupported():
    provider = GoogleSttProvider()
    provider.credential_env = "DEFINITELY_NOT_SET_QALBENCH"
    supported, reason = provider.supports("am")
    assert supported is False
    assert "missing credential" in reason


def test_default_models_exist_for_every_provider():
    models = default_models()
    assert set(models) == set(provider_names())
    assert all(models[name] for name in models)
