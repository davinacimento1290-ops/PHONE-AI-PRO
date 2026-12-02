from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    app_env: str = "development"
    gemini_api_key: str = ""
    gemini_model: str = "gemini-2.5-flash"
    # Backward-compatible aliases for the existing Railway service variables.
    openrouter_api_key: str = Field(
        default="",
        validation_alias=AliasChoices("OPENROUTER_API_KEY", "MODEL_API_KEY"),
    )
    openrouter_model: str = Field(
        default="",
        validation_alias=AliasChoices("OPENROUTER_MODEL", "MODEL_NAME"),
    )
    openrouter_base_url: str = Field(
        default="https://openrouter.ai/api/v1",
        validation_alias=AliasChoices("OPENROUTER_BASE_URL", "MODEL_BASE_URL"),
    )
    request_timeout_seconds: float = 45.0
    max_message_chars: int = 12000

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")


settings = Settings()
