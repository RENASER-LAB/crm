def publicaciones(conn, ambito: str) -> list[dict]:
    return conn.execute(
        """SELECT * FROM (
        SELECT DISTINCT ON(fuente,entidad_externa) * FROM publicacion WHERE ambito=%s
        ORDER BY fuente,entidad_externa,revision DESC) p
        WHERE NOT retirada AND published_at<=now() AND (valid_until IS NULL OR valid_until>now())""",
        (ambito,),
    ).fetchall()
