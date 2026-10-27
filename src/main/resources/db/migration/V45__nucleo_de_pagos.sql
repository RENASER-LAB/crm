-- Núcleo de pagos con proveedor intercambiable (specs/018-pagos-nucleo). No editar una vez aplicada.
--
-- Solo aditiva, salvo el CHECK de la campaña de pago, que se reemplaza para permitir «Cobro del CRM» sin enlace.
-- Portable a H2 (pruebas): sin jsonb ni índices parciales. «Una sola activa» y «una sola pendiente» se garantizan
-- con una columna que vale NULL o una marca y un UNIQUE (varios NULL están permitidos en PostgreSQL y en H2).

-- La cuenta de la empresa con la que se cobra en una pasarela. Historial: la anterior queda con vigente_hasta.
CREATE TABLE cuenta_cobro (
    id                      uuid PRIMARY KEY,
    -- Código del adaptador (SIMULADOR, NIUBIZ, …): lo resuelve RegistroProveedores.
    proveedor               text NOT NULL,
    alias                   text NOT NULL CHECK (char_length(alias) BETWEEN 2 AND 80),
    -- El NOMBRE del secreto con las credenciales (variable de entorno o parámetro), nunca su valor.
    referencia_credenciales text NOT NULL,
    -- A qué cuenta bancaria abona la pasarela, solo para mostrarlo.
    datos_abono             text,
    vigente_desde           timestamp with time zone NOT NULL,
    vigente_hasta           timestamp with time zone,
    -- 1 en la activa, NULL en las retiradas: el UNIQUE deja una sola activa.
    unica_activa            smallint UNIQUE CHECK (unica_activa = 1),
    CHECK ((vigente_hasta IS NULL) = (unica_activa IS NOT NULL))
);

-- Lo que una persona debe por una campaña. Montos en numeric(12,2): nunca coma flotante.
CREATE TABLE orden_pago (
    id                   uuid PRIMARY KEY,
    codigo               text NOT NULL UNIQUE,
    asistente_id         uuid NOT NULL REFERENCES asistente (id),
    campana_id           uuid NOT NULL REFERENCES campana (id),
    evento_id            uuid NOT NULL REFERENCES evento (id),
    cuenta_cobro_id      uuid NOT NULL REFERENCES cuenta_cobro (id),
    proveedor            text NOT NULL,
    monto                numeric(12, 2) NOT NULL CHECK (monto > 0),
    moneda               char(3) NOT NULL,
    estado               text NOT NULL CHECK (estado IN ('PENDIENTE', 'PAGADA', 'VENCIDA', 'ANULADA', 'REEMBOLSADA')),
    clave_idempotencia   text NOT NULL,
    creada_en            timestamp with time zone NOT NULL,
    vence_en             timestamp with time zone NOT NULL,
    referencia_proveedor text,
    instruccion_tipo     text CHECK (instruccion_tipo IN ('CODIGO', 'QR', 'ENLACE')),
    instruccion_valor    text,
    instruccion_texto    text,
    pagada_en            timestamp with time zone,
    medio                text,
    numero_operacion     text,
    -- Para la boleta o la factura, si la persona los da (DNI, CE o RUC).
    doc_tipo             text CHECK (doc_tipo IN ('DNI', 'CE', 'RUC')),
    doc_numero           text,
    razon_social         text,
    -- asistente:campaña mientras está PENDIENTE, NULL después: una sola pendiente por persona y campaña.
    pendiente_clave      text UNIQUE,
    actualizada_en       timestamp with time zone NOT NULL,
    CONSTRAINT uq_orden_referencia UNIQUE (proveedor, referencia_proveedor)
);
CREATE INDEX ix_orden_pago_estado ON orden_pago (estado, creada_en);
CREATE INDEX ix_orden_pago_asistente ON orden_pago (asistente_id);

-- Cada aviso tal como llegó, antes de procesarlo: los repetidos se reconocen por (proveedor, id_aviso).
CREATE TABLE aviso_pago (
    id              uuid PRIMARY KEY,
    proveedor       text NOT NULL,
    cuenta_cobro_id uuid REFERENCES cuenta_cobro (id),
    id_aviso        text NOT NULL,
    cuerpo          text NOT NULL,
    resultado       text,
    orden_id        uuid REFERENCES orden_pago (id),
    recibido_en     timestamp with time zone NOT NULL,
    CONSTRAINT uq_aviso_pago UNIQUE (proveedor, id_aviso)
);

-- Cómo cobra una campaña de pago: con un enlace de afuera (Hotmart u otro, como hasta ahora) o con el CRM.
ALTER TABLE campana ADD COLUMN modo_cobro text NOT NULL DEFAULT 'ENLACE_EXTERNO'
    CONSTRAINT ck_campana_modo_cobro CHECK (modo_cobro IN ('ENLACE_EXTERNO', 'CRM'));
-- Una campaña de pago siempre dice cuánto cuesta; el enlace solo hace falta si se cobra afuera.
ALTER TABLE campana DROP CONSTRAINT ck_campana_pago;
ALTER TABLE campana ADD CONSTRAINT ck_campana_pago
    CHECK (acceso <> 'PAGO' OR (precio IS NOT NULL AND precio > 0
                                AND (modo_cobro = 'CRM' OR enlace_pago IS NOT NULL)));
