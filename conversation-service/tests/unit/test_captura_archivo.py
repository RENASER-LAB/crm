"""B-08 (spec 042, FR-25): qué archivo de captura se guarda: imagen o PDF de a lo más 5 MiB, por sus bytes."""

from renaser_conversacion.dominio.captura_pago import MAX_CAPTURA, archivo_de_captura

JPEG = b"\xff\xd8\xff\xe0" + b"0" * 100
PNG = b"\x89PNG\r\n\x1a\n" + b"0" * 100
WEBP = b"RIFF\x10\x00\x00\x00WEBPVP8 " + b"0" * 100
PDF = b"%PDF-1.7\n" + b"0" * 100


def test_imagenes_y_pdf_validos_se_aceptan_por_sus_bytes():
    assert archivo_de_captura("image/jpeg", JPEG) == "image/jpeg"
    assert archivo_de_captura("image/png", PNG) == "image/png"
    assert archivo_de_captura("image/webp", WEBP) == "image/webp"
    assert archivo_de_captura("application/pdf", PDF) == "application/pdf"


def test_el_mime_declarado_no_basta_ni_se_acepta_lo_demas():
    assert archivo_de_captura("image/jpeg", PNG) is None  # dice una cosa, es otra
    assert archivo_de_captura("image/jpeg", b"<html>no soy imagen</html>") is None
    assert archivo_de_captura("application/msword", b"\xd0\xcf\x11\xe0" + b"0" * 100) is None
    assert archivo_de_captura(None, JPEG) is None
    assert archivo_de_captura("image/jpeg", b"") is None


def test_el_tope_es_5_mib():
    assert MAX_CAPTURA == 5 * 1024 * 1024
    assert archivo_de_captura("image/jpeg", JPEG + b"0" * MAX_CAPTURA) is None
