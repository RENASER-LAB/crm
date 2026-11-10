-- Calificación y Seguimiento de interesados (specs/031-calificacion-seguimiento). No editar una vez aplicada.
--
-- Solo aditiva y portable a H2: sin índices parciales ni jsonb; las listas van como texto JSON. La clave de todo es el
-- interesado de la landing (V54, «interesado_landing»): hay un puntaje, un caso y, a lo sumo, un resultado por interesado.

-- El puntaje base (sin IA, determinista) con su desglose, y lo que la lectura de la conversación agregó.
CREATE TABLE seguimiento_puntaje (
    interesado_id  uuid PRIMARY KEY REFERENCES interesado_landing (id),
    marca_id       uuid NOT NULL REFERENCES marca (id),
    evento_id      uuid NOT NULL REFERENCES evento (id),
    puntaje_base   integer NOT NULL CONSTRAINT ck_seguimiento_puntaje_base CHECK (puntaje_base BETWEEN 0 AND 100),
    -- JSON: [{"senal":"…","puntos":n,"maximo":n}], uno por señal.
    desglose       text NOT NULL,
    -- Lo que propuso la IA, ya validado: entre -10 y 10, con su motivo. 0 si no hubo o se rechazó.
    ajuste_ia      integer NOT NULL DEFAULT 0 CONSTRAINT ck_seguimiento_puntaje_ajuste CHECK (ajuste_ia BETWEEN -10 AND 10),
    motivo_ajuste  text,
    -- JSON: [{"codigo":"quiere_pagar","frase":"…"}], solo las que el Validador dio por buenas.
    etiquetas      text NOT NULL DEFAULT '[]',
    -- SHA-256 de las señales: si no cambia, no se recalcula ni se vuelve a escribir.
    huella         varchar(64) NOT NULL,
    -- SHA-256 de todo lo que leyó la IA (señales y conversación): si no cambia, no se vuelve a llamar a la IA.
    huella_lectura varchar(64),
    calculado_en   timestamp with time zone NOT NULL,
    leido_en       timestamp with time zone
);
CREATE INDEX ix_seguimiento_puntaje_marca ON seguimiento_puntaje (marca_id, puntaje_base);
CREATE INDEX ix_seguimiento_puntaje_evento ON seguimiento_puntaje (evento_id);

-- El caso: en qué va la atención de ese interesado, el borrador y quién lo tomó. Se crea con el primer puntaje.
CREATE TABLE seguimiento_caso (
    interesado_id     uuid PRIMARY KEY REFERENCES interesado_landing (id),
    estado            text NOT NULL CONSTRAINT ck_seguimiento_caso_estado
                      CHECK (estado IN ('SIN_ANALISIS', 'BORRADOR', 'ENVIADO', 'DESCARTADO', 'BLOQUEADO')),
    -- El borrador que propuso la IA (o el texto fijo de «ya pagué») y su modalidad: TEXTO (ventana de 24 h abierta) o PLANTILLA.
    borrador          text,
    modalidad         text,
    verificar_pago    boolean NOT NULL DEFAULT false,
    evento_ofrecido_id uuid,
    -- Lo que dijo el Validador del borrador (reglas puras, sin IA).
    validacion        text,
    regla             text,
    detalle           text,
    motivo_bloqueo    text,
    -- Tomar un caso lo deja a nombre de quien lo tomó, para que dos personas no le escriban a la misma.
    tomado_por        text,
    tomado_en         timestamp with time zone,
    -- La aprobación: quién, cuándo, el texto final exacto y la huella de (texto, destinatario, evento).
    decidido_por      text,
    decidido_en       timestamp with time zone,
    texto_final       text,
    huella_aprobada   varchar(64),
    -- Lo último que pasó al enviar: PLANTILLA, MENSAJE, OMITIDO_YA_CONVERSA, SUPRIMIDO, RECHAZADO o NO_ENVIADO.
    envio_resultado   text,
    envio_motivo      text,
    envio_en          timestamp with time zone,
    envio_id          text,
    -- Hay una lectura pedida (botón «Analizar» o «Recalcular») que la cola aún no hizo.
    analisis_pedido_en timestamp with time zone,
    analizado_en      timestamp with time zone,
    creado_en         timestamp with time zone NOT NULL,
    actualizado_en    timestamp with time zone NOT NULL
);
CREATE INDEX ix_seguimiento_caso_estado ON seguimiento_caso (estado);
CREATE INDEX ix_seguimiento_caso_pedido ON seguimiento_caso (analisis_pedido_en);

-- Los comentarios de «Recalcular con comentario»: quedan en la bitácora aunque se recalcule muchas veces.
CREATE TABLE seguimiento_comentario (
    id            uuid PRIMARY KEY,
    interesado_id uuid NOT NULL REFERENCES interesado_landing (id),
    autor         text NOT NULL,
    texto         text NOT NULL,
    creado_en     timestamp with time zone NOT NULL
);
CREATE INDEX ix_seguimiento_comentario_interesado ON seguimiento_comentario (interesado_id, creado_en);

-- Cada llamada a la IA: costo y tokens, para los topes de gasto de la spec 028 (nunca el texto de la conversación).
CREATE TABLE seguimiento_lectura (
    id             uuid PRIMARY KEY,
    interesado_id  uuid NOT NULL REFERENCES interesado_landing (id),
    proveedor      text NOT NULL,
    modelo         text,
    tokens_entrada integer,
    tokens_salida  integer,
    costo_usd      numeric(12, 6) NOT NULL DEFAULT 0,
    validacion     text NOT NULL,
    regla          text NOT NULL,
    creada_en      timestamp with time zone NOT NULL
);
CREATE INDEX ix_seguimiento_lectura_creada ON seguimiento_lectura (creada_en);

-- Aprendizaje (FR-017): el puntaje y las etiquetas que tenía el interesado junto con lo que pasó de verdad.
CREATE TABLE seguimiento_resultado (
    interesado_id uuid PRIMARY KEY REFERENCES interesado_landing (id),
    marca_id      uuid NOT NULL REFERENCES marca (id),
    puntaje_base  integer NOT NULL,
    ajuste_ia     integer NOT NULL,
    etiquetas     text NOT NULL,
    -- INSCRITO, PAGO o ASISTIO: el más avanzado que alcanzó.
    resultado     text NOT NULL CONSTRAINT ck_seguimiento_resultado CHECK (resultado IN ('INSCRITO', 'PAGO', 'ASISTIO')),
    registrado_en timestamp with time zone NOT NULL
);
CREATE INDEX ix_seguimiento_resultado_marca ON seguimiento_resultado (marca_id, puntaje_base);
