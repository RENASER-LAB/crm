import { describe, expect, it } from 'vitest';
import { FormularioCampana, condicionesDeFormulario, erroresDe, formularioVacio } from './campana-form';
import { tipoDeEvento } from './campanas-evento';
import { textoConfirmar } from './lista-publicar';

// «¿Cómo se cobra?» (specs/018): con el CRM, cada persona recibe su código y el enlace deja de ser obligatorio.

function dePago(modoCobro: FormularioCampana['modoCobro'], enlacePago = ''): FormularioCampana {
  return {
    ...formularioVacio(),
    nombre: 'Taller de pago',
    fechas: [{ clave: 'f1', fecha: '2099-10-30', inicio: '18:00', fin: '21:00', inscritos: 0 }],
    acceso: 'PAGO',
    precio: '30',
    enlacePago,
    modoCobro,
  };
}

describe('Formulario de campaña · cómo se cobra', () => {
  it('con «Cobro del CRM» no pide enlace', () => {
    expect(erroresDe(dePago('CRM')).enlacePago).toBeNull();
  });

  it('con «Enlace externo» el enlace sigue siendo obligatorio', () => {
    expect(erroresDe(dePago('ENLACE_EXTERNO')).enlacePago).toContain('Pega el enlace');
  });

  it('con el CRM no se guarda un enlace aunque quede escrito de antes', () => {
    const c = condicionesDeFormulario(dePago('CRM', 'https://pay.hotmart.com/x'));
    expect(c.modoCobro).toBe('CRM');
    expect(c.enlacePago).toBeNull();
    expect(c.precio).toBe(30);
  });

  it('una campaña gratuita no cobra con nadie', () => {
    const c = condicionesDeFormulario({ ...dePago('CRM'), acceso: 'GRATIS' });
    expect(c.modoCobro).toBe('ENLACE_EXTERNO');
    expect(c.precio).toBeNull();
  });

  it('una campaña nueva arranca con enlace externo, como antes', () => {
    expect(formularioVacio().modoCobro).toBe('ENLACE_EXTERNO');
  });
});

describe('Tipo de evento según sus campañas', () => {
  it('gratuito, de pago o mixto', () => {
    expect(tipoDeEvento([{ acceso: 'GRATIS' }, { acceso: 'GRATIS' }])).toBe('Gratuito');
    expect(tipoDeEvento([{ acceso: 'PAGO' }])).toBe('De pago');
    expect(tipoDeEvento([{ acceso: 'PAGO' }, { acceso: 'GRATIS' }])).toBe('Mixto');
    expect(tipoDeEvento([])).toBeNull();
  });
});

describe('Publicar una campaña que cobra con el CRM', () => {
  it('dice que se enciende la inscripción por WhatsApp y que cada persona recibe su código', () => {
    const texto = textoConfirmar(true, false, false, true);
    expect(texto).toContain('inscripción por WhatsApp');
    expect(texto).toContain('código de pago');
    expect(texto).not.toContain('por su enlace');
  });

  it('con enlace externo sigue igual que antes', () => {
    expect(textoConfirmar(true)).toContain('pagando por su enlace');
  });
});
