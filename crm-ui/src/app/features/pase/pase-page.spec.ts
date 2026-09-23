import { describe, expect, it } from 'vitest';
import { PasePage, slugInicial } from './pase-page';

describe('PasePage · enlace WhatsApp del bot y sesiones', () => {
  // Instanciamos el componente aprovechando los métodos protegidos
  class TestPasePage extends PasePage {
    public testEnlaceWhatsApp(e: { sesion: string; nombre: string }): string {
      return this.enlaceWhatsApp(e);
    }

    public testSesionCerrada(ev: { dias: Array<{ fecha: string }> }): boolean {
      return this.sesionCerrada(ev as any);
    }
  }

  it('genera el enlace wa.me apuntando al bot con el nombre y la sesión', () => {
    // Instanciamos sin inyectores pesados para probar lógica pura
    const page = Object.create(TestPasePage.prototype) as TestPasePage;
    const url = page.testEnlaceWhatsApp({
      sesion: 'Poder Creador · Sáb 19',
      nombre: 'Luis Rodrigo Pérez',
    });

    expect(url).toContain('https://wa.me/51928439930?text=');
    expect(url).toContain(
      encodeURIComponent('¡Hola! Ya completé mi registro para Poder Creador · Sáb 19. Mi nombre es Luis Rodrigo Pérez.'),
    );
  });

  it('marca sesiones anteriores a hoy como cerradas', () => {
    const page = Object.create(TestPasePage.prototype) as TestPasePage;

    // Pasado
    expect(page.testSesionCerrada({ dias: [{ fecha: '2020-01-01' }] })).toBe(true);

    // Futuro lejano
    expect(page.testSesionCerrada({ dias: [{ fecha: '2099-12-31' }] })).toBe(false);
  });
});

describe('PasePage · evento pedido por el enlace', () => {
  const abiertos = [{ slug: 'dirige-18' }, { slug: 'poder-19' }];

  it('preselecciona el evento del enlace si está abierto', () => {
    expect(slugInicial(abiertos, 'poder-19')).toBe('poder-19');
  });

  it('cae al primero abierto si el pedido cerró, no existe o no viene', () => {
    expect(slugInicial(abiertos, 'ya-paso')).toBe('dirige-18');
    expect(slugInicial(abiertos, null)).toBe('dirige-18');
    expect(slugInicial([], 'poder-19')).toBe('');
  });
});
