from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    app_env: str = "development"
    model_api_key: str = ""
    # OpenRouter is the single server-side provider gateway. The app may request any
    # model available to this account; openrouter/auto is the safe default.
    model_base_url: str = "https://openrouter.ai/api/v1"
    model_name: str = "openrouter/auto"
    app_public_url: str = "https://phone-ai-pro-api-production.up.railway.app"
    request_timeout_seconds: float = 120.0
    max_message_chars: int = 12000
    max_request_chars: int = 250000
    # Keep generation within a predictable credit budget. Override on Railway if needed.
    openrouter_max_tokens: int = 2048

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")


settings = Settings()
