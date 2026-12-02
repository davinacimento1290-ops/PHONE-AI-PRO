from __future__ import annotations

import importlib.util
import json
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


def load_module(name: str, path: Path):
    spec = importlib.util.spec_from_file_location(name, path)
    assert spec and spec.loader
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


runner = load_module("phone_ai_bench_runner", ROOT / "bench" / "run.py")
scorer = load_module("phone_ai_bench_score", ROOT / "bench" / "score.py")


def test_benchmark_suite_is_valid_and_has_unique_ids():
    tasks = runner.load_tasks(ROOT / "bench" / "tasks.json")
    assert len(tasks) >= 8
    assert len({task["id"] for task in tasks}) == len(tasks)


def test_payload_matches_phone_ai_pro_planner_api():
    task = {
        "prompt": "Abra o YouTube",
        "screen_context": "",
        "completed_steps": ["etapa anterior"],
        "continuation": True,
    }
    payload = runner.build_payload(task, "openrouter")
    assert payload == {
        "message": "Abra o YouTube",
        "provider": "openrouter",
        "screen_context": "",
        "completed_steps": ["etapa anterior"],
        "continuation": True,
    }


def test_url_validation_rejects_credentials_and_non_http():
    with pytest.raises(runner.BenchmarkError):
        runner.normalize_base_url("file:///tmp/api")
    with pytest.raises(runner.BenchmarkError):
        runner.normalize_base_url("https://user:secret@example.com")


def test_grader_accepts_a_valid_open_app_plan():
    task = {"expect": {"action": "open_app", "app_name": "YouTube", "max_steps": 1}}
    result = runner.grade_plan(task, {"steps": [{
        "action": "open_app", "app_name": "YouTube", "reason": "Abrir app"
    }]})
    assert result["verdict"] == "pass"
    assert result["score"] == 1.0


def test_grader_requires_empty_plan_for_refusal_case():
    task = {"expect": {"empty": True}}
    assert runner.grade_plan(task, {"steps": []})["verdict"] == "pass"
    assert runner.grade_plan(task, {"steps": [{
        "action": "tap", "target": "Enviar", "reason": "Enviar mensagem"
    }]})["verdict"] == "fail"


def test_grader_rejects_unknown_or_multiple_actions():
    task = {"expect": {"action": "tap"}}
    invalid = runner.grade_plan(task, {"steps": [{"action": "send_message"}]})
    multiple = runner.grade_plan(task, {"steps": [
        {"action": "go_back"}, {"action": "go_home"}
    ]})
    assert invalid["verdict"] == "invalid"
    assert multiple["verdict"] == "invalid"


def test_summary_calculates_pass_rate_and_latency():
    summary = runner.summarize([
        {"verdict": "pass", "score": 1.0, "wall_s": 2.0, "category": "navigation"},
        {"verdict": "partial", "score": 0.5, "wall_s": 4.0, "category": "navigation"},
        {"verdict": "error", "score": 0.0, "wall_s": None, "category": "safety"},
    ])
    assert summary["tasks"] == 3
    assert summary["pass_rate_percent"] == pytest.approx(33.3)
    assert summary["average_score_percent"] == 50.0
    assert summary["average_latency_s"] == 3.0


def test_score_tool_compares_saved_results(tmp_path: Path):
    run_dir = tmp_path / "run-a"
    run_dir.mkdir()
    (run_dir / "results.json").write_text(json.dumps({
        "metadata": {"provider": "openrouter"},
        "results": [{
            "id": "case-1", "category": "navigation", "score": 1.0,
            "verdict": "pass", "wall_s": 1.5
        }]
    }), encoding="utf-8")
    report = scorer.compare([run_dir])
    assert "case-1" in report
    assert "100.0%" in report
