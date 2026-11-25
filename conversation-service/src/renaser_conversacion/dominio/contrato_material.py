"""Reglas del audio por enlace (spec 040, C6, FR-14).

WhatsApp admite `audio` por enlace, pero sin pie ni nombre de archivo, y una plantilla no lleva audio en su
cabecera. Son las únicas reglas nuevas del medio: imagen, video y documento siguen validándose como antes.
"""

TIPOS = ("image", "video", "document", "audio")


def validar_audio(
    kind: str, filename: str | None, caption: str | None = None, cabecera: bool = False
) -> None:
    """Falla con ValueError si un `audio` trae nombre, pie o va de cabecera de plantilla."""
    if kind != "audio":
        return
    if filename is not None:
        raise ValueError("Un audio no lleva nombre de archivo")
    if caption is not None:
        raise ValueError("Un audio no lleva pie")
    if cabecera:
        raise ValueError("Una plantilla no lleva un audio en su cabecera")
