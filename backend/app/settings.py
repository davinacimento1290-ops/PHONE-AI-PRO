from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    app_env: str = "development"
    model_api_key: str = ""
    # Groq is the preferred provider; its API is OpenAI-compatible.
    groq_api_key: str = ""
    groq_base_url: str = "https://api.groq.com/openai/v1"
    groq_model: str = "openai/gpt-oss-120b"
    # OpenRouter free router remains the second provider.
    model_base_url: str = "https://openrouter.ai/api/v1"
    model_name: str = "openrouter/free"
    # Gemini remains an optional fallback only when configured.
    gemini_api_key: str = ""
    gemini_base_url: str = "https://generativelanguage.googleapis.com/v1beta/openai"
    gemini_model: str = "gemini-3.1-pro-preview"
    app_public_url: str = "https://phone-ai-pro-api-production.up.railway.app"
    request_timeout_seconds: float = 120.0
    max_message_chars: int = 12000
    max_request_chars: int = 250000
    # Keep output bounded to reduce context and provider-limit failures.
    openrouter_max_tokens: int = 2048

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")


settings = Settings()
