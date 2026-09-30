import { TestBed } from '@angular/core/testing';
import { guiaDe } from '../../core/campanas/campanas-api';
import { varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { GuiaVariante } from './guia-variante';

describe('guiaDe', () => {
  const actual = (g: ReturnType<typeof guiaDe>) => g.pasos.find((p) => p.estado === 'actual')?.n;

  it('sin HTML, el paso es subir', () => {
    const g = guiaDe(varianteDePrueba({ versionVigente: null, versiones: [], revision: null }), null);
    expect(actual(g)).toBe(1);
    expect(g.siguiente.seccion).toBe('subir');
  });

  it('con errores abiertos, el paso es revisar y dice cuántos', () => {
    const g = guiaDe(varianteDePrueba({
      revision: { estado: 'CON_HALLAZGOS', version: 1, motor: 'DETERMINISTA', error: null, hallazgos: [
        { id: 'h1', tipo: 'DIA_SEMANA_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Jueves 18',
          esperado: 'viernes', sugerencia: 'Viernes 18', estado: 'ABIERTO', motivoDescarte: null },
        { id: 'h2', tipo: 'OFRECE_OTROS_DIAS', severidad: 'AVISO', origen: 'DETERMINISTA', fragmento: 'x',
          esperado: 'y', sugerencia: 'z', estado: 'ABIERTO', motivoDescarte: null },
      ] },
    }), null);
    expect(actual(g)).toBe(2);
    expect(g.siguiente.tono).toBe('mal');
    expect(g.siguiente.texto).toContain('1 error ');
  });

  it('revisada y sin aprobar: aprobar; el paso 1 y 2 quedan hechos', () => {
    const g = guiaDe(varianteDePrueba(), null);
    expect(actual(g)).toBe(3);
    expect(g.pasos.slice(0, 2).every((p) => p.estado === 'hecho')).toBe(true);
    expect(g.siguiente.boton).toBe('Aprobar');
  });

  it('mapeo sin confirmar: pide confirmar los días antes de aprobar', () => {
    const v = varianteDePrueba();
    const g = guiaDe({ ...v, mapeo: v.mapeo.map((m) => ({ ...m, confirmado: false })) }, null);
    expect(g.siguiente.boton).toBe('Confirmar y aprobar');
  });

  it('aprobada: todos los pasos hechos y lo que sigue es descargar y compartir', () => {
    const g = guiaDe(varianteDePrueba({ versionAprobada: 1 }), null);
    expect(g.pasos.every((p) => p.estado === 'hecho')).toBe(true);
    expect(g.siguiente.seccion).toBe('compartir');
  });
});

describe('GuiaVariante', () => {
  it('pinta los cuatro pasos y el botón de lo que sigue lleva a su sección', () => {
    const f = TestBed.createComponent(GuiaVariante);
    f.componentRef.setInput('guia', guiaDe(varianteDePrueba(), null));
    let destino = '';
    f.componentInstance.ir.subscribe((s) => (destino = s));
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    expect(el.querySelectorAll('.pasos li').length).toBe(4);
    expect(el.querySelector('[aria-current="step"]')?.textContent).toContain('Aprobar');
    (el.querySelector('.siguiente button') as HTMLButtonElement).click();
    expect(destino).toBe('aprobar');
  });
});
