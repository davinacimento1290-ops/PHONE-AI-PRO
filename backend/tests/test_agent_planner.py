import pytest
from unittest.mock import AsyncMock, patch

from fastapi.testclient import TestClient

from app.agent_planner import _extract_json
from app.main import app

client = TestClient(app)


def test_planner_accepts_only_allowlisted_actions():
    plan = _extract_json('{"steps":[{"action":"open_app","app_name":"YouTube","reason":"Abrir vídeo"}]}')
    assert plan["steps"][0]["action"] == "open_app"
    assert plan["steps"][0]["app_name"] == "YouTube"



@pytest.mark.asyncio
async def test_explicit_instagram_open_does_not_depend_on_model_planning():
    from app.agent_planner import plan_agent_task

    plan = await plan_agent_task(
        "Entre no meu Instagram",
        "openrouter",
        screen_context="",
        completed_steps=[],
        continuation=False,
    )
    assert plan == {
        "steps": [{
            "action": "open_app",
            "app_name": "Instagram",
            "reason": "Abrir o Instagram solicitado",
        }]
    }


@pytest.mark.asyncio
async def test_instagram_open_detects_full_task_command_not_only_short_open_request():
    from app.agent_planner import _explicit_app_launch

    plan = _explicit_app_launch(
        "Entre no Instagram e pesquisa a conta do Robin Good e segue a mais famosa",
        "",
        [],
        False,
    )
    assert plan is not None
    assert plan["steps"][0]["action"] == "open_app"
    assert plan["steps"][0]["app_name"] == "Instagram"


@pytest.mark.asyncio
async def test_instagram_open_is_only_for_first_step_and_explicit_intent():
    from app.agent_planner import _explicit_app_launch

    assert _explicit_app_launch("Entre no meu Instagram", "app: Instagram", [], True) is None
    assert _explicit_app_launch("Pesquise Instagram", "", [], False) is None


def test_planner_rejects_unknown_action():
    with pytest.raises(ValueError):
        _extract_json('{"steps":[{"action":"send_message","reason":"Enviar mensagem"}]}')


def test_planner_allows_missing_open_app_name_for_local_resolution():
    plan = _extract_json('{"steps":[{"action":"open_app","reason":"Abrir aplicativo"}]}')
    assert plan["steps"][0]["action"] == "open_app"
    assert "app_name" not in plan["steps"][0]


def test_planner_accepts_screen_tap_with_visible_target():
    plan = _extract_json('{"steps":[{"action":"tap","target":"Pesquisar","reason":"Abrir busca"}]}')
    assert plan["steps"][0]["target"] == "Pesquisar"


def test_planner_accepts_search_text_without_submit():
    plan = _extract_json('{"steps":[{"action":"type_text","target":"Buscar","text":"gatos","reason":"Pesquisar"}]}')
    assert plan["steps"][0]["text"] == "gatos"

def test_planner_accepts_guarded_search_submit():
    plan = _extract_json('{"steps":[{"action":"submit_search","reason":"Executar a pesquisa solicitada"}]}')
    assert plan["steps"][0]["action"] == "submit_search"


def test_planner_rejects_text_without_search_target():
    with pytest.raises(ValueError):
        _extract_json('{"steps":[{"action":"type_text","text":"conteúdo","reason":"Preencher"}]}')


def test_planner_rejects_invalid_scroll_direction():
    with pytest.raises(ValueError):
        _extract_json('{"steps":[{"action":"scroll","direction":"sideways","reason":"Rolar"}]}')


def test_planner_requires_one_action_per_call():
    raw = '{"steps":[' + ",".join(
        '{"action":"go_back","reason":"Voltar"}' for _ in range(2)
    ) + ']}'
    with pytest.raises(ValueError):
        _extract_json(raw)


def test_agent_plan_endpoint_accepts_guarded_search_submit():
    expected = {"steps":[{"action":"submit_search","reason":"Enviar pesquisa","duration_ms":350}]}
    with patch("app.main.plan_agent_task", new_callable=AsyncMock) as planner:
        planner.return_value = expected
        response = client.post(
            "/v1/agent/plan",
            json={"message":"Pesquise Robin Good", "provider":"openrouter"},
        )
    assert response.status_code == 200
    assert response.json() == expected


def test_agent_plan_endpoint_returns_validated_plan():
    expected = {"steps":[{"action":"open_app","app_name":"YouTube","reason":"Abrir YouTube","duration_ms":350}]}
    with patch("app.main.plan_agent_task", new_callable=AsyncMock) as planner:
        planner.return_value = expected
        response = client.post(
            "/v1/agent/plan",
            json={"message":"Abra o YouTube", "provider":"openrouter"},
        )
    assert response.status_code == 200
    assert response.json() == expected
    planner.assert_awaited_once_with("Abra o YouTube", "openrouter", "", [], False, None)


def test_agent_plan_endpoint_returns_empty_plan_when_request_is_unsupported():
    with patch("app.main.plan_agent_task", new_callable=AsyncMock) as planner:
        planner.return_value = {"steps":[]}
        response = client.post("/v1/agent/plan", json={"message":"Faça tudo", "provider":"gemini"})
    assert response.status_code == 200
    assert response.json() == {"steps":[]}


def test_agent_plan_endpoint_rejects_unknown_provider():
    response = client.post("/v1/agent/plan", json={"message":"Abra app", "provider":"other"})
    assert response.status_code == 422


def test_settings_accept_existing_railway_model_variables():
    from app.settings import Settings

    config = Settings(
        _env_file=None,
        MODEL_API_KEY="test-key",
        MODEL_NAME="openai/test-model",
        MODEL_BASE_URL="https://openrouter.ai/api/v1",
    )
    assert config.openrouter_api_key == "test-key"
    assert config.openrouter_model == "openai/test-model"
    assert config.openrouter_base_url == "https://openrouter.ai/api/v1"
