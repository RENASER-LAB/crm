import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { OportunidadesPage } from './oportunidades-page';

const tarjeta = (extra: Record<string, unknown>) => ({
  contactoId: 'k1', nombre: 'Tania', telefono: '+51 9** *** 002', temperatura: 'TIBIO', estadoAsistente: null,
  motivo: null, motivoTexto: null, manual: false, desde: '2026-09-24T15:00:00Z', conversacionId: 'c1', etiquetas: [],
  ...extra,
});

const columnas = (perdidos: unknown[]) => [
  { etapa: 'NUEVO', etiqueta: 'Nuevo', total: 0, tarjetas: [] },
  { etapa: 'INTERESADO', etiqueta: 'Interesado', total: 1, tarjetas: [tarjeta({})] },
  { etapa: 'INSCRITO', etiqueta: 'Inscrito', total: 0, tarjetas: [] },
  { etapa: 'CONFIRMADO', etiqueta: 'Confirmado', total: 0, tarjetas: [] },
  { etapa: 'ASISTIO', etiqueta: 'Asistió', total: 0, tarjetas: [] },
  { etapa: 'CITA', etiqueta: 'Cita', total: 0, tarjetas: [] },
  { etapa: 'CLIENTE', etiqueta: 'Cliente', total: 0, tarjetas: [] },
  { etapa: 'PERDIDO', etiqueta: 'Perdido', total: perdidos.length, tarjetas: perdidos },
];

describe('OportunidadesPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem('crm.eventoId');
    // Otras pruebas dejan aquí el nombre de quien opera; sin borrarlo, «autor» deja de ser null.
    localStorage.removeItem('crm.staffUsuario');
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ evento: 'e2' }) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar() {
    const f = TestBed.createComponent(OportunidadesPage);
    f.detectChanges();
    http.expectOne('/api/admin/eventos').flush([{ id: 'e1', nombre: 'Lima' }, { id: 'e2', nombre: 'Arequipa' }]);
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne('/api/admin/eventos/e2/campanas').flush([{ id: 'ca1', nombre: 'Riqueza gratis' }]);
    http.expectOne((r) => r.url === '/api/admin/oportunidades' && r.params.get('eventoId') === 'e2').flush({
      eventoId: 'e2', evento: 'Arequipa', total: 2,
      columnas: columnas([tarjeta({ contactoId: 'k9', nombre: 'Noe', motivo: 'NO_SHOW', motivoTexto: 'No vino' })]),
    });
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('abre el evento de la URL con sus ocho columnas en orden, conteos y enlaces a la ficha', async () => {
    const { el } = await pintar();
    const cabeceras = [...el.querySelectorAll('.columna header')].map((h) =>
      [...h.children].map((c) => c.textContent?.trim()).join(' '),
    );
    expect(cabeceras).toEqual(['Nuevo 0', 'Interesado 1', 'Inscrito 0', 'Confirmado 0', 'Asistió 0', 'Cita 0', 'Cliente 0', 'Perdido 1']);
    expect(el.querySelector('a[href="/contactos/k1"]')?.textContent).toContain('Tania');
    expect(el.textContent).toContain('No vino');
    // Un no-show no se deshace desde el tablero; una oportunidad viva sí se puede dar por perdida.
    const perdido = el.querySelector('.columna[data-etapa="PERDIDO"]')!;
    expect(perdido.querySelector('button')).toBeNull();
    expect(el.querySelector('.columna[data-etapa="INTERESADO"] button')?.textContent).toContain('Perdido');
  });

  it('dar por perdida pide el motivo, lo guarda y recarga el tablero', async () => {
    const { f, el } = await pintar();
    el.querySelector<HTMLButtonElement>('.columna[data-etapa="INTERESADO"] button')!.click();
    f.detectChanges();
    const motivo = el.querySelector<HTMLInputElement>('form.perder input')!;
    motivo.value = 'Se mudó';
    motivo.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('form.perder')!.dispatchEvent(new Event('submit'));

    const put = http.expectOne('/api/admin/oportunidades/k1/eventos/e2/perdido');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ motivo: 'Se mudó', autor: null });
    put.flush(null);
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/oportunidades').flush({
      eventoId: 'e2', evento: 'Arequipa', total: 1,
      columnas: columnas([tarjeta({ motivo: 'A_MANO', motivoTexto: 'Marcado a mano: Se mudó', manual: true })]),
    });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Marcado a mano: Se mudó');
    expect(el.querySelector('.columna[data-etapa="PERDIDO"] button')?.textContent).toContain('Volver');
  });

  async function recargar(f: { whenStable(): Promise<unknown>; detectChanges(): void }, cols: unknown[], pred?: (r: { params: { get(n: string): string | null } }) => boolean) {
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/oportunidades' && (!pred || pred(r))).flush({ eventoId: 'e2', evento: 'Arequipa', total: 1, columnas: cols });
    await f.whenStable();
    f.detectChanges();
  }

  it('marca Cita a mano y vuelve a la etapa calculada', async () => {
    const { f, el } = await pintar();
    const sel = () => el.querySelector<HTMLSelectElement>('.columna[data-etapa="INTERESADO"] select.etapa-mano')!;
    expect([...sel().options].map((o) => o.textContent?.trim())).toEqual(['Calculada', 'Cita', 'Cliente']);
    sel().value = 'CITA';
    sel().dispatchEvent(new Event('change'));
    const put = http.expectOne((r) => r.url === '/api/admin/oportunidades/k1/eventos/e2/etapa');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ etapa: 'CITA' });
    put.flush(null);
    const cols = columnas([]);
    cols[5] = { etapa: 'CITA', etiqueta: 'Cita', total: 1, tarjetas: [tarjeta({ manual: true })] };
    await recargar(f, cols);
    const enCita = el.querySelector<HTMLSelectElement>('.columna[data-etapa="CITA"] select.etapa-mano')!;
    expect(enCita.value).toBe('CITA');

    enCita.value = '';
    enCita.dispatchEvent(new Event('change'));
    const volver = http.expectOne((r) => r.url === '/api/admin/oportunidades/k1/eventos/e2/etapa');
    expect(volver.request.method).toBe('DELETE');
    volver.flush(null);
    await recargar(f, columnas([]));
  });

  it('filtra por campaña y por etapa con query params', async () => {
    const { f, el } = await pintar();
    const campana = el.querySelector<HTMLSelectElement>('select[aria-label="Campaña"]')!;
    campana.value = 'ca1';
    campana.dispatchEvent(new Event('change'));
    await recargar(f, columnas([]), (r) => r.params.get('campanaId') === 'ca1');

    const etapa = el.querySelector<HTMLSelectElement>('select[aria-label="Etapa"]')!;
    expect([...etapa.options].map((o) => o.value)).toContain('CLIENTE');
    etapa.value = 'CLIENTE';
    etapa.dispatchEvent(new Event('change'));
    await recargar(f, columnas([]), (r) => r.params.get('etapa') === 'CLIENTE' && r.params.get('campanaId') === 'ca1');
  });
});
