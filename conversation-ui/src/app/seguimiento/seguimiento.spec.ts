import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Followup, Session } from '../types';
import { SeguimientoApi } from './seguimiento-api';
import { SeguimientoPanel } from './seguimiento';

describe('Panel de seguimiento', () => {
  const session: Session = { csrf_token: 'csrf-rosa', expires_at: '2099-01-01T00:00:00Z', operador_id: 'rosa', scopes: ['followup:read', 'followup:write'] };
  const task: Followup = { id: 't1', source_operation_id: 's', conversation_id: 'c1', responsable: 'rosa',
    vencimiento: '2099-10-03T12:00:00+00:00', evidencia: 'Llamar a Rosa', estado: 'ASIGNADA', revision: 2 };
  const api = { list: vi.fn(), create: vi.fn(), change: vi.fn() };
  let fixture: ComponentFixture<SeguimientoPanel>;
  let panel: SeguimientoPanel;

  beforeEach(async () => {
    vi.resetAllMocks();
    api.list.mockResolvedValue({ items: [task], next_cursor: null });
    TestBed.configureTestingModule({ providers: [{ provide: SeguimientoApi, useValue: api }] });
    fixture = TestBed.createComponent(SeguimientoPanel);
    fixture.componentRef.setInput('session', session);
    fixture.componentRef.setInput('accountId', 'cuenta');
    panel = fixture.componentInstance;
    fixture.detectChanges();
    await fixture.whenStable();
  });

  it('carga la cuenta y recarga al cambiarla', async () => {
    expect(api.list).toHaveBeenCalledWith('cuenta', undefined);
    expect(panel.tasks()).toEqual([task]);
    fixture.componentRef.setInput('accountId', 'otra');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(api.list).toHaveBeenLastCalledWith('otra', undefined);
  });
  it('ante 409 recarga la lista y no reintenta', async () => {
    api.change.mockRejectedValueOnce(new HttpErrorResponse({ status: 409, error: { code: 'revision_obsoleta' } }));
    api.list.mockResolvedValueOnce({ items: [{ ...task, revision: 3, responsable: 'ana' }], next_cursor: null });
    await panel.act(task, 'RESOLVER');
    expect(api.change.mock.calls[0]![1]).toMatchObject({ expected_revision: 2, estado: 'RESUELTA' });
    expect(panel.error()).toContain('Otra persona cambió');
    expect(panel.pendingChange()).toBeNull();
    expect(panel.tasks()[0]!.revision).toBe(3);
  });
  it('verifica un cambio incierto con la misma clave y cuerpo', async () => {
    api.change.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    await panel.act(task, 'RESOLVER');
    const first = api.change.mock.calls[0]!;
    expect(panel.pendingChange()).not.toBeNull();
    await panel.act(task, 'CANCELAR');
    expect(api.change).toHaveBeenCalledTimes(1);
    api.change.mockResolvedValueOnce({ ...task, estado: 'RESUELTA', revision: 3 });
    await panel.act(task, 'RESOLVER');
    expect(api.change.mock.calls[1]).toEqual(first);
    expect(panel.tasks()[0]!.estado).toBe('RESUELTA');
  });
  it('crea desde una conversación y repite la misma operación si se perdió la respuesta', async () => {
    fixture.componentRef.setInput('origin', { conversation_id: 'c9', interlocutor: '51999' } as never);
    fixture.detectChanges();
    expect(panel.newConversation).toBe('c9');
    panel.newDue = '2099-01-01T10:00';
    panel.newNote = 'Confirmar sede';
    api.create.mockRejectedValueOnce(new HttpErrorResponse({ status: 503 }));
    await panel.create();
    const first = api.create.mock.calls[0]!;
    expect(first[0]).toMatchObject({ conversation_id: 'c9', responsable: 'rosa', evidencia: 'Confirmar sede' });
    api.create.mockResolvedValueOnce({ ...task, id: 't2', conversation_id: 'c9' });
    await panel.create();
    expect(api.create.mock.calls[1]).toEqual(first);
    expect(panel.tasks().map((t) => t.id)).toContain('t2');
  });
  it('no ofrece acciones sin followup:write', () => {
    fixture.componentRef.setInput('session', { ...session, scopes: ['followup:read'] });
    expect(panel.actions(task)).toEqual([]);
  });
});
