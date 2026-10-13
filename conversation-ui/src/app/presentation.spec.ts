import { HttpErrorResponse } from '@angular/common/http';
import { newId } from './id';
import { canSend, deliveryLabel, errorMessage, messageBody } from './presentation';
import { Attention, Message, Session } from './types';

describe('Reglas visibles de atención', () => {
  const now = Date.parse('2026-10-02T12:00:00Z');
  const session: Session = { operador_id: 'rosa', scopes: ['chat:send'], csrf_token: 'csrf', expires_at: '2026-10-03T12:00:00Z' };
  const attention: Attention = { conversation_id: 'uno', state: 'TOMADA', revision: 4, operador_id: 'rosa',
    subject_ref: { account_id: 'cuenta', conversation_id: 'uno', interlocutor: '51999999999', message_id: 'mensaje', provider_message_id: 'wamid.1', occurred_at: '2026-10-02T12:00:00Z', evidence_hash: 'a'.repeat(64) },
    authorization_ref: { id: 'grant', revision: 1 }, window_until: '2026-10-03T12:00:00Z' };
  it('permite texto solo con toma propia, scope y evidencia vigente', () => {
    expect(canSend(session, attention, 'Hola Rosa', now)).toBe(true);
    expect(canSend({ ...session, scopes: ['chat:read'] }, attention, 'Hola', now)).toBe(false);
    expect(canSend(session, { ...attention, operador_id: 'ana' }, 'Hola', now)).toBe(false);
    expect(canSend(session, { ...attention, subject_ref: null }, 'Hola', now)).toBe(false);
  });
  it('bloquea toma pendiente, ventana cerrada y texto vacío', () => {
    expect(canSend(session, { ...attention, state: 'PENDIENTE_HUMANO' }, 'Hola', now)).toBe(false);
    expect(canSend(session, attention, 'Hola', Date.parse(attention.window_until!))).toBe(false);
    expect(canSend(session, attention, '   ', now)).toBe(false);
    expect(canSend(session, attention, 'a'.repeat(4097), now)).toBe(false);
  });
  it('distingue aceptación del canal y entrega confirmada', () => {
    expect(deliveryLabel('ACEPTADO')).toBe('Aceptado por el canal');
    expect(deliveryLabel('delivered')).toBe('Entregado');
    expect(deliveryLabel('INCIERTO')).toBe('Resultado incierto');
  });
  it('oculta errores internos del servidor', () => {
    const error = new HttpErrorResponse({ status: 503, error: { message: 'postgresql://secret-password' } });
    expect(errorMessage(error)).not.toContain('secret');
    expect(errorMessage(new HttpErrorResponse({ status: 409 }))).toContain('conversación cambió');
  });
  it('renderiza texto como contenido, sin interpretar HTML', () => {
    const base: Message = { message_id: 'mensaje', sequence: 1, direction: 'ENTRANTE', content: {}, occurred_at: '2026-10-02T12:00:00Z', source: 'CANAL', execution: null, delivery: null };
    expect(messageBody({ ...base, content: { text: { body: '<script>alert(1)</script>' } } })).toBe('<script>alert(1)</script>');
    expect(messageBody({ ...base, content: { type: 'audio' } })).toBe('Audio recibido');
  });
  it('genera UUIDv7 con timestamp correcto y suficiente aleatoriedad', () => {
    const ids = new Set(Array.from({ length: 100 }, () => newId(now)));
    expect(ids.size).toBe(100);
    for (const id of ids) {
      expect(id).toMatch(/^[a-f0-9]{8}-[a-f0-9]{4}-7[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/);
      expect(Number.parseInt(id.replaceAll('-', '').slice(0, 12), 16)).toBe(now);
    }
  });
});
