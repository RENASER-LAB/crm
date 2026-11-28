-- Agente con IA (spec 041). Solo agrega: nada de lo cargado cambia; sin filas, la marca no tiene agente.
-- Corre igual en H2 y Postgres (sin índices parciales ni NULLS NOT DISTINCT).
-- R10 · instrucciones del agente por marca, versionadas (FR-07, FR-08, FR-09)
CREATE TABLE marca_agente_version (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  version integer NOT NULL CHECK (version >= 1),
  instrucciones text NOT NULL CHECK (char_length(instrucciones) <= 12000),
  textos text NOT NULL,                       -- JSON: {"es_asistente":"…","pase_humano":"…","sin_dato":"…","captura_recibida":"…","respaldo":"…"}
  restaurada_de integer,                      -- si se creó al «volver a la versión N»
  creada_por text NOT NULL, creada_en timestamp with time zone NOT NULL,
  CONSTRAINT uq_marca_agente_version UNIQUE (marca_id, version));
ALTER TABLE marca ADD COLUMN agente_version integer;     -- la vigente; NULL = la marca no tiene agente (FR-01)
-- R10 · documentos del segundo cerebro (FR-10)
CREATE TABLE conocimiento_doc (
  id uuid PRIMARY KEY, marca_id uuid NOT NULL REFERENCES marca (id),
  tipo text NOT NULL CHECK (tipo IN ('CEREBRO','OBJECION')),
  titulo text NOT NULL CHECK (char_length(titulo) BETWEEN 1 AND 120),
  texto text NOT NULL CHECK (char_length(texto) BETWEEN 1 AND 4000),
  palabras text ARRAY NOT NULL CHECK (cardinality(palabras) <= 20),
  siempre boolean NOT NULL DEFAULT false, activo boolean NOT NULL DEFAULT true,
  revision integer NOT NULL DEFAULT 1,        -- sube en cada cambio: el bot reconoce el documento nuevo (como conocimiento_faq)
  creada_en timestamp with time zone NOT NULL, actualizada_en timestamp with time zone NOT NULL);
CREATE INDEX conocimiento_doc_marca_idx ON conocimiento_doc (marca_id, activo);
-- R14 · perfil de la persona: lo que «calificar» guarda (FR-16); una fila por persona y marca
CREATE TABLE lead_calificacion (
  marca_id uuid NOT NULL REFERENCES marca (id), telefono_normalizado text NOT NULL,
  nombre text CHECK (nombre IS NULL OR char_length(nombre) <= 60),
  negocio text CHECK (negocio IS NULL OR char_length(negocio) <= 120),
  temperatura text CHECK (temperatura IS NULL OR temperatura IN ('FRIO','TIBIO','CALIENTE')),
  dolor_principal text CHECK (dolor_principal IS NULL OR char_length(dolor_principal) <= 200),
  notas text CHECK (notas IS NULL OR char_length(notas) <= 500),
  origen text NOT NULL CHECK (origen IN ('AGENTE','PANEL')), actualizada_en timestamp with time zone NOT NULL,
  PRIMARY KEY (marca_id, telefono_normalizado));
-- R14 · la cita del agente solo tras el evento (FR-37); solo lo mira el agente, el chat de la 040 sigue igual
ALTER TABLE agenda ADD COLUMN agente_solo_tras_evento boolean NOT NULL DEFAULT true;
