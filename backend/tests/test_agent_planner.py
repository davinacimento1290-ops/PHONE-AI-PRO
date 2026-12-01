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


def test_planner_rejects_unknown_action():
    with pytest.raises(ValueError):
        _extract_json('{"steps":[{"action":"send_message","reason":"Enviar mensagem"}]}')


def test_planner_rejects_open_app_without_name():
    with pytest.raises(ValueError):
        _extract_json('{"steps":[{"action":"open_app","reason":"Abrir aplicativo"}]}')


def test_planner_limits_plan_to_five_steps():
    raw = '{"steps":[' + ",".join(
        '{"action":"go_back","reason":"Voltar"}' for _ in range(7)
    ) + ']}'
    plan = _extract_json(raw)
    assert len(plan["steps"]) == 5


def test_agent_plan_endpoint_returns_validated_plan():
    expected = {"steps":[{"action":"open_app","app_name":"YouTube","reason":"Abrir YouTube"}]}
    with patch("app.main.plan_agent_task", new_callable=AsyncMock) as planner:
        planner.return_value = expected
        response = client.post(
            "/v1/agent/plan",
            json={"message":"Abra o YouTube", "provider":"openrouter"},
        )
    assert response.status_code == 200
    assert response.json() == expected
    planner.assert_awaited_once_with("Abra o YouTube", "openrouter")


def test_agent_plan_endpoint_returns_empty_plan_when_request_is_unsupported():
    with patch("app.main.plan_agent_task", new_callable=AsyncMock) as planner:
        planner.return_value = {"steps":[]}
        response = client.post("/v1/agent/plan", json={"message":"Faça tudo", "provider":"gemini"})
    assert response.status_code == 200
    assert response.json() == {"steps":[]}


def test_agent_plan_endpoint_rejects_unknown_provider():
    response = client.post("/v1/agent/plan", json={"message":"Abra app", "provider":"other"})
    assert response.status_code == 422
