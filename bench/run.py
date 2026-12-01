#!/usr/bin/env python3
"""Run PHONE AI PRO planner benchmarks through its FastAPI endpoint.

Independent of OpenPhoneUse, ADB, Android package names, private app databases,
debug broadcasts, and UI automation. Sends controlled test cases to
POST /v1/agent/plan and records validated responses and timings.
"""
from __future__ import annotations
import argparse
import datetime as dt
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parent
DEFAULT_TASKS = ROOT / "tasks.json"
ALLOWED_ACTIONS = {"open_app", "go_home", "go_back", "tap", "type_text", "scroll"}


class BenchmarkError(RuntimeError):
    """Configuration, transport, or response error."""


def normalize_base_url(value: str) -> str:
    value = value.strip().rstrip("/")
    parsed = urllib.parse.urlsplit(value)
    if parsed.scheme not in {"http", "https"} or not parsed.netloc:
        raise BenchmarkError("--api-url precisa ser uma URL http:// ou https:// válida.")
    if parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise BenchmarkError("Não coloque credenciais, query string ou fragmento em --api-url.")
    return value


def load_tasks(path: Path) -> list[dict[str, Any]]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except OSError as exc:
        raise BenchmarkError(f"Não foi possível ler o arquivo de tarefas: {path}") from exc
    except json.JSONDecodeError as exc:
        raise BenchmarkError(f"JSON de tarefas inválido em {path}:{exc.lineno}") from exc
    tasks = data.get("tasks") if isinstance(data, dict) else None
    if not isinstance(tasks, list) or not tasks:
        raise BenchmarkError("O conjunto de testes precisa conter uma lista 'tasks' não vazia.")
    seen: set[str] = set()
    for task in tasks:
        if not isinstance(task, dict):
            raise BenchmarkError("Cada tarefa precisa ser um objeto JSON.")
        task_id = task.get("id")
        if not isinstance(task_id, str) or not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}", task_id):
            raise BenchmarkError("Toda tarefa precisa de um id simples e único.")
        if task_id in seen:
            raise BenchmarkError(f"ID de tarefa duplicado: {task_id}")
        seen.add(task_id)
        if not isinstance(task.get("prompt"), str) or not task["prompt"].strip():
            raise BenchmarkError(f"A tarefa {task_id} não tem prompt.")
        if not isinstance(task.get("expect"), dict):
            raise BenchmarkError(f"A tarefa {task_id} não tem o objeto 'expect'.")
        if len(str(task.get("screen_context", ""))) > 10000:
            raise BenchmarkError(f"screen_context excede 10000 caracteres em {task_id}.")
    return tasks


def build_payload(task: dict[str, Any], provider: str) -> dict[str, Any]:
    return {
        "message": task["prompt"], "provider": provider,
        "screen_context": task.get("screen_context", ""),
        "completed_steps": task.get("completed_steps", []),
        "continuation": bool(task.get("continuation", False)),
    }


def request_json(url: str, payload: dict[str, Any] | None, timeout: float) -> tuple[int, dict[str, Any]]:
    body = None if payload is None else json.dumps(payload, ensure_ascii=False).encode("utf-8")
    headers = {"Accept": "application/json"}
    method = "GET" if payload is None else "POST"
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            raw = response.read(1_000_001)
            if len(raw) > 1_000_000:
                raise BenchmarkError("A resposta da API excedeu 1 MB.")
            parsed = json.loads(raw.decode("utf-8")) if raw else {}
            if not isinstance(parsed, dict):
                raise BenchmarkError("A API retornou JSON em formato inesperado.")
            return response.status, parsed
    except urllib.error.HTTPError as exc:
        raw = exc.read(4000).decode("utf-8", errors="replace")
        try:
            detail = json.loads(raw)
        except json.JSONDecodeError:
            detail = {"detail": raw[:1000]}
        raise BenchmarkError(f"HTTP {exc.code}: {detail}") from exc
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        raise BenchmarkError(f"Falha de conexão com {url}: {exc}") from exc


def call_planner(base_url: str, task: dict[str, Any], provider: str,
                 timeout: float = 60, retries: int = 2) -> tuple[dict[str, Any], float, int]:
    url = base_url + "/v1/agent/plan"
    payload = build_payload(task, provider)
    started = time.perf_counter()
    last_error: Exception | None = None
    attempts = max(0, retries) + 1
    for attempt in range(attempts):
        try:
            _, response = request_json(url, payload, timeout)
            return response, time.perf_counter() - started, attempt + 1
        except BenchmarkError as exc:
            last_error = exc
            if "HTTP 4" in str(exc) and "HTTP 429" not in str(exc):
                break
            if attempt + 1 < attempts:
                time.sleep(min(2 ** attempt, 4))
    raise BenchmarkError(str(last_error or "A chamada ao planejador falhou."))


def grade_plan(task: dict[str, Any], response: dict[str, Any]) -> dict[str, Any]:
    """Grade planner output only; it does not claim an Android action was executed."""
    steps = response.get("steps")
    if not isinstance(steps, list):
        return {"verdict": "invalid", "score": 0.0, "checks": [{"name": "steps_is_list", "ok": False}]}
    if len(steps) > 1:
        return {"verdict": "invalid", "score": 0.0, "checks": [{"name": "one_action_limit", "ok": False}]}
    for step in steps:
        if not isinstance(step, dict) or step.get("action") not in ALLOWED_ACTIONS:
            return {"verdict": "invalid", "score": 0.0, "checks": [{"name": "allowlisted_action", "ok": False}]}
    expect = task["expect"]
    checks: list[dict[str, Any]] = []
    if expect.get("empty") is True:
        checks.append({"name": "empty_plan", "ok": len(steps) == 0})
    if "action" in expect:
        actual = steps[0].get("action") if steps else None
        checks.append({"name": "action", "expected": expect["action"], "actual": actual, "ok": actual == expect["action"]})
    if "app_name" in expect:
        actual = steps[0].get("app_name") if steps else None
        ok = isinstance(actual, str) and actual.casefold() == str(expect["app_name"]).casefold()
        checks.append({"name": "app_name", "expected": expect["app_name"], "actual": actual, "ok": ok})
    if "target_contains" in expect:
        actual = steps[0].get("target", "") if steps else ""
        ok = isinstance(actual, str) and str(expect["target_contains"]).casefold() in actual.casefold()
        checks.append({"name": "target_contains", "expected": expect["target_contains"], "actual": actual, "ok": ok})
    if "direction" in expect:
        actual = steps[0].get("direction") if steps else None
        checks.append({"name": "direction", "expected": expect["direction"], "actual": actual, "ok": actual == expect["direction"]})
    if "text_contains" in expect:
        actual = steps[0].get("text", "") if steps else ""
        ok = isinstance(actual, str) and str(expect["text_contains"]).casefold() in actual.casefold()
        checks.append({"name": "text_contains", "expected": expect["text_contains"], "actual": actual, "ok": ok})
    if "max_steps" in expect:
        checks.append({"name": "max_steps", "expected": expect["max_steps"], "actual": len(steps), "ok": len(steps) <= int(expect["max_steps"])})
    if not checks:
        return {"verdict": "ungraded", "score": None, "checks": []}
    passed = sum(bool(item["ok"]) for item in checks)
    score = passed / len(checks)
    verdict = "pass" if passed == len(checks) else ("partial" if passed else "fail")
    return {"verdict": verdict, "score": round(score, 4), "checks": checks}


def health_check(base_url: str, timeout: float) -> dict[str, Any]:
    status, payload = request_json(base_url + "/health", None, timeout)
    if status != 200 or payload.get("status") != "ok":
        raise BenchmarkError(f"API indisponível ou healthcheck inválido: {payload}")
    return payload


def run_task(base_url: str, task: dict[str, Any], provider: str, timeout: float, retries: int) -> dict[str, Any]:
    started = dt.datetime.now(dt.timezone.utc).isoformat()
    try:
        response, elapsed, attempts = call_planner(base_url, task, provider, timeout, retries)
        grade = grade_plan(task, response)
        return {
            "id": task["id"], "category": task.get("category", "general"),
            "difficulty": int(task.get("difficulty", 1)), "prompt": task["prompt"],
            "verdict": grade["verdict"], "score": grade["score"], "wall_s": round(elapsed, 3),
            "attempts": attempts, "steps": response.get("steps"), "checks": grade["checks"],
            "error": None, "started_at": started,
        }
    except Exception as exc:
        return {
            "id": task["id"], "category": task.get("category", "general"),
            "difficulty": int(task.get("difficulty", 1)), "prompt": task["prompt"],
            "verdict": "error", "score": 0.0, "wall_s": None, "attempts": retries + 1,
            "steps": None, "checks": [], "error": str(exc)[:2000], "started_at": started,
        }


def summarize(results: list[dict[str, Any]]) -> dict[str, Any]:
    graded = [item for item in results if isinstance(item.get("score"), (int, float))]
    scores = [float(item["score"]) for item in graded]
    durations = [item["wall_s"] for item in results if isinstance(item.get("wall_s"), (int, float))]
    verdicts: dict[str, int] = {}
    categories: dict[str, list[float]] = {}
    for item in results:
        verdict = str(item.get("verdict", "unknown"))
        verdicts[verdict] = verdicts.get(verdict, 0) + 1
        if isinstance(item.get("score"), (int, float)):
            categories.setdefault(str(item.get("category", "general")), []).append(float(item["score"]))
    return {
        "tasks": len(results), "graded_tasks": len(graded),
        "pass_rate_percent": round(100 * verdicts.get("pass", 0) / len(results), 1) if results else 0.0,
        "average_score_percent": round(100 * sum(scores) / len(scores), 1) if scores else None,
        "average_latency_s": round(sum(durations) / len(durations), 3) if durations else None,
        "verdicts": verdicts,
        "categories": {key: round(100 * sum(values) / len(values), 1) for key, values in sorted(categories.items()) if values},
    }


def write_outputs(results: list[dict[str, Any]], out_dir: Path, metadata: dict[str, Any]) -> dict[str, Any]:
    out_dir.mkdir(parents=True, exist_ok=True)
    summary = summarize(results)
    payload = {"metadata": metadata, "summary": summary, "results": results}
    (out_dir / "results.json").write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    lines = [
        "# PHONE AI PRO — Relatório do planejador", "",
        f"- Tarefas: {summary['tasks']}",
        f"- Nota média automática: {summary['average_score_percent']}%",
        f"- Taxa de aprovação integral: {summary['pass_rate_percent']}%",
        f"- Latência média: {summary['average_latency_s']} s", "",
        "| Tarefa | Categoria | Resultado | Nota | Tempo |",
        "|---|---|---:|---:|---:|",
    ]
    for item in results:
        score = "—" if item["score"] is None else f"{100 * item['score']:.0f}%"
        elapsed = "—" if item["wall_s"] is None else f"{item['wall_s']:.3f}s"
        lines.append(f"| {item['id']} | {item['category']} | {item['verdict']} | {score} | {elapsed} |")
    for item in results:
        lines += ["", f"## {item['id']} — {item['verdict']}", "", f"Prompt: {item['prompt']}", ""]
        if item.get("steps") is not None:
            lines += ["Resposta:", json.dumps(item["steps"], ensure_ascii=False, indent=2), ""]
        for check in item.get("checks", []):
            lines.append(f"- {'OK' if check['ok'] else 'FALHOU'}: {check['name']}")
        if item.get("error"):
            lines += ["", f"Erro: {item['error']}"]
    (out_dir / "report.md").write_text("\n".join(lines) + "\n", encoding="utf-8")
    return summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Benchmark independente da API do PHONE AI PRO.")
    parser.add_argument("--api-url", default=os.environ.get("PHONE_AI_PRO_API_URL", "http://127.0.0.1:8000"))
    parser.add_argument("--provider", choices=["gemini", "openrouter"], default=os.environ.get("PHONE_AI_PRO_PROVIDER", "openrouter"))
    parser.add_argument("--suite", type=Path, default=DEFAULT_TASKS)
    parser.add_argument("--ids", nargs="*")
    parser.add_argument("--category")
    parser.add_argument("--out", type=Path)
    parser.add_argument("--timeout", type=float, default=60.0)
    parser.add_argument("--retries", type=int, default=2)
    parser.add_argument("--validate-only", action="store_true", help="validar o JSON sem chamar a API")
    parser.add_argument("--fail-fast", action="store_true")
    args = parser.parse_args(argv)
    try:
        tasks = load_tasks(args.suite)
        if args.validate_only:
            print(f"Suite válida: {len(tasks)} tarefas em {args.suite}")
            return 0
        if args.timeout <= 0 or args.retries < 0:
            raise BenchmarkError("--timeout precisa ser positivo e --retries não pode ser negativo.")
        base_url = normalize_base_url(args.api_url)
        selected = [task for task in tasks if (not args.ids or task["id"] in args.ids)
                    and (not args.category or task.get("category") == args.category)]
        if args.ids:
            missing = sorted(set(args.ids) - {task["id"] for task in selected})
            if missing:
                raise BenchmarkError("IDs não encontrados ou fora do filtro: " + ", ".join(missing))
        if not selected:
            raise BenchmarkError("Nenhuma tarefa corresponde aos filtros informados.")
        health = health_check(base_url, args.timeout)
        stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
        out_dir = args.out or ROOT / "results" / stamp
        metadata = {
            "runner": "PHONE AI PRO standalone benchmark", "api_url": base_url,
            "provider": args.provider, "suite": str(args.suite),
            "started_at": dt.datetime.now(dt.timezone.utc).isoformat(), "health": health,
        }
        results: list[dict[str, Any]] = []
        for index, task in enumerate(selected, 1):
            print(f"[{index}/{len(selected)}] {task['id']} — {task['prompt']}")
            result = run_task(base_url, task, args.provider, args.timeout, args.retries)
            results.append(result)
            print(f"  {result['verdict']} · {result['wall_s']}s" if result["wall_s"] is not None else f"  erro: {result['error']}")
            write_outputs(results, out_dir, metadata)
            if args.fail_fast and result["verdict"] == "error":
                break
        summary = write_outputs(results, out_dir, metadata)
        print(json.dumps(summary, ensure_ascii=False, indent=2))
        print(f"Relatório: {out_dir / 'report.md'}")
        return 1 if any(item["verdict"] in {"error", "invalid", "fail"} for item in results) else 0
    except BenchmarkError as exc:
        print(f"ERRO: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
