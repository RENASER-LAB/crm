import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Api } from './api';
import { App } from './app';
import { Attention, Conversation, ManualRequest, Session } from './types';

describe('Estado de la bandeja', () => {
  let app: App;
  const session: Session = { csrf_token: 'csrf-rosa', expires_at: '2099-10-03T12:00:00Z', operador_id: 'rosa', scopes: ['chat:read', 'chat:assign', 'chat:send'] };
  const conversation: Conversation = { account_id: 'cuenta', conversation_id: 'chat', state: 'TOMADA', revision: 4, pending: false, window_until: '2099-10-03T12:00:00Z', interlocutor: '51999999999', operador_id: 'rosa', last_activity: '2026-10-02T12:00:00Z' };
  const proof: Attention = { ...conversation, subject_ref: { account_id: 'cuenta', conversation_id: 'chat', interlocutor: '51999999999', message_id: 'entrada', provider_message_id: 'wamid.1', occurred_at: '2026-10-02T12:00:00Z', evidence_hash: 'a'.repeat(64) }, authorization_ref: { id: 'grant', revision: 1 } };
  const api = {
    attention: vi.fn(), send: vi.fn(), conversations: vi.fn(), messages: vi.fn(),
    session: vi.fn(), accounts: vi.fn(), login: vi.fn(), logout: vi.fn(),
  };
  beforeEach(() => {
    vi.resetAllMocks();
    api.conversations.mockResolvedValue({ items: [conversation], next_cursor: null });
    api.messages.mockResolvedValue({ items: [], next_cursor: null });
    TestBed.configureTestingModule({ providers: [{ provide: Api, useValue: api }] });
    app = TestBed.runInInjectionContext(() => new App());
    app.session.set(session);
    app.accountId.set('cuenta');
    app.selected.set({ ...conversation });
    app.attention.set(proof);
    app.draft.set('Hola, Rosa. Te ayudamos con tu registro.');
  });
  afterEach(() => app.ngOnDestroy());

  it('no envía cuando cambió la revisión después de la toma', async () => {
    app.selected.set({ ...conversation, revision: 5 });
    await app.send();
    expect(api.send).not.toHaveBeenCalled();
    expect(app.allowedSend()).toBe(false);
  });
  it('reintenta una respuesta perdida con solicitud y clave idénticas', async () => {
    api.send.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    await app.send();
    const first = api.send.mock.calls[0]![0] as ManualRequest;
    expect(app.uncertainManual()).toBe(first);
    expect(app.draft()).toContain('Hola, Rosa');
    api.send.mockResolvedValueOnce({ envio_id: 'envio', execution: 'PENDIENTE', revision: 1, delivery: null });
    await app.send();
    expect(api.send.mock.calls[1]![0]).toBe(first);
    expect(app.uncertainManual()).toBeNull();
    expect(app.draft()).toBe('');
  });
  it('impide cambiar de conversación mientras el envío no tiene resultado', async () => {
    api.send.mockRejectedValueOnce(new HttpErrorResponse({ status: 503 }));
    await app.send();
    app.select({ ...conversation, conversation_id: 'otro-chat' });
    expect(app.selected()?.conversation_id).toBe('chat');
  });
  it('actualiza el conflicto conservando el borrador', async () => {
    api.send.mockRejectedValueOnce(new HttpErrorResponse({ status: 409 }));
    api.conversations.mockResolvedValueOnce({ items: [{ ...conversation, revision: 5, operador_id: 'ana' }], next_cursor: null });
    await app.send();
    expect(app.uncertainManual()).toBeNull();
    expect(app.attention()).toBeNull();
    expect(app.selected()?.operador_id).toBe('ana');
    expect(app.draft()).toContain('Hola, Rosa');
  });
  it('no permite responder con una toma pendiente del canal', async () => {
    api.attention.mockResolvedValueOnce({ ...proof, state: 'PENDIENTE_HUMANO', revision: 5 });
    api.conversations.mockResolvedValueOnce({ items: [{ ...conversation, state: 'PENDIENTE_HUMANO', revision: 5 }], next_cursor: null });
    await app.command('TOMAR');
    expect(app.allowedSend()).toBe(false);
    expect(app.notice()).toContain('Aún no puedes responder');
  });
  it('recupera una toma incierta con la misma revisión y clave', async () => {
    api.attention.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    await app.command('TOMAR');
    const first = api.attention.mock.calls[0]!;
    app.selected.set({ ...conversation, revision: 5 });
    api.attention.mockResolvedValueOnce(proof);
    await app.command('TOMAR');
    expect(api.attention.mock.calls[1]![0]).toEqual(first[0]);
    expect(api.attention.mock.calls[1]![3]).toBe(first[3]);
  });
  it('el filtro «Postulantes» viaja con la lista y con su paginación', async () => {
    app.postulantes = true;
    api.conversations.mockResolvedValueOnce({ items: [conversation], next_cursor: 'cursor-postulantes' });
    await app.loadConversations();
    expect(api.conversations.mock.calls[0]![1]).toEqual({ search: '', state: '', pending: false, postulantes: true });
    await app.loadConversations(true);
    expect(api.conversations.mock.calls[1]![1]).toMatchObject({ postulantes: true });
    expect(api.conversations.mock.calls[1]![2]).toBe('cursor-postulantes');
  });
  it('ignora una página tardía de otra cuenta', async () => {
    let resolve!: (value: unknown) => void;
    api.conversations.mockReturnValueOnce(new Promise((done) => { resolve = done; }));
    const pending = app.loadConversations();
    app.accountId.set('otra-cuenta');
    resolve({ items: [conversation], next_cursor: null });
    await pending;
    expect(app.conversations()).toEqual([]);
  });
  it('vacía el historial privado al expirar la sesión', async () => {
    api.send.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
    await app.send();
    expect(app.session()).toBeNull();
    expect(app.selected()).toBeNull();
    expect(app.messages()).toEqual([]);
    expect(app.draft()).toBe('');
  });
  it('muestra Seguimiento y Conocimiento solo con sus permisos', () => {
    app.session.set({ ...session, scopes: ['chat:read'] });
    expect(app.showNav()).toBe(false);
    app.show('seguimiento');
    app.show('conocimiento');
    expect(app.vista()).toBe('conversaciones');
    app.session.set({ ...session, scopes: ['followup:read', 'knowledge:publish'] });
    app.show('conocimiento');
    expect(app.vista()).toBe('conocimiento');
    expect(app.abiertas().has('conocimiento')).toBe(true);
  });
  it('crea un seguimiento desde la conversación y vuelve a ella', () => {
    app.session.set({ ...session, scopes: [...session.scopes, 'followup:read', 'followup:write'] });
    app.conversations.set([conversation]);
    app.followUp(conversation);
    expect(app.vista()).toBe('seguimiento');
    expect(app.followupOrigin()?.conversation_id).toBe('chat');
    app.openConversation('chat');
    expect(app.vista()).toBe('conversaciones');
  });
  it('al expirar la sesión vuelve a la bandeja y olvida los paneles', () => {
    app.session.set({ ...session, scopes: ['followup:read'] });
    app.show('seguimiento');
    app.sessionExpired();
    expect(app.session()).toBeNull();
    expect(app.vista()).toBe('conversaciones');
    expect(app.abiertas().size).toBe(0);
  });
});
