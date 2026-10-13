import { TestBed } from '@angular/core/testing';
import { provideRouter, Route } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { routes } from '../../app.routes';
import { EliminacionDatosPage } from './eliminacion-datos-page';
import { PrivacidadPage } from './privacidad-page';
import { TerminosPage } from './terminos-page';

const CONTACTO = 'renaserlab@gmail.com';

/**
 * Las tres rutas legales tienen que estar accesibles sin contraseña, y el
 * procedimiento de baja que anuncian tiene que ser el que el backend entiende.
 * Son las dos cosas que se rompen en silencio.
 */
describe('Páginas legales · públicas y coherentes con el backend', () => {
  function textoDe(componente: unknown): string {
    // Una prueba puede renderizar varias páginas seguidas, y el módulo de
    // pruebas no se puede reconfigurar una vez instanciado.
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(componente as never);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function ruta(path: string): Route | undefined {
    return routes.find((r) => r.path === path);
  }

  describe('rutas', () => {
    it('las tres están declaradas', () => {
      for (const path of ['privacidad', 'terminos', 'eliminacion-datos']) {
        expect(ruta(path), path).toBeDefined();
        expect(ruta(path)?.loadComponent, path).toBeTypeOf('function');
      }
    });

    it('van antes del comodín, que redirige a una pantalla con contraseña', () => {
      // `**` redirige a /asistentes, que está detrás del basic_auth de Caddy.
      // Declarada después, una ruta legal pediría contraseña.
      const comodin = routes.findIndex((r) => r.path === '**');
      for (const path of ['privacidad', 'terminos', 'eliminacion-datos']) {
        expect(routes.findIndex((r) => r.path === path), path).toBeLessThan(comodin);
      }
    });

    it('ninguna cuelga de un prefijo que Caddy protege', () => {
      // El matcher del Caddyfile es por prefijo: /asistentes*, /metricas*,
      // /conversaciones*. Mover una de estas páginas ahí dentro la cerraría.
      const protegidos = ['asistentes', 'metricas', 'conversaciones'];
      for (const path of ['privacidad', 'terminos', 'eliminacion-datos']) {
        expect(protegidos.some((p) => path.startsWith(p)), path).toBe(false);
      }
    });

    it('se abren sin barra de navegación, como /pase y /entrada', () => {
      for (const path of ['privacidad', 'terminos', 'eliminacion-datos']) {
        expect(ruta(path)?.data?.['fullscreen'], path).toBe(true);
      }
    });
  });

  describe('contenido', () => {
    it('las tres dan el correo de contacto', () => {
      expect(textoDe(PrivacidadPage)).toContain(CONTACTO);
      expect(textoDe(TerminosPage)).toContain(CONTACTO);
      expect(textoDe(EliminacionDatosPage)).toContain(CONTACTO);
    });

    it('privacidad enumera lo que de verdad pide el formulario de /pase', () => {
      const texto = textoDe(PrivacidadPage);
      for (const dato of ['nombre', 'celular', 'correo', 'consentimiento']) {
        expect(texto.toLowerCase(), dato).toContain(dato);
      }
      // El IP del consentimiento se guarda: callarlo sería una omisión.
      expect(texto).toContain('IP');
    });

    it('eliminación lista exactamente las palabras que el bot reconoce', () => {
      // Espejo de TextoBaja.FRASES (whatsapp/domain/TextoBaja.java). Si allí se
      // añade una frase y aquí no, anunciamos una baja que no existe.
      const frases = ['BAJA', 'STOP', 'dar de baja', 'darme de baja', 'no me escribas'];
      const texto = textoDe(EliminacionDatosPage);
      for (const frase of frases) {
        expect(texto, frase).toContain(frase);
      }
    });

    it('eliminación avisa de que la baja bloquea registros futuros', () => {
      // IntakeService rechaza con SUPRIMIDO a un teléfono en supresión global, y
      // no hay forma de deshacerlo desde el producto. Callarlo sería una trampa.
      const texto = textoDe(EliminacionDatosPage);
      expect(texto).toContain('impide que vuelvas a sacar entrada');
      expect(texto).toContain('a mano');
    });

    it('términos dan el número del bot con el que se escribe la gente', () => {
      expect(textoDe(TerminosPage)).toContain('+51 928 439 930');
    });

    describe('TikTok (specs/007, T033)', () => {
      it('privacidad dice qué lee el CRM de la cuenta del centro, que no publica y cómo se borra', () => {
        const texto = textoDe(PrivacidadPage);
        for (const dato of [
          'La cuenta de TikTok del centro',
          'seguidores',
          'vídeos públicos',
          'No publica nada',
          'cifrado',
          'Una foto diaria',
          'Desconectar',
        ]) {
          expect(texto, dato).toContain(dato);
        }
      });

      it('términos y eliminación también hablan de TikTok, con la misma forma de retirarlo', () => {
        const terminos = textoDe(TerminosPage);
        expect(terminos).toContain('La conexión con TikTok');
        expect(terminos).toContain('No publica');
        const eliminacion = textoDe(EliminacionDatosPage);
        expect(eliminacion).toContain('Los datos de TikTok');
        expect(eliminacion).toContain('Eliminar datos de TikTok');
        expect(eliminacion).toContain('Desconectar');
      });

      it('la fecha de arriba dice que se actualizaron', () => {
        for (const pagina of [PrivacidadPage, TerminosPage, EliminacionDatosPage]) {
          expect(textoDe(pagina)).toContain('Última actualización: 13 de octubre de 2026');
        }
      });

      it('siguen públicas: las tres rutas no piden sesión', () => {
        for (const path of ['privacidad', 'terminos', 'eliminacion-datos']) {
          expect(ruta(path)?.canActivate, path).toBeUndefined();
        }
      });
    });
  });
});
