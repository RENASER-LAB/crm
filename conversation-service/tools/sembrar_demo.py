"""Fixtures persistentes locales; nunca información comercial real."""

from renaser_conversacion.dominio.modelos import ahora, nuevo_id
from renaser_conversacion.infraestructura.migraciones import aplicar
from renaser_conversacion.infraestructura.postgres import Almacen
from renaser_conversacion.settings import Settings


def main():
    settings = Settings()
    if settings.environment != "development" or settings.channel_mode != "fake":
        raise ValueError("Solo desarrollo con canal falso")
    aplicar(settings)
    store = Almacen(settings)
    store.abrir()
    try:
        with store.conexion() as conn:
            row = conn.execute(
                """INSERT INTO cuenta_canal(id,ambito,cuenta_externa,fase)
                VALUES(%s,'renaser-demo','111','NUEVO') ON CONFLICT DO NOTHING RETURNING id""",
                (nuevo_id(),),
            ).fetchone()
            conn.execute(
                """INSERT INTO publicacion(id,ambito,fuente,entidad_externa,revision,contenido,
                published_at,approved_by) VALUES(%s,'renaser-demo','fixture','faq',1,
                '{"palabras":["horario"],"respuesta":"Horario ficticio de prueba: 09:00 a 17:00."}',
                %s,'administrador-demo') ON CONFLICT DO NOTHING""",
                (nuevo_id(), ahora()),
            )
            print(f"Cuenta ficticia: {row['id'] if row else 'ya existente'}; phone_number_id=111")
    finally:
        store.cerrar()


if __name__ == "__main__":
    main()
