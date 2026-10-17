import pytest
from specs_util import recurso_spec


@pytest.mark.parametrize("stage", ["", "Draft", "Ready", "Done"])
def test_recurso_en_cualquier_etapa(tmp_path, stage):
    resource = tmp_path / "specs" / stage / "topic/contracts/cases.json"
    resource.parent.mkdir(parents=True)
    resource.write_text("{}")
    assert recurso_spec("topic/contracts/cases.json", tmp_path) == resource


def test_recurso_ausente_o_duplicado_no_se_elige(tmp_path):
    with pytest.raises(ValueError, match="ausente o ambiguo"):
        recurso_spec("topic/spec.md", tmp_path)
    for stage in ("Draft", "Ready"):
        resource = tmp_path / "specs" / stage / "topic/spec.md"
        resource.parent.mkdir(parents=True)
        resource.write_text("# Spec")
    with pytest.raises(ValueError, match="ausente o ambiguo"):
        recurso_spec("topic/spec.md", tmp_path)
