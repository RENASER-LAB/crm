-- Automatizaciones de redes (specs/014-redes-automatizaciones, data-model.md). No editar una vez aplicada.
--
-- Solo aditiva: tablas nuevas, ninguna columna ni dato existente cambia. Tipos que también acepta H2 (los tests
-- corren esto sobre H2): jsonb va como «text» con el JSON dentro y las listas como «text ARRAY».
--
-- El CRM es el autor del catálogo (cuentas y reglas) que lee el portero; el portero devuelve contactos y agregados.
-- La credencial de cada cuenta se guarda cifrada (AES-GCM) y nunca en claro. La auditoría va a la tabla común
-- «auditoria» con las acciones RED_CUENTA_*, RED_REGLA_* y RED_VINCULO_*.

CREATE TABLE red_cuenta (
    id                 uuid PRIMARY KEY,
    -- INSTAGRAM | FACEBOOK (Página, con Messenger) | TIKTOK (solo estado de acceso)
    red                text NOT NULL CHECK (red IN ('INSTAGRAM', 'FACEBOOK', 'TIKTOK')),
    id_externo         text NOT NULL,
    usuario            text NOT NULL,
    -- ACTIVA | PAUSADA | LIMITADA | REQUIERE_RECONEXION. PAUSADA = apagada por el equipo (activa=false).
    estado             text NOT NULL DEFAULT 'PAUSADA'
        CHECK (estado IN ('ACTIVA', 'PAUSADA', 'LIMITADA', 'REQUIERE_RECONEXION')),
    credencial_cifrada text,  -- AES-GCM en base64, como las de TikTok
    kid                text,
    vence_en           timestamp with time zone,
    webhook_suscrito   boolean NOT NULL DEFAULT false,
    -- {privada_h, dm_h, publica_h}: arranca al 80 % del tope de Meta.
    limites            text NOT NULL DEFAULT '{}',
    -- El interruptor por cuenta: nace apagada hasta que el equipo la enciende en la consola.
    activa             boolean NOT NULL DEFAULT false,
    sondeo             boolean NOT NULL DEFAULT false,
    -- Sube en cada cambio; el catálogo publica el vigente.
    revision           bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    -- Última verificación horaria de salud del token.
    salud_verificada_en timestamp with time zone,
    ultimo_error       text,
    tombstone          boolean NOT NULL DEFAULT false,
    created_at         timestamp with time zone NOT NULL,
    updated_at         timestamp with time zone NOT NULL,
    CONSTRAINT uq_red_cuenta UNIQUE (red, id_externo)
);

CREATE TABLE red_regla (
    id                  uuid PRIMARY KEY,
    -- NULL = vale para todas las cuentas de la red.
    cuenta_id           uuid REFERENCES red_cuenta (id),
    alcance             text NOT NULL CHECK (alcance IN ('PUBLICACION', 'TODAS', 'PROXIMO', 'ANUNCIO')),
    publicacion_externa text,
    publicacion_titulo  text,
    disparador          text NOT NULL,
    parametros          text NOT NULL DEFAULT '{}',
    acciones            text NOT NULL DEFAULT '[]',
    prioridad           integer NOT NULL DEFAULT 100,
    campana_id          uuid REFERENCES campana (id),
    etiqueta            text,
    activa              boolean NOT NULL DEFAULT false,
    version             bigint NOT NULL DEFAULT 1 CHECK (version >= 1),
    revision            bigint NOT NULL DEFAULT 1 CHECK (revision >= 1),
    vigente_desde       timestamp with time zone,
    vigente_hasta       timestamp with time zone,
    tombstone           boolean NOT NULL DEFAULT false,
    creado_por          text NOT NULL,
    created_at          timestamp with time zone NOT NULL,
    updated_at          timestamp with time zone NOT NULL
);
CREATE INDEX ix_red_regla_cuenta ON red_regla (cuenta_id, activa);

-- Respuestas públicas aprobadas (a lo más 10 por regla; el portero elige una por código).
CREATE TABLE red_regla_variacion (
    regla_id uuid NOT NULL REFERENCES red_regla (id),
    orden    integer NOT NULL,
    texto    text NOT NULL CHECK (char_length(texto) BETWEEN 1 AND 500),
    PRIMARY KEY (regla_id, orden)
);

-- Persona de una red. Sin teléfono hasta el vínculo (código de un solo uso llegado por WhatsApp); el id de la
-- red se guarda como hash.
CREATE TABLE contacto_red (
    id                   uuid PRIMARY KEY,
    red                  text NOT NULL,
    cuenta_id            uuid NOT NULL REFERENCES red_cuenta (id),
    id_externo_hash      text NOT NULL,
    usuario              text,
    campana_id           uuid REFERENCES campana (id),
    regla_id             uuid REFERENCES red_regla (id),
    publicacion_externa  text,
    etiquetas            text ARRAY NOT NULL,
    telefono_normalizado text,
    metodo_vinculo       text,
    evidence_hash        text,
    vinculado_en         timestamp with time zone,
    revocado_en          timestamp with time zone,
    revocado_motivo      text,
    -- Unión por teléfono verificado (cierre de la 014): la ficha creada por una red que luego se vincula a un
    -- teléfono que ya tenía otra ficha de red queda «unida a» esa; no se borra nada y se puede deshacer.
    unida_a              uuid REFERENCES contacto_red (id),
    unida_en             timestamp with time zone,
    primera_vez          timestamp with time zone NOT NULL,
    ultima_vez           timestamp with time zone NOT NULL,
    CONSTRAINT uq_contacto_red UNIQUE (red, cuenta_id, id_externo_hash)
);
CREATE INDEX ix_contacto_red_telefono ON contacto_red (telefono_normalizado);

-- Agregado diario del portero por publicación y regla (embudo).
CREATE TABLE red_embudo_dia (
    fecha               date NOT NULL,
    cuenta_id           uuid NOT NULL REFERENCES red_cuenta (id),
    publicacion_externa text NOT NULL,
    regla_id            uuid NOT NULL,
    etapa               text NOT NULL,
    personas            integer NOT NULL CHECK (personas >= 0),
    PRIMARY KEY (fecha, cuenta_id, publicacion_externa, regla_id, etapa)
);

-- Últimas interacciones con su motivo, para «Registro» sin consultar al portero (límite por cuenta).
CREATE TABLE red_interaccion_resumen (
    id                  uuid PRIMARY KEY,
    cuenta_id           uuid NOT NULL REFERENCES red_cuenta (id),
    regla_id            uuid,
    publicacion_externa text,
    tipo                text NOT NULL,
    resultado           text NOT NULL,
    motivo              text,
    texto               text,
    -- Usuario público de quien escribió (nunca el nombre real) y cómo va cada pierna de la respuesta.
    usuario             text,
    pierna_publica      text,
    pierna_privada      text,
    ocurrio_en          timestamp with time zone NOT NULL
);
CREATE INDEX ix_red_interaccion_cuenta ON red_interaccion_resumen (cuenta_id, ocurrio_en);
