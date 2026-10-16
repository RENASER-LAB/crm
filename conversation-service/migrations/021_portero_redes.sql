-- Portero de redes (spec 014). Solo aditiva: no cambia la forma de nada que ya existe.
--
-- El envío de WhatsApp sigue igual (destino_remoto NULL). Las tablas portero_* son del portero; el bot no las lee
-- (hablan por HTTP). Las credenciales NUNCA se guardan en portero_evento ni portero_interaccion.
-- Decisión del dueño (15/10): no hay piloto; modo_prueba existe pero arranca en false. La seguridad es el
-- interruptor por cuenta (estado PAUSADA) y el cupo de arranque al 80 % del tope de Meta (columna limites).

-- Un teléfono o un correo que la persona escribe en el chat de una red se guarda como dato SIN verificar: no se
-- usa para escribirle ni para unir fichas hasta que lo confirme escribiendo el código por WhatsApp.
ALTER TABLE observacion DROP CONSTRAINT campo_captado;
ALTER TABLE observacion ADD CONSTRAINT campo_captado
 CHECK(campo IN ('nombre','ciudad','interes','telefono_no_verificado','correo_no_verificado'));

-- Envíos que el bot delega al portero (Instagram/Messenger). NULL = el despachador del bot envía por WhatsApp.
ALTER TABLE envio ADD COLUMN destino_remoto text CHECK (destino_remoto IS NULL OR destino_remoto IN ('portero'));
ALTER TABLE envio ADD COLUMN contexto jsonb;

CREATE TABLE portero_cuenta (
 id uuid_v7 PRIMARY KEY, red text NOT NULL CHECK (red IN ('instagram','messenger','tiktok')),
 id_externo text NOT NULL, usuario text, cuenta_canal_id uuid_v7 REFERENCES cuenta_canal(id),
 estado text NOT NULL DEFAULT 'ACTIVA' CHECK (estado IN ('ACTIVA','PAUSADA','LIMITADA','REQUIERE_RECONEXION')),
 credencial_cifrada bytea, kid text, vence_en timestamptz, webhook_suscrito boolean NOT NULL DEFAULT false,
 capacidades jsonb NOT NULL DEFAULT '{}'::jsonb, limites jsonb NOT NULL DEFAULT '{}'::jsonb,
 modo_prueba boolean NOT NULL DEFAULT false, sondeo boolean NOT NULL DEFAULT false,
 revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
 ultimo_evento_en timestamptz, ultimo_error text, ultimo_error_en timestamptz,
 created_at timestamptz NOT NULL DEFAULT now(), UNIQUE (red, id_externo)
);

CREATE TABLE portero_regla (
 id uuid_v7 PRIMARY KEY, cuenta_id uuid_v7 REFERENCES portero_cuenta(id),
 alcance text NOT NULL CHECK (alcance IN ('PUBLICACION','TODAS','PROXIMO','ANUNCIO')),
 publicacion_externa text, disparador text NOT NULL, parametros jsonb NOT NULL DEFAULT '{}'::jsonb,
 acciones jsonb NOT NULL DEFAULT '[]'::jsonb, prioridad integer NOT NULL DEFAULT 100,
 campana_codigo text, etiqueta text, variaciones text[] NOT NULL DEFAULT '{}',
 activa boolean NOT NULL DEFAULT true, vigente_desde timestamptz, vigente_hasta timestamptz,
 version bigint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX portero_regla_cuenta_idx ON portero_regla (cuenta_id, activa);

CREATE TABLE portero_evento (
 id uuid_v7 PRIMARY KEY, cuenta_id uuid_v7 REFERENCES portero_cuenta(id), id_externo text NOT NULL,
 tipo text NOT NULL, payload jsonb NOT NULL DEFAULT '{}'::jsonb,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','PROCESADO','FALLIDO')),
 error text, recibido_en timestamptz NOT NULL DEFAULT now(), UNIQUE (cuenta_id, id_externo, tipo)
);
CREATE INDEX portero_evento_pendiente_idx ON portero_evento (recibido_en) WHERE estado = 'PENDIENTE';

CREATE TABLE portero_interaccion (
 id uuid_v7 PRIMARY KEY, cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id),
 regla_id uuid_v7 REFERENCES portero_regla(id), persona_externa text NOT NULL, tipo text NOT NULL,
 id_externo text NOT NULL, publicacion_externa text, texto text CHECK (texto IS NULL OR length(texto) <= 500),
 usuario text,  -- usuario público de quien escribió (nunca el nombre real); lo ve el «Registro» de la consola
 resultado text NOT NULL CHECK (resultado IN ('COINCIDIO','NO_COINCIDIO','IGNORADO','DERIVADO')),
 motivo text,
 pierna_publica text NOT NULL DEFAULT 'NA' CHECK (pierna_publica IN ('NA','PENDIENTE','ENVIADA','FALLIDA','INCIERTA','SALTADA','VENCIDA')),
 pierna_privada text NOT NULL DEFAULT 'NA' CHECK (pierna_privada IN ('NA','PENDIENTE','ENVIADA','FALLIDA','INCIERTA','SALTADA','VENCIDA')),
 envio_publico_id uuid, envio_bot_id uuid, creado_en timestamptz NOT NULL DEFAULT now(),
 UNIQUE (cuenta_id, id_externo, regla_id)
);
-- Un comentario recibe a lo sumo una respuesta privada, aunque coincidan varias reglas.
CREATE UNIQUE INDEX portero_interaccion_una_privada_uk ON portero_interaccion (cuenta_id, id_externo)
 WHERE tipo = 'COMENTARIO' AND pierna_privada NOT IN ('NA','SALTADA');
CREATE INDEX portero_interaccion_persona_idx ON portero_interaccion (cuenta_id, persona_externa, creado_en);

CREATE TABLE portero_envio (
 id uuid PRIMARY KEY, cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id),
 clase text NOT NULL CHECK (clase IN ('PRIVADA','DM','PUBLICA')), cuerpo jsonb NOT NULL,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','DESPACHANDO','ENTREGADO','RECHAZADO','INCIERTO')),
 intentos integer NOT NULL DEFAULT 0, no_antes_de timestamptz NOT NULL DEFAULT now(),
 prioridad integer NOT NULL DEFAULT 100, resultado jsonb, lease_until timestamptz,
 created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX portero_envio_cola_idx ON portero_envio (cuenta_id, prioridad, no_antes_de) WHERE estado = 'PENDIENTE';

CREATE TABLE portero_cupo (
 cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id), clase text NOT NULL,
 ventana timestamptz NOT NULL, usados integer NOT NULL DEFAULT 0 CHECK (usados >= 0),
 tope integer NOT NULL CHECK (tope >= 0), PRIMARY KEY (cuenta_id, clase, ventana)
);

CREATE TABLE portero_vinculo_token (
 id uuid_v7 PRIMARY KEY, persona_externa text NOT NULL, cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id),
 token_hash text NOT NULL UNIQUE, expira_en timestamptz NOT NULL, usado_en timestamptz,
 -- Confirmación (A.3): el teléfono que presentó el código y la hora en que se le preguntó «¿Eres @usuario?».
 pendiente_telefono text, pendiente_en timestamptz, pregunta_en timestamptz,
 revocado_en timestamptz  -- la persona respondió NO al aviso de vínculo en la red
);

CREATE TABLE portero_embudo_dia (
 fecha date NOT NULL, cuenta_id uuid_v7 NOT NULL REFERENCES portero_cuenta(id),
 publicacion_externa text NOT NULL DEFAULT '', regla_id uuid NOT NULL, etapa text NOT NULL,
 personas integer NOT NULL DEFAULT 0 CHECK (personas >= 0),
 PRIMARY KEY (fecha, cuenta_id, publicacion_externa, regla_id, etapa)
);

CREATE TABLE portero_sobre (
 id uuid_v7 PRIMARY KEY, tipo text NOT NULL, cuerpo jsonb NOT NULL,
 estado text NOT NULL DEFAULT 'PENDIENTE' CHECK (estado IN ('PENDIENTE','ENVIADO','FALLIDO')),
 reintentos integer NOT NULL DEFAULT 0, created_at timestamptz NOT NULL DEFAULT now()
);
