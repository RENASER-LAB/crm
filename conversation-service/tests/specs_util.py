"""Recursos de specs, independientes de su etapa en el harness."""

from pathlib import Path


def recurso_spec(relative: str, repo: Path | None = None) -> Path:
    root = (repo or Path(__file__).resolve().parents[2]) / "specs"
    candidates = [root / stage / relative for stage in ("", "Draft", "Ready", "Done")]
    matches = [path for path in candidates if path.exists()]
    if len(matches) != 1:
        raise ValueError(f"Recurso de spec ausente o ambiguo: {relative} ({len(matches)} coincidencias)")
    return matches[0]
