-- Quién produjo cada dato captado: el modelo o un flujo determinista (captación desde redes).
-- El sincronizador acredita cada uno con su propia regla antes de mandarlo al CRM.
ALTER TABLE observacion ADD COLUMN productor text NOT NULL DEFAULT 'modelo';
