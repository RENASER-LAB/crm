import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { FlyerVista, VersionFlyer, VersionResumen } from '../../../core/api/models';
import type { MaquetacionFormato } from './maquetacion';
import type { FormatoFlyer } from './plantilla';
import { TiraVersiones } from './tira-versiones';
import { avisoDeError, avisoDeTanda, type Aviso } from './textos-flyer';

const CONTENIDO = {
  antetitulo: 'Sesión privada',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo sigue esperando',
  bajada: 'Una tarde para mirar tus prioridades con calma.',
  puntos: ['Un plan'],
  accion: 'Reserva tu lugar',
};
const completa = (
  id: string,
  numero: number,
  angulo: VersionFlyer['angulo'],
  diseno: VersionFlyer['diseno'],
) =>
  ({
    id,
    numero,
    angulo,
    diseno,
    contenido: CONTENIDO,
    hallazgos: [],
    bloqueada: false,
  }) as VersionFlyer;
const CUATRO = [
  completa('v1', 1, 'ESPEJO', 'EDITORIAL'),
  completa('v2', 2, 'RECUPERA', 'DORADO'),
  completa('v3', 3, 'CASO', 'CLARO'),
  completa('v4', 4, 'ESPEJO', 'RETRATO'),
];
/**
 * El resumen como lo da el servidor, desordenado a propósito, y una v5 que no llegó entera ni trae
 * `contenido` (el último recurso: su titular).
 */
const RESUMEN: VersionResumen[] = [
  { id: 'v2', numero: 2, angulo: 'RECUPERA', diseno: 'DORADO', bloqueada: true },
  { id: 'v4', numero: 4, angulo: 'ESPEJO', diseno: 'RETRATO' },
  {
    id: 'v5',
    numero: 5,
    angulo: 'CASO',
    diseno: 'CLARO',
    titular: 'Vuelve a decidir',
    titularAcento: 'con la cabeza tranquila',
  },
  { id: 'v1', numero: 1, angulo: 'ESPEJO', enUso: true, veredicto: 'SIRVE' },
  { id: 'v3', numero: 3, angulo: 'CASO', diseno: 'CLARO', veredicto: 'NO_SIRVE' },
];
const VISTA = {
  campanaId: 'c1',
  marca: { nombre: 'RENASER' },
  programa: 'Sistema de alto rendimiento',
  datos: [
    { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
    { etiqueta: 'HORA', valor: '5:00 p. m.' },
    { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
  ],
  versionEnUso: CUATRO[0],
  versiones: RESUMEN,
  faltan: [],
} as FlyerVista;

@Component({
  imports: [TiraVersiones],
  template: `<app-tira-versiones
    [vista]="vista()"
    [completas]="completas()"
    [formato]="formato()"
    [abierta]="abierta()"
    [generando]="generando()"
    [aviso]="aviso()"
    [faltaron]="faltaron()"
    [maquetacionDe]="maquetacionDe()"
    (abrir)="abiertas.push($event)"
    (generar)="generadas = generadas + 1"
    (reintentar)="reintentos = reintentos + 1"
    (escribir)="escritas = escritas + 1"
  />`,
})
class Anfitrion {
  readonly vista = signal<FlyerVista>(VISTA);
  /** La v1 llega en `versionEnUso`; las otras tres, de la última generación. */
  readonly completas = signal<VersionFlyer[]>(CUATRO.slice(1));
  readonly formato = signal<FormatoFlyer>('vertical');
  readonly abierta = signal<string | null>('v2');
  readonly generando = signal(false);
  readonly aviso = signal<Aviso | null>(null);
  readonly faltaron = signal(0);
  readonly maquetacionDe = signal<
    ((id: string, f: FormatoFlyer) => MaquetacionFormato | null) | null
  >(null);
  readonly abiertas: string[] = [];
  generadas = 0;
  reintentos = 0;
  escritas = 0;
}

/** La tira de versiones de la pantalla del flyer (specs/005, T006; FR-103 y FR-106). */
describe('TiraVersiones', () => {
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const a = () => f.componentInstance;
  const minis = () => [...el().querySelectorAll<HTMLButtonElement>('.miniatura')];
  const texto = (e: Element | null | undefined) => e?.textContent?.replace(/\s+/g, ' ').trim();
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) =>
      b.textContent?.trim().startsWith(etiqueta),
    );
  const pista = () => el().querySelector<HTMLElement>('.pista')!;
  const flechas = () => [...el().querySelectorAll<HTMLButtonElement>('.flecha')];

  beforeEach(() => {
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  it('un título a la vista dice qué es la tira y cuántas hay, con la ayuda para abrirlas', () => {
    const seccion = el().querySelector('section.tira')!;
    const titulo = el().querySelector('h2.titulo')!;
    expect(texto(titulo)).toBe('Versiones de este flyer (5)');
    expect(titulo.classList).not.toContain('sr-only');
    expect(seccion.getAttribute('aria-labelledby')).toBe(titulo.id);
    expect(texto(el().querySelector('.ayuda'))).toBe('Toca una para verla en grande.');
  });

  it('todas las versiones, de la más nueva a la más vieja, con su número, ángulo y diseño', () => {
    expect(minis().map((m) => texto(m.querySelector('strong')))).toEqual([
      'v5 · El caso',
      'v4 · El espejo',
      'v3 · El caso',
      'v2 · Lo que recupera',
      'v1 · El espejo',
    ]);
    // Las de antes de la ampliación no traen diseño: son editoriales.
    expect(minis().map((m) => texto(m.querySelector('.diseno')))).toEqual([
      'claro',
      'retrato',
      'claro',
      'dorado',
      'editorial',
    ]);
  });

  it('cada una compuesta en su diseño y en el formato elegido, sin red y con sus propios id', () => {
    const svgs = () => minis().map((m) => m.querySelector('svg'));
    // La v5 no llegó entera ni trae su texto en el resumen: se ve su titular, sin SVG.
    expect(svgs()[0]).toBeNull();
    expect(texto(minis()[0].querySelector('.sin-texto'))).toBe(
      'Vuelve a decidir con la cabeza tranquila',
    );
    const compuestas = svgs().slice(1) as SVGElement[];
    expect(compuestas.every((s) => s.getAttribute('viewBox') === '0 0 1080 1350')).toBe(true);
    expect(compuestas[3].outerHTML).toContain("'Instrument Serif'");
    expect(compuestas[2].outerHTML).toContain("'Playfair Display'");
    expect(compuestas[0].outerHTML).toContain('retrato-columna');
    const ids = compuestas.flatMap((s) => [...s.querySelectorAll('[id]')].map((e) => e.id));
    expect(new Set(ids).size).toBe(ids.length);

    a().formato.set('historia');
    f.detectChanges();
    expect(
      (svgs().slice(1) as SVGElement[]).every((s) => s.getAttribute('viewBox') === '0 0 1080 1920'),
    ).toBe(true);
    expect(minis()[1].querySelector('.lienzo')?.getAttribute('data-formato')).toBe('historia');

    // Cuando el panel la trae entera, la v5 se compone.
    a().completas.set([...CUATRO.slice(1), completa('v5', 5, 'CASO', 'CLARO')]);
    f.detectChanges();
    expect(svgs()[0]?.getAttribute('viewBox')).toBe('0 0 1080 1920');
  });

  it('la que no llegó entera se compone con el contenido de su resumen, sin pedir nada', () => {
    a().completas.set([]);
    a().vista.set({
      ...VISTA,
      versiones: RESUMEN.map((r) => (r.id === 'v5' ? r : { ...r, contenido: CONTENIDO })),
    });
    f.detectChanges();
    const svgs = () => minis().map((m) => m.querySelector('svg'));
    // Sin `contenido` ni versión entera, el titular sigue siendo el último recurso.
    expect(svgs()[0]).toBeNull();
    const compuestas = svgs().slice(1) as SVGElement[];
    expect(compuestas.every((s) => s?.getAttribute('viewBox') === '0 0 1080 1350')).toBe(true);
    expect(compuestas[0].outerHTML).toContain('retrato-columna');
    expect(compuestas[2].outerHTML).toContain("'Playfair Display'");

    a().vista.set({
      ...VISTA,
      versiones: RESUMEN.map((r) =>
        r.id === 'v5' ? { ...r, contenido: { ...CONTENIDO, titular: 'Vuelve a decidir' } } : r,
      ),
    });
    f.detectChanges();
    expect(minis()[0].querySelector('.sin-texto')).toBeNull();
    const leido = [...svgs()[0]!.querySelectorAll('text')].map((t) => t.textContent).join(' ');
    expect(leido.replace(/\s+/g, ' ')).toContain('VUELVE A DECIDIR');
  });

  it('las marcas salen del resumen del flyer: solo en uso y hallazgos, sin la valoración (FR-129)', () => {
    const marcas = minis().map((m) =>
      [...m.querySelectorAll('.estado')].map((e) => e.textContent?.trim()),
    );
    // El resumen trae «sirve» en la v1 y «no sirve» en la v3, pero la tira ya no lo pinta.
    expect(marcas).toEqual([[], [], [], ['Con hallazgos'], ['En uso']]);
    expect(minis()[4].querySelector('[data-tono="ok"]')?.textContent?.trim()).toBe('En uso');
    expect(minis()[2].querySelector('.marcas')).toBeNull();
    for (const m of minis()) {
      expect(m.textContent).not.toMatch(/sirve/i);
    }
  });

  it('la abierta lleva aria-current, y tocar otra pide abrirla', () => {
    expect(minis().map((m) => m.getAttribute('aria-current'))).toEqual([
      null,
      null,
      null,
      'true',
      null,
    ]);
    minis()[1].click();
    expect(a().abiertas).toEqual(['v4']);

    a().abierta.set('v4');
    f.detectChanges();
    expect(minis()[1].getAttribute('aria-current')).toBe('true');
    expect(minis()[3].getAttribute('aria-current')).toBeNull();
  });

  it('«Generar 4 nuevas con IA» es una acción principal, con su icono', () => {
    const b = boton('Generar')!;
    expect(b.textContent?.trim()).toBe('Generar 4 nuevas con IA');
    expect(b.classList).toContain('primary');
    expect(b.classList).toContain('con-icono');
    expect(b.querySelector('app-icono svg')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('«Generar» dice antes que son cuatro llamadas a la IA y solo genera al confirmar', () => {
    boton('Generar 4 nuevas con IA')!.click();
    f.detectChanges();
    expect(a().generadas).toBe(0);
    const pregunta = el().querySelector('.confirmar')!;
    expect(texto(pregunta)).toContain('cuatro llamadas a la IA');
    expect(texto(pregunta)).toContain(
      'El espejo · editorial, Lo que recupera · dorado, El caso · claro y El espejo · retrato',
    );
    expect(pregunta.getAttribute('role')).toBe('group');
    expect(pregunta.getAttribute('aria-labelledby')).toBe(pregunta.querySelector('p')!.id);
    expect(document.activeElement).toBe(boton('Generar las cuatro'));

    boton('Cancelar')!.click();
    f.detectChanges();
    expect(el().querySelector('.confirmar')).toBeNull();
    expect(a().generadas).toBe(0);
    expect(document.activeElement).toBe(boton('Generar 4 nuevas con IA'));

    boton('Generar 4 nuevas con IA')!.click();
    f.detectChanges();
    boton('Generar las cuatro')!.click();
    f.detectChanges();
    expect(a().generadas).toBe(1);
    expect(el().querySelector('.confirmar')).toBeNull();
  });

  it('Escape cierra la pregunta sin generar y devuelve el foco a «Generar»', () => {
    boton('Generar')!.click();
    f.detectChanges();
    el()
      .querySelector('.confirmar')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    f.detectChanges();
    expect(el().querySelector('.confirmar')).toBeNull();
    expect(a().generadas).toBe(0);
    expect(document.activeElement).toBe(boton('Generar'));
  });

  it('mientras genera, «Generar» lo dice y no deja pedir otra', () => {
    a().generando.set(true);
    f.detectChanges();
    const b = boton('Generando…')!;
    expect(b.textContent?.trim()).toBe('Generando… puede tardar un minuto');
    // aria-disabled: sigue enfocable mientras dura (T035).
    expect(b.getAttribute('aria-disabled')).toBe('true');
    b.click();
    f.detectChanges();
    expect(el().querySelector('.confirmar')).toBeNull();
  });

  it('confirmar devuelve el foco a «Generar», que lo conserva mientras genera; al acabar, si el aviso se va, el foco no se pierde (T035)', async () => {
    boton('Generar 4 nuevas con IA')!.click();
    f.detectChanges();
    await f.whenStable();
    boton('Generar las cuatro')!.click();
    a().generando.set(true);
    f.detectChanges();
    await f.whenStable();
    expect(document.activeElement).toBe(boton('Generando…'));
    a().generando.set(false);
    f.detectChanges();
    await f.whenStable();
    expect(document.activeElement).toBe(boton('Generar 4 nuevas con IA'));

    // «Reintentar» se va con su aviso cuando salen todas: el foco pasa a «Generar».
    a().aviso.set(
      avisoDeTanda({ fallidas: [{ angulo: 'CASO', diseno: 'CLARO', motivo: 'tiempo_agotado' }] }),
    );
    a().faltaron.set(1);
    f.detectChanges();
    const reintentar = boton('Reintentar la que faltó')!;
    reintentar.focus();
    reintentar.click();
    a().generando.set(true);
    f.detectChanges();
    expect(document.activeElement).toBe(reintentar);
    a().aviso.set(null);
    a().faltaron.set(0);
    a().generando.set(false);
    f.detectChanges();
    await f.whenStable();
    expect(document.activeElement).toBe(boton('Generar 4 nuevas con IA'));
  });

  it('si a la campaña le falta un dato, «Generar» se desactiva con el motivo a la vista', () => {
    a().vista.set({ ...VISTA, faltan: ['FECHA', 'SEDE'] });
    f.detectChanges();
    const b = boton('Generar')!;
    expect(b.disabled).toBe(true);
    const motivo = el().querySelector(`#${b.getAttribute('aria-describedby')}`);
    expect(motivo?.textContent?.trim()).toBe(
      'Para generar falta la fecha y la sede en la campaña.',
    );
  });

  it('si faltó una en la última generación, lo dice y «Reintentar la que faltó» la pide', () => {
    a().aviso.set(
      avisoDeTanda({ fallidas: [{ angulo: 'CASO', diseno: 'CLARO', motivo: 'tiempo_agotado' }] }),
    );
    a().faltaron.set(1);
    f.detectChanges();
    const aviso = el().querySelector('[role="alert"]')!;
    expect(texto(aviso)).toContain('No salió «El caso · claro»: la IA tardó demasiado');

    boton('Reintentar la que faltó')!.click();
    expect(a().reintentos).toBe(1);
    // Reintentar repite la misma petición: no vuelve a preguntar.
    expect(el().querySelector('.confirmar')).toBeNull();
    boton('Escribir a mano')!.click();
    expect(a().escritas).toBe(1);

    a().faltaron.set(2);
    f.detectChanges();
    expect(boton('Reintentar las que faltaron')).toBeDefined();

    a().generando.set(true);
    f.detectChanges();
    expect(boton('Reintentar las que faltaron')!.getAttribute('aria-disabled')).toBe('true');
    boton('Reintentar las que faltaron')!.click();
    boton('Escribir a mano')!.click();
    expect(a().reintentos).toBe(1);
    expect(a().escritas).toBe(1);
  });

  it('avisa de dos titulares iguales, sin ofrecer reintentar', () => {
    a().aviso.set(avisoDeTanda({ titularRepetido: true }));
    f.detectChanges();
    expect(texto(el().querySelector('[role="alert"]'))).toContain(
      'Dos de las versiones salieron con el mismo titular',
    );
    expect(boton('Reintentar')).toBeUndefined();
    expect(boton('Escribir a mano')).toBeUndefined();
  });

  it('si la IA no responde, ofrece escribir a mano', () => {
    a().aviso.set(avisoDeError(new Error('x'), 'generar'));
    f.detectChanges();
    expect(texto(el().querySelector('[role="alert"]'))).toBe(
      'No se pudo generar. Vuelve a intentarlo.',
    );
    expect(boton('Escribir a mano')).toBeUndefined();

    a().aviso.set({ tono: 'aviso', sinIa: true, texto: 'No se pudo generar: la IA no respondió.' });
    f.detectChanges();
    expect(boton('Reintentar')).toBeUndefined();
    expect(boton('Escribir a mano')!.classList).toContain('primary');
  });

  it('campaña archivada: se ven y se abren, pero sin «Generar» ni avisos de generar', () => {
    a().aviso.set(avisoDeTanda({ titularRepetido: true }));
    a().vista.set({ ...VISTA, archivada: true });
    f.detectChanges();
    expect(boton('Generar')).toBeUndefined();
    expect(el().querySelector('.generar')).toBeNull();
    expect(el().querySelector('[role="alert"]')).toBeNull();
    expect(minis()).toHaveLength(5);
    minis()[0].click();
    expect(a().abiertas).toEqual(['v5']);
  });

  it('sin versiones lo dice, y deja generar', () => {
    a().vista.set({ ...VISTA, versionEnUso: null, versiones: [] });
    a().completas.set([]);
    f.detectChanges();
    expect(minis()).toHaveLength(0);
    expect(texto(el().querySelector('.vacia'))).toBe('Todavía no hay versiones.');
    // El título queda, sin la cuenta ni la ayuda para abrirlas.
    expect(texto(el().querySelector('h2.titulo'))).toBe('Versiones de este flyer');
    expect(el().querySelector('.ayuda')).toBeNull();
    expect(boton('Generar 4 nuevas con IA')).toBeDefined();
  });

  it('si la tira cabe no hay flechas; si no cabe, se desplaza con ellas', () => {
    expect(flechas()).toHaveLength(0);

    const p = pista();
    let izquierda = 0;
    Object.defineProperty(p, 'clientWidth', { configurable: true, value: 400 });
    Object.defineProperty(p, 'scrollWidth', { configurable: true, value: 1000 });
    Object.defineProperty(p, 'scrollLeft', { configurable: true, get: () => izquierda });
    const scrollBy = vi.fn();
    (p as unknown as { scrollBy: typeof scrollBy }).scrollBy = scrollBy;
    p.dispatchEvent(new Event('scroll'));
    f.detectChanges();

    const [ant, sig] = flechas();
    expect(ant.getAttribute('aria-label')).toBe('Ver las versiones de la izquierda');
    expect(sig.getAttribute('aria-label')).toBe('Ver las versiones de la derecha');
    expect(sig.getAttribute('aria-controls')).toBe(p.id);
    // En la punta, aria-disabled: la flecha sigue enfocable y no hace nada (T035).
    expect(ant.getAttribute('aria-disabled')).toBe('true');
    expect(sig.getAttribute('aria-disabled')).toBeNull();
    ant.click();
    expect(scrollBy).not.toHaveBeenCalled();

    sig.click();
    expect(scrollBy).toHaveBeenCalledWith(expect.objectContaining({ left: 320 }));

    izquierda = 600;
    p.dispatchEvent(new Event('scroll'));
    f.detectChanges();
    expect(ant.getAttribute('aria-disabled')).toBeNull();
    expect(sig.getAttribute('aria-disabled')).toBe('true');
    sig.focus();
    sig.click();
    expect(scrollBy).toHaveBeenCalledTimes(1);
    expect(document.activeElement).toBe(sig);
    ant.click();
    expect(scrollBy).toHaveBeenLastCalledWith(expect.objectContaining({ left: -320 }));
  });

  // ---- T029: cada miniatura con su maquetación

  /** El `<g data-bloque>` del titular en la miniatura de la vN. */
  const titularDe = (n: number) =>
    minis()
      .find((m) => texto(m.querySelector('strong'))?.startsWith(`v${n} ·`))
      ?.querySelector('svg > g[data-bloque="titular"]');

  it('cada miniatura usa la maquetación de su resumen en el formato elegido; sin fila, la del diseño', () => {
    a().vista.set({
      ...VISTA,
      versiones: RESUMEN.map((r) =>
        r.id === 'v4'
          ? {
              ...r,
              maquetaciones: [
                {
                  formato: 'HISTORIA',
                  revision: 2,
                  bloques: { titular: { x: 40, y: 600 } },
                  fondo: null,
                },
              ],
            }
          : r,
      ),
    });
    f.detectChanges();
    // En vertical la v4 no tiene fila: el SVG de la 003, sin bloques marcados.
    expect(titularDe(4)).toBeNull();

    a().formato.set('historia');
    f.detectChanges();
    expect(titularDe(4)?.getAttribute('transform')).toMatch(/^translate\(40 600\) scale\(1\)/);
    // Las demás siguen con la de su diseño.
    expect(titularDe(3)).toBeNull();
  });

  it('la versión ya abierta usa la maquetación que se ve en el editor, aunque el resumen no la traiga', () => {
    const vistas: string[] = [];
    a().maquetacionDe.set((id, formato) => {
      vistas.push(`${id}|${formato}`);
      return id === 'v2' ? { bloques: { titular: { escala: 1.5 } }, fondo: null } : null;
    });
    f.detectChanges();
    expect(titularDe(2)?.getAttribute('transform')).toContain('scale(1.5)');
    expect(titularDe(4)).toBeNull();
    expect(vistas).toContain('v2|vertical');
  });
});
