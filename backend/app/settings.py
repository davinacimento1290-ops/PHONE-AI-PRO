from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    app_env: str = "development"
    model_api_key: str = ""
    model_base_url: str = "https://api.openai.com/v1"
    model_name: str = ""
    request_timeout_seconds: float = 45.0
    max_message_chars: int = 12000

    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

settings = Settings()
