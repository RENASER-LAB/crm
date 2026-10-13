-- Presupuesto de proveedores IA/STT. Sin fila vigente no hay consumo: el proveedor queda apagado.
CREATE TABLE presupuesto (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL,
 recurso text NOT NULL CHECK(recurso IN ('modelo','transcripcion')),
 periodo_inicio timestamptz NOT NULL, periodo_fin timestamptz NOT NULL,
 moneda text NOT NULL DEFAULT 'USD' CHECK(moneda ~ '^[A-Z]{3}$'),
 limite_costo numeric NOT NULL CHECK(limite_costo>0),
 limite_tokens bigint CHECK(limite_tokens>0), limite_llamadas bigint CHECK(limite_llamadas>0),
 costo_reservado numeric NOT NULL DEFAULT 0 CHECK(costo_reservado>=0),
 costo_consumido numeric NOT NULL DEFAULT 0 CHECK(costo_consumido>=0),
 tokens_reservados bigint NOT NULL DEFAULT 0 CHECK(tokens_reservados>=0),
 tokens_consumidos bigint NOT NULL DEFAULT 0 CHECK(tokens_consumidos>=0),
 llamadas bigint NOT NULL DEFAULT 0 CHECK(llamadas>=0),
 detenido boolean NOT NULL DEFAULT false, motivo_detencion text,
 configurado_por text NOT NULL CHECK(length(configurado_por)>0),
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 CHECK(periodo_fin>periodo_inicio), UNIQUE(ambito,recurso,periodo_inicio), UNIQUE(id,ambito)
);
CREATE TABLE reserva_presupuesto (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, presupuesto_id uuid_v7 NOT NULL,
 referencia text NOT NULL CHECK(length(referencia) BETWEEN 1 AND 300),
 costo_reservado numeric NOT NULL CHECK(costo_reservado>=0),
 tokens_reservados bigint NOT NULL DEFAULT 0 CHECK(tokens_reservados>=0),
 estado text NOT NULL DEFAULT 'RESERVADA' CHECK(estado IN ('RESERVADA','CONFIRMADA','LIBERADA','VENCIDA')),
 -- costo_real NULL con estado CONFIRMADA/VENCIDA: se imputó la reserva porque el costo real es desconocido.
 costo_real numeric CHECK(costo_real>=0), tokens_reales bigint CHECK(tokens_reales>=0),
 expires_at timestamptz NOT NULL, revision bigint NOT NULL DEFAULT 1 CHECK(revision>0),
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(presupuesto_id,ambito) REFERENCES presupuesto(id,ambito), UNIQUE(ambito,referencia)
);
CREATE TABLE alerta_presupuesto (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL, presupuesto_id uuid_v7 NOT NULL,
 umbral integer NOT NULL CHECK(umbral IN (80,100)), datos jsonb NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 FOREIGN KEY(presupuesto_id,ambito) REFERENCES presupuesto(id,ambito), UNIQUE(presupuesto_id,umbral)
);
CREATE TABLE circuito_proveedor (
 id uuid_v7 PRIMARY KEY, ambito text NOT NULL,
 recurso text NOT NULL CHECK(recurso IN ('modelo','transcripcion')),
 estado text NOT NULL DEFAULT 'CERRADO' CHECK(estado IN ('CERRADO','ABIERTO','SEMIABIERTO')),
 fallos integer NOT NULL DEFAULT 0 CHECK(fallos>=0), abierto_hasta timestamptz,
 revision bigint NOT NULL DEFAULT 1 CHECK(revision>0), created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(ambito,recurso)
);
CREATE TRIGGER presupuesto_revision BEFORE UPDATE ON presupuesto
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE TRIGGER reserva_presupuesto_revision BEFORE UPDATE ON reserva_presupuesto
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE TRIGGER circuito_proveedor_revision BEFORE UPDATE ON circuito_proveedor
 FOR EACH ROW EXECUTE FUNCTION exigir_revision();
CREATE FUNCTION impedir_edicion_alerta() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Las alertas de presupuesto son de solo inserción'; END;
$$;
CREATE TRIGGER alerta_presupuesto_solo_insercion BEFORE UPDATE OR DELETE ON alerta_presupuesto
 FOR EACH ROW EXECUTE FUNCTION impedir_edicion_alerta();
CREATE INDEX reserva_vencida_idx ON reserva_presupuesto(expires_at) WHERE estado='RESERVADA';
CREATE INDEX ejecucion_ia_periodo_idx ON ejecucion_ia(ambito,created_at);
