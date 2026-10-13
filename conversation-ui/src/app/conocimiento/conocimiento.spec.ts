import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Session } from '../types';
import { ConocimientoApi } from './conocimiento-api';
import { ConocimientoPanel, publishError } from './conocimiento';
import { emptyKnowledgeForm } from './sobre';

describe('Publicación de conocimiento', () => {
  const session: Session = { csrf_token: 'csrf-rosa', expires_at: '2099-01-01T00:00:00Z', operador_id: 'rosa', scopes: ['knowledge:publish'] };

  it('usa el event_id como Idempotency-Key, con cookie y CSRF', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const api = TestBed.inject(ConocimientoApi);
    const http = TestBed.inject(HttpTestingController);
    const envelope = { event_id: '0199a5c4-1234-7abc-8def-0123456789ab' } as never;
    const result = api.publish(envelope, 'csrf-rosa');
    const request = http.expectOne('/v1/publicaciones');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBe(envelope);
    expect(request.request.headers.get('Idempotency-Key')).toBe('0199a5c4-1234-7abc-8def-0123456789ab');
    expect(request.request.headers.get('X-CSRF-Token')).toBe('csrf-rosa');
    expect(request.request.withCredentials).toBe(true);
    request.flush({ event_id: '0199a5c4-1234-7abc-8def-0123456789ab', estado: 'APLICADO', revision: 1, reason: null });
    expect((await result).estado).toBe('APLICADO');
    http.verify();
  });

  describe('panel', () => {
    const api = { publish: vi.fn() };
    let panel: ConocimientoPanel;
    beforeEach(() => {
      vi.resetAllMocks();
      TestBed.configureTestingModule({ providers: [{ provide: ConocimientoApi, useValue: api }] });
      const fixture = TestBed.createComponent(ConocimientoPanel);
      fixture.componentRef.setInput('session', session);
      fixture.componentRef.setInput('accounts', [{ account_id: 'c', ambito: 'renaser', proveedor: 'meta', cuenta_externa: '51', phase: 'x', paused: false, revision: 1 }]);
      fixture.componentRef.setInput('login', 'rosa');
      panel = fixture.componentInstance;
      panel.ngOnInit();
      panel.form = { ...emptyKnowledgeForm('renaser', 'rosa'), externalEntity: 'horario', respuesta: 'De 8 a 20.' };
    });

    it('no envía sin la confirmación de aprobación', async () => {
      await panel.publish();
      expect(api.publish).not.toHaveBeenCalled();
      expect(panel.problems()).toContain('Confirma que revisaste y apruebas el contenido.');
    });
    it('prellena ámbito y usuario sin guardar nada fuera de memoria', () => {
      const fresh = TestBed.createComponent(ConocimientoPanel);
      fresh.componentRef.setInput('session', session);
      fresh.componentRef.setInput('accounts', [{ account_id: 'c', ambito: 'renaser' } as never]);
      fresh.componentRef.setInput('login', 'rosa');
      fresh.componentInstance.ngOnInit();
      expect(fresh.componentInstance.form.ambito).toBe('renaser');
      expect(fresh.componentInstance.form.approvedBy).toBe('rosa');
    });
    it('reenvía el mismo sobre cuando la respuesta se perdió', async () => {
      panel.approved = true;
      api.publish.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
      await panel.publish();
      const first = api.publish.mock.calls[0]![0];
      expect(panel.pending()).toBe(first);
      panel.form = { ...panel.form, respuesta: 'Texto cambiado después' };
      api.publish.mockResolvedValueOnce({ event_id: first.event_id, estado: 'APLICADO', revision: 1, reason: 'duplicado' });
      await panel.publish();
      expect(api.publish.mock.calls[1]![0]).toBe(first);
      expect(panel.pending()).toBeNull();
      expect(panel.result()?.title).toBe('Ya estaba publicada');
    });
    it('muestra el rechazo por revisión anterior y prepara la siguiente', async () => {
      panel.approved = true;
      api.publish.mockResolvedValueOnce({ event_id: 'e', estado: 'RECHAZADO', revision: 1, reason: 'revision_anterior' });
      await panel.publish();
      expect(panel.result()?.tone).toBe('error');
      panel.nextRevision();
      expect(panel.form.revision).toBe(2);
      expect(panel.result()).toBeNull();
    });
    it('avisa la expiración de sesión', async () => {
      panel.approved = true;
      const expired = vi.fn();
      panel.expired.subscribe(expired);
      api.publish.mockRejectedValueOnce(new HttpErrorResponse({ status: 401 }));
      await panel.publish();
      expect(expired).toHaveBeenCalled();
      expect(panel.pending()).toBeNull();
    });
  });

  it('traduce los errores de aprobación y ámbito', () => {
    expect(publishError(new HttpErrorResponse({ status: 403, error: { code: 'aprobacion_ajena' } }))).toContain('tu propio usuario');
    expect(publishError(new HttpErrorResponse({ status: 403, error: { code: 'fuera_de_ambito' } }))).toContain('ámbito');
    expect(publishError(new HttpErrorResponse({ status: 409, error: { code: 'idempotencia_conflicto' } }))).toContain('otro contenido');
  });
});
