-- Pagos con Hotmart (specs/009-pagos-hotmart): las compras que avisa el webhook de Hotmart, los avisos ya
-- procesados y qué producto de Hotmart corresponde a qué evento. No editar una vez aplicada.
--
-- Solo aditiva: tres tablas nuevas; ninguna tabla ni restricción existente cambia. Tipos que también acepta
-- H2, porque los tests corren esto sobre H2.

-- Una compra de Hotmart, por transacción (data.purchase.transaction). Guarda solo lo que el CRM usa: ni el
-- documento ni la dirección del comprador, que Hotmart también manda.
CREATE TABLE compra_hotmart (
    id                   uuid PRIMARY KEY,
    -- HP… de Hotmart: un aviso repetido o tardío de la misma compra actualiza esta fila.
    transaccion          text NOT NULL UNIQUE,
    -- APROBADA, PENDIENTE, CANCELADA, REEMBOLSADA, CONTRACARGO, EN_DISPUTA o VENCIDA.
    estado               text NOT NULL,
    -- El último aviso aplicado (PURCHASE_APPROVED…) y cuándo lo creó Hotmart: uno más viejo no lo pisa.
    ultimo_aviso         text NOT NULL,
    ultimo_aviso_en      timestamp with time zone NOT NULL,
    -- NULL si no se pudo saber de qué evento es (sin src y con un producto que no está en hotmart_producto).
    evento_id            uuid REFERENCES evento(id),
    -- NULL si no se pudo asociar a nadie (por ejemplo, sin teléfono y con un correo que no está inscrito).
    asistente_id         uuid REFERENCES asistente(id),
    producto_id          text,
    oferta               text,
    monto                numeric(12, 2),
    moneda               text,
    comprador_nombre     text,
    comprador_email      text,
    telefono_normalizado text,
    -- purchase.origin: src es el slug del evento que pone la landing; sck, la página y la campaña.
    src                  text,
    sck                  text,
    creado_en            timestamp with time zone NOT NULL,
    actualizado_en       timestamp with time zone NOT NULL
);

CREATE INDEX ix_compra_hotmart_asistente ON compra_hotmart (asistente_id);
CREATE INDEX ix_compra_hotmart_evento ON compra_hotmart (evento_id);

-- Los avisos ya procesados, por su id (el «id» de la notificación): Hotmart reintenta y puede repetir.
CREATE TABLE hotmart_aviso (
    id           text PRIMARY KEY,
    transaccion  text,
    aviso        text NOT NULL,
    recibido_en  timestamp with time zone NOT NULL
);

-- Qué producto de Hotmart es de qué evento, para las compras que llegan sin src (alguien compartió el link
-- del checkout sin pasar por la landing). Se llena a mano (SQL) mientras no haya pantalla.
CREATE TABLE hotmart_producto (
    producto_id  text PRIMARY KEY,
    evento_id    uuid NOT NULL REFERENCES evento(id),
    creado_en    timestamp with time zone NOT NULL
);
