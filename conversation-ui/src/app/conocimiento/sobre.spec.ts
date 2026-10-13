import { ApplyResult } from '../types';
import { buildEnvelope, canonicalJson, describeResult, emptyKnowledgeForm, entityIdFor, KnowledgeForm, knowledgeProblems, parseFacts, payloadHash, splitWords } from './sobre';

describe('Sobre de publicación de conocimiento', () => {
  const now = Date.parse('2026-10-02T12:00:00Z');
  const form: KnowledgeForm = { ...emptyKnowledgeForm('renaser', 'rosa'), externalEntity: 'horario-atencion', revision: 2,
    respuesta: 'Atendemos de 8:00 a 20:00.', palabras: 'horario, atención, horario', datos: 'sede: Lima\nfecha: 12 de octubre' };

  it('produce el mismo hash que dominio.modelos.digest de Python', async () => {
    const payload = { source: 'consola', external_entity: 'horario-atención', revision: 2, published_at: '2026-10-02T12:00:00.000Z',
      valid_until: null, retired: false, approved_by: 'rosa',
      content: { type: 'FAQ', palabras: ['horario', 'atención'], respuesta: 'Atendemos de 8:00 a 20:00 "hora de Lima".\nGracias ✓', facts: { 'Ñ': '1', a: '2', Z: '3' } } };
    // Valor calculado con renaser_conversacion.dominio.modelos.digest sobre el mismo diccionario.
    expect(await payloadHash(payload)).toBe('307ae374587555bc24118da1c39063ad7e18bfe1f315e1630edb12922d5b985b');
  });
  it('ordena claves por punto de código, sin espacios, y rechaza decimales', () => {
    expect(canonicalJson({ b: 1, a: [true, null], Z: 'ñ' })).toBe('{"Z":"ñ","a":[true,null],"b":1}');
    expect(() => canonicalJson({ x: 0.5 })).toThrow();
  });
  it('deriva un entity_id UUIDv7 estable por ámbito, fuente y entrada', async () => {
    const first = await entityIdFor('renaser', 'consola', 'horario-atencion');
    expect(first).toMatch(/^[a-f0-9]{8}-[a-f0-9]{4}-7[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/);
    expect(await entityIdFor('renaser', 'consola', 'horario-atencion')).toBe(first);
    expect(await entityIdFor('renaser', 'consola', 'otra-entrada')).not.toBe(first);
  });
  it('arma el sobre con la revisión, la fuente y el hash del payload enviado', async () => {
    const envelope = await buildEnvelope(form, now, '0199a5c4-1234-7abc-8def-0123456789ab');
    expect(envelope.event_id).toBe('0199a5c4-1234-7abc-8def-0123456789ab');
    expect(envelope.type).toBe('conocimiento.publicado');
    expect(envelope.entity_type).toBe('publicacion');
    expect(envelope.entity_version).toBe(2);
    expect(envelope.origin).toBe(envelope.payload.source);
    expect(envelope.payload.content.palabras).toEqual(['horario', 'atención']);
    expect(envelope.payload.content.facts).toEqual({ sede: 'Lima', fecha: '12 de octubre' });
    expect(envelope.payload.published_at).toBe('2026-10-02T12:00:00.000Z');
    expect(envelope.payload_hash).toBe(await payloadHash(envelope.payload));
  });
  it('exige vigencia a eventos y campañas, aprobación y respuesta', () => {
    expect(knowledgeProblems(form, now)).toEqual([]);
    expect(knowledgeProblems({ ...form, type: 'EVENTO' }, now)).toContain('Eventos y campañas necesitan una fecha de fin de vigencia.');
    expect(knowledgeProblems({ ...form, type: 'EVENTO', retired: true }, now)).toEqual([]);
    expect(knowledgeProblems({ ...form, validUntil: '2026-10-01T10:00' }, now)).toContain('La vigencia debe terminar en el futuro.');
    expect(knowledgeProblems({ ...form, approvedBy: ' ', respuesta: '', revision: 0 }, now)).toHaveLength(3);
    expect(knowledgeProblems({ ...form, datos: 'sin separador' }, now)).toHaveLength(1);
  });
  it('lee palabras y datos simples', () => {
    expect(splitWords('a, b;\nc,,a')).toEqual(['a', 'b', 'c']);
    expect(parseFacts('')).toEqual({});
    expect(parseFacts('hora: 10:30')).toEqual({ hora: '10:30' });
    expect(parseFacts(': vacío')).toBeNull();
  });
  it('explica cada resultado durable del servicio', () => {
    const base: ApplyResult = { event_id: 'e', estado: 'APLICADO', revision: 3, reason: null };
    expect(describeResult(base)).toMatchObject({ tone: 'ok', title: 'Publicada' });
    expect(describeResult({ ...base, reason: 'duplicado' })).toMatchObject({ tone: 'ok', title: 'Ya estaba publicada' });
    expect(describeResult({ ...base, estado: 'RECHAZADO', reason: 'revision_anterior' }).title).toContain('revisión más nueva');
    expect(describeResult({ ...base, estado: 'RECHAZADO', reason: 'publicacion_retirada' }).title).toContain('retirada');
    expect(describeResult({ ...base, estado: 'CONFLICTO', reason: 'revision_distinta' })).toMatchObject({ tone: 'warn' });
    expect(describeResult({ ...base, estado: 'CONFLICTO', reason: 'entidad_distinta' }).title).toContain('otro registro');
  });
});
