-- Agentes por marca (specs/032-agentes-por-marca): las propuestas para atraer más gente, la tarea que nace al aprobarlas y
-- su medición a los 7 y 14 días. No editar una vez aplicada.
--
-- Solo aditiva y portable a H2 (sin índices parciales ni jsonb). V60 (Java) ya pasó el alcance PROYECTO a MARCA.

-- Una propuesta de mejora: lo que el Analista sugiere para atraer más gente, con el dato del CRM que la respalda. Cuelga de
-- la propuesta de reporte (agente_propuesta) de la que salió. El tipo no lleva CHECK a propósito: si el modelo inventa uno,
-- la fila se guarda BLOQUEADA por el Validador para que la persona vea por qué, y solo se puede descartar.
CREATE TABLE agente_mejora (
    id                 uuid PRIMARY KEY,
    tarea_id           uuid NOT NULL REFERENCES agente_tarea (id),
    propuesta_id       uuid NOT NULL REFERENCES agente_propuesta (id),
    marca_id           uuid NOT NULL REFERENCES marca (id),
    tipo               text NOT NULL,
    cambio             text NOT NULL,
    -- El dato que la respalda (nombre y valor de una cifra del contexto). NULL = la IA no dio ninguno: bloqueada.
    dato_cifra         text,
    dato_valor         numeric(18, 4),
    -- La cifra que la propuesta quiere mover (si la IA no dice otra, la del dato).
    cifra_objetivo     text,
    resultado_esperado text NOT NULL,
    poca_evidencia     boolean NOT NULL DEFAULT false,
    validacion         text NOT NULL CONSTRAINT ck_agente_mejora_validacion CHECK (validacion IN ('AUTOMATICO', 'REVISION', 'BLOQUEADO')),
    regla              text NOT NULL,
    detalle            text,
    estado             text NOT NULL CONSTRAINT ck_agente_mejora_estado CHECK (estado IN ('PENDIENTE', 'APROBADA', 'HECHA', 'DESCARTADA')),
    -- La tarea del equipo (D-04): quién la hace y hasta cuándo. Se llenan al aprobar.
    responsable        text,
    fecha_limite       date,
    decidida_por       text,
    decidida_en        timestamp with time zone,
    -- Cuándo la persona la marcó hecha: desde ahí corre la medición.
    hecha_en           timestamp with time zone,
    -- La cifra objetivo en las 2 semanas anteriores a la aprobación (total del período, fechas de Lima, ambas incluidas).
    linea_base_valor   numeric(18, 4),
    linea_base_desde   date,
    linea_base_hasta   date,
    creada_en          timestamp with time zone NOT NULL,
    actualizada_en     timestamp with time zone NOT NULL
);
CREATE INDEX ix_agente_mejora_marca ON agente_mejora (marca_id, creada_en);
CREATE INDEX ix_agente_mejora_tarea ON agente_mejora (tarea_id);
CREATE INDEX ix_agente_mejora_estado ON agente_mejora (estado, hecha_en);

-- Cómo le fue a una propuesta hecha: a los 7 y a los 14 días de marcada, contra su línea base (D-03).
CREATE TABLE agente_resultado (
    id            uuid PRIMARY KEY,
    mejora_id     uuid NOT NULL REFERENCES agente_mejora (id),
    plazo_dias    integer NOT NULL CONSTRAINT ck_agente_resultado_plazo CHECK (plazo_dias IN (7, 14)),
    -- El día (de Lima) en que se midió.
    medido_el     date NOT NULL,
    veredicto     text NOT NULL CONSTRAINT ck_agente_resultado_veredicto CHECK (veredicto IN ('FUNCIONO', 'NO_FUNCIONO', 'SIN_EVIDENCIA')),
    -- Por día, para comparar períodos de distinto largo (una tasa como conversionPct se compara tal cual).
    valor_antes   numeric(18, 4),
    valor_despues numeric(18, 4),
    mejora_pct    numeric(9, 2),
    creado_en     timestamp with time zone NOT NULL,
    CONSTRAINT uq_agente_resultado UNIQUE (mejora_id, plazo_dias)
);
CREATE INDEX ix_agente_resultado_mejora ON agente_resultado (mejora_id);
