#!/usr/bin/env python3
"""Score and compare PHONE AI PRO standalone benchmark result directories."""
from __future__ import annotations
import argparse
import json
import sys
from pathlib import Path
from typing import Any


class ScoreError(RuntimeError):
    pass


def load_run(directory: Path) -> tuple[dict[str, Any], list[dict[str, Any]]]:
    source = directory / "results.json"
    try:
        payload = json.loads(source.read_text(encoding="utf-8"))
    except OSError as exc:
        raise ScoreError(f"Arquivo não encontrado: {source}") from exc
    except json.JSONDecodeError as exc:
        raise ScoreError(f"JSON inválido em {source}:{exc.lineno}") from exc
    if not isinstance(payload, dict) or not isinstance(payload.get("results"), list):
        raise ScoreError(f"Formato de resultados inválido: {source}")
    metadata = payload.get("metadata", {})
    results = payload["results"]
    if not all(isinstance(item, dict) and isinstance(item.get("id"), str) for item in results):
        raise ScoreError(f"Há resultados malformados em {source}")
    return metadata if isinstance(metadata, dict) else {}, results


def average(items: list[float]) -> float | None:
    return sum(items) / len(items) if items else None


def compare(directories: list[Path]) -> str:
    runs = [(directory, *load_run(directory)) for directory in directories]
    names = [str(meta.get("provider") or directory.name) for directory, meta, _ in runs]
    task_ids: list[str] = []
    for _, _, results in runs:
        for item in results:
            if item["id"] not in task_ids:
                task_ids.append(item["id"])
    lines = ["# PHONE AI PRO — Comparação de benchmarks", "",
             "| Tarefa | " + " | ".join(names) + " |",
             "|---|" + "---|" * len(names)]
    all_scores: list[list[float]] = [[] for _ in runs]
    category_scores: dict[str, list[list[float]]] = {}
    latency: list[list[float]] = [[] for _ in runs]
    for task_id in task_ids:
        cells = []
        for index, (_, _, results) in enumerate(runs):
            item = next((entry for entry in results if entry["id"] == task_id), None)
            if item is None:
                cells.append("—")
                continue
            score = item.get("score")
            if isinstance(score, (int, float)):
                percent = float(score) * 100
                all_scores[index].append(percent)
                category = str(item.get("category", "general"))
                category_scores.setdefault(category, [[] for _ in runs])[index].append(percent)
                cells.append(f"{percent:.1f}% · {item.get('verdict', 'unknown')}")
            else:
                cells.append(str(item.get("verdict", "sem nota")))
            if isinstance(item.get("wall_s"), (int, float)):
                latency[index].append(float(item["wall_s"]))
        lines.append(f"| {task_id} | " + " | ".join(cells) + " |")
    lines += ["", "| Média | " + " | ".join(
        f"**{average(values):.1f}%**" if values else "—" for values in all_scores
    ) + " |"]
    lines += ["", "## Desempenho por categoria", "", "| Categoria | " + " | ".join(names) + " |",
              "|---|" + "---|" * len(names)]
    for category, columns in sorted(category_scores.items()):
        lines.append(f"| {category} | " + " | ".join(
            f"{average(values):.1f}%" if values else "—" for values in columns
        ) + " |")
    lines += ["", "## Latência média", "", "| Métrica | " + " | ".join(names) + " |",
              "|---|" + "---|" * len(names)]
    lines.append("| Segundos por tarefa | " + " | ".join(
        f"{average(values):.3f}s" if values else "—" for values in latency
    ) + " |")
    return "\n".join(lines) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Pontuar e comparar resultados do PHONE AI PRO.")
    sub = parser.add_subparsers(dest="command", required=True)
    report = sub.add_parser("report", help="comparar uma ou mais pastas results/")
    report.add_argument("directories", nargs="+", type=Path)
    report.add_argument("--out", type=Path)
    args = parser.parse_args(argv)
    try:
        output = compare(args.directories)
        if args.out:
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_text(output, encoding="utf-8")
        print(output, end="")
        return 0
    except ScoreError as exc:
        print(f"ERRO: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
