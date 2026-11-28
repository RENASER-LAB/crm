import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PaseApi, PaseHumano } from '../../core/conversaciones/pase-api';
import { PaseHumanoTarjeta } from './pase-humano';

const PASE: PaseHumano = {
  motivo: 'captura_pago',
  motivo_texto: 'Mandó una captura de pago',
  resumen: ['Rosa quiere inscribirse al Taller (Interesada).', 'Pidió: «¿ya llegó mi Yape?»', 'Pasa por captura de pago: validar el monto.'],
  abierto_en: new Date(Date.now() - 7 * 60_000).toISOString(),
  estado: 'ABIERTO',
  alertas: [
    { nivel: 1, responsable: 'Ana', estado: 'ENVIADA', motivo: null, enviada_en: '2026-11-26T10:00:00Z' },
    { nivel: 2, responsable: null, estado: 'OMITIDA', motivo: 'sin_siguiente', enviada_en: null },
    { nivel: 3, responsable: 'Kelin', estado: 'PROGRAMADA', motivo: null, enviada_en: null },
  ],
};

describe('PaseHumanoTarjeta (spec 042, U-02)', () => {
  const api = { leer: vi.fn() };
  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.configureTestingModule({ providers: [{ provide: PaseApi, useValue: api }] });
  });

  async function pintar(pase: PaseHumano | null | Error, id = 'c1'): Promise<{ f: ComponentFixture<PaseHumanoTarjeta>; el: HTMLElement }> {
    if (pase instanceof Error) api.leer.mockRejectedValue(pase);
    else api.leer.mockResolvedValue(pase);
    const f = TestBed.createComponent(PaseHumanoTarjeta);
    f.componentRef.setInput('conversacionId', id);
    f.componentRef.setInput('revision', 1);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('muestra el motivo en español, las 3 líneas, la espera y el estado de cada alerta', async () => {
    const { el } = await pintar(PASE);
    const texto = (el.textContent ?? '').replace(/\s+/g, ' ');
    expect(texto).toContain('Mandó una captura de pago');
    expect(el.querySelectorAll('.resumen li')).toHaveLength(3);
    expect(texto).toContain('Rosa quiere inscribirse al Taller');
    expect(texto).toContain('Espera hace 7 min');
    expect(texto).toContain('Ana');
    expect(texto).toContain('Enviada');
    expect(texto).toContain('Omitida: no hay siguiente responsable');
    expect(texto).toContain('Kelin');
    expect(texto).toContain('Programada');
  });

  it('sin pase no se ve nada', async () => {
    const { el } = await pintar(null);
    expect(el.querySelector('.pase')).toBeNull();
    expect(el.textContent?.trim()).toBe('');
  });

  it('si el pase ya se atendió o cerró, no dice que espera', async () => {
    const { el } = await pintar({ ...PASE, estado: 'ATENDIDO' });
    expect(el.textContent).not.toContain('Espera hace');
    expect(el.textContent).toContain('Atendido');
  });

  it('con las alertas apagadas (sin alertas) no inventa una lista', async () => {
    const { el } = await pintar({ ...PASE, alertas: [] });
    expect(el.querySelector('.alertas')).toBeNull();
  });

  it('si el bot no responde, la conversación sigue: no se muestra tarjeta ni error', async () => {
    const { el } = await pintar(new Error('caído'));
    expect(el.querySelector('.pase')).toBeNull();
  });

  it('pide el pase de nuevo cuando cambia la revisión de la conversación', async () => {
    const { f } = await pintar(PASE);
    expect(api.leer).toHaveBeenCalledTimes(1);
    f.componentRef.setInput('revision', 2);
    f.detectChanges();
    await f.whenStable();
    expect(api.leer).toHaveBeenCalledTimes(2);
  });

  it('una respuesta tardía de otra conversación no pisa a la actual', async () => {
    let soltar!: (p: PaseHumano) => void;
    api.leer.mockImplementationOnce(() => new Promise<PaseHumano>((r) => (soltar = r)));
    const f = TestBed.createComponent(PaseHumanoTarjeta);
    f.componentRef.setInput('conversacionId', 'c1');
    f.componentRef.setInput('revision', 1);
    f.detectChanges();
    api.leer.mockResolvedValueOnce(null);
    f.componentRef.setInput('conversacionId', 'c2');
    f.detectChanges();
    await f.whenStable();
    soltar(PASE);
    await f.whenStable();
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('.pase')).toBeNull();
  });
});
