-- Aprendizaje (spec 043, R25 a R28). Solo agrega: sin filas ni interruptores, el CRM se comporta como antes.
-- Corre igual en H2 y Postgres (sin índices parciales ni jsonb). No editar una vez aplicada.
-- Interruptores por marca (todo apagado, FR-06, FR-22, FR-34)
CREATE TABLE coach_marca (
  marca_id uuid PRIMARY KEY REFERENCES marca (id),
  califica boolean NOT NULL DEFAULT false, informe boolean NOT NULL DEFAULT false,
  actualizada_en timestamp with time zone NOT NULL, actualizada_por text);

-- R25 · el experimento y la medición de cada envío (FR-10 a FR-15)
CREATE TABLE experimento (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id), campana_id uuid REFERENCES campana (id),
  clave text NOT NULL,                                          -- la que manda el bot: cambia si cambia el texto de una variante
  flujo text NOT NULL, paso text NOT NULL,                      -- dónde vive: id del flujo e índice del paso dentro de sus pasos
  variante_a text NOT NULL, variante_b text NOT NULL,           -- textos, para el panel
  estado text NOT NULL CHECK (estado IN ('EN_CURSO','GANADORA','SIN_DIFERENCIA','ARCHIVADO')),
  ganadora smallint CHECK (ganadora IN (0, 1)),
  creado_en timestamp with time zone NOT NULL, cerrado_en timestamp with time zone,
  CONSTRAINT uq_experimento_clave UNIQUE (clave));
CREATE TABLE experimento_envio (
  id uuid PRIMARY KEY, experimento_id uuid NOT NULL REFERENCES experimento (id),
  telefono_normalizado text NOT NULL, variante smallint NOT NULL CHECK (variante IN (0, 1)),
  enviado_en timestamp with time zone NOT NULL,
  etapa_al_enviar text NOT NULL, etapa_a_48h text, avanzo boolean,    -- NULL = todavía no pasaron 48 h
  medido_en timestamp with time zone,
  CONSTRAINT uq_experimento_envio UNIQUE (experimento_id, telefono_normalizado));
CREATE INDEX ix_experimento_envio_pendiente ON experimento_envio (medido_en, enviado_en);

-- R26 · el informe semanal y sus 3 cambios exactos (FR-17 a FR-21, FR-25)
CREATE TABLE coach_informe (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  desde date NOT NULL, hasta date NOT NULL CHECK (hasta >= desde),
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','EN_CURSO','LISTO','SIN_MODELO','FALLIDO','PAUSADO_POR_TOPE')),
  motivo text,                                                  -- por qué no salió con cambios, dicho para personas
  contexto text NOT NULL, huella varchar(64) NOT NULL,          -- las cifras que armó el CRM (JSON) y su SHA-256
  resumen text, proveedor text, modelo text, tokens_entrada integer, tokens_salida integer,
  costo_usd numeric(12, 6) NOT NULL DEFAULT 0,
  creado_en timestamp with time zone NOT NULL, actualizado_en timestamp with time zone NOT NULL,
  visto_en timestamp with time zone,                            -- NULL = nadie lo abrió todavía (la insignia «nuevo» de la consola, A-08)
  CONSTRAINT uq_coach_informe UNIQUE (marca_id, desde, huella));
CREATE TABLE coach_cambio (
  id uuid PRIMARY KEY, informe_id uuid NOT NULL REFERENCES coach_informe (id),
  orden smallint NOT NULL CHECK (orden BETWEEN 1 AND 3),
  tipo text NOT NULL,                                           -- sin CHECK a propósito (regla de la 032): un tipo inventado queda BLOQUEADO
  objetivo text,                                                -- documento o experimento al que apunta
  titulo text NOT NULL CHECK (char_length(titulo) <= 120),
  antes text, despues text NOT NULL,                            -- texto exacto
  dato_cifra text, dato_valor numeric(18, 4), resultado_esperado text NOT NULL,
  validacion text NOT NULL CHECK (validacion IN ('AUTOMATICO','REVISION','BLOQUEADO')), regla text NOT NULL, detalle text,
  estado text NOT NULL CHECK (estado IN ('PENDIENTE','APLICADO','DESCARTADO','REVERTIDO')),
  version_base integer,                                         -- la versión vigente cuando se generó (control de concurrencia)
  version_creada integer, version_previa integer,               -- lo que nació al aprobar y a lo que se vuelve al revertir
  decidido_por text, decidido_en timestamp with time zone, revertido_por text, revertido_en timestamp with time zone,
  CONSTRAINT uq_coach_cambio UNIQUE (informe_id, orden));

-- R27 · historial de los documentos del segundo cerebro (FR-24)
CREATE TABLE conocimiento_doc_version (
  id uuid PRIMARY KEY, doc_id uuid NOT NULL REFERENCES conocimiento_doc (id),
  version integer NOT NULL CHECK (version >= 1),
  titulo text NOT NULL, texto text NOT NULL, palabras text ARRAY NOT NULL, siempre boolean NOT NULL, activo boolean NOT NULL,
  restaurada_de integer, creada_por text NOT NULL, creada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_conocimiento_doc_version UNIQUE (doc_id, version));

-- R28 · el gasto de anuncios (FR-30, FR-31). La clave natural impide contar dos veces el mismo día. «variante_clave» es el centinela
-- 00000000-... cuando el gasto es de toda la campaña: con NULL la clave única no protege nada (NULL <> NULL) y H2 no tiene índices parciales.
CREATE TABLE anuncio_gasto (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  campana_id uuid NOT NULL REFERENCES campana (id), variante_id uuid REFERENCES campana_variante (id),
  variante_clave uuid NOT NULL DEFAULT '00000000-0000-0000-0000-000000000000',
  cuenta_anuncios_id uuid REFERENCES cuenta_anuncios (id),
  dia date NOT NULL, monto numeric(12, 2) NOT NULL CHECK (monto >= 0), moneda char(3) NOT NULL DEFAULT 'PEN',
  origen text NOT NULL CHECK (origen IN ('MANUAL','META')),
  cargado_por text, cargado_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_anuncio_gasto UNIQUE (campana_id, variante_clave, dia, origen));
CREATE INDEX ix_anuncio_gasto_campana ON anuncio_gasto (campana_id, dia);
