/// <reference types="node" />
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';

/**
 * El rediseño (specs/004, T016) solo viste el marco del escáner: el fondo mientras se escanea,
 * el acceso a la consola y el visor. Los tres veredictos que se leen en la puerta (verde,
 * amarillo y rojo) siguen pintados con sus --puerta-*, cuyos valores vigila contraste.spec.ts.
 *
 * Se lee la fuente en vez de montar el componente: montarlo abre la cámara, la cola de
 * escaneos y la clave pública, y nada de eso cambia aquí. Si alguien toca un veredicto, falla.
 */

function fuente(): string {
  const candidatos = [
    resolve(process.cwd(), 'src/app/features/checkin/scanner.ts'),
    resolve(process.cwd(), 'crm-ui/src/app/features/checkin/scanner.ts'),
  ];
  const ruta = candidatos.find((c) => existsSync(c));
  if (!ruta) throw new Error(`No encuentro scanner.ts desde ${process.cwd()}`);
  return readFileSync(ruta, 'utf8');
}

describe('escáner: marco nuevo, veredictos intactos (specs/004, T016)', () => {
  const s = fuente();

  it('el verde y el rojo siguen con sus tokens de la puerta', () => {
    expect(s).toContain("&[data-veredicto='VALIDO'] { background: var(--puerta-ok); color: var(--puerta-ok-texto); }");
    expect(s).toContain("&[data-veredicto='INVALIDO'] { background: var(--puerta-bad); color: var(--puerta-bad-texto); }");
  });

  it('el amarillo sigue invirtiendo el texto', () => {
    expect(s).toMatch(
      /&\[data-veredicto='YA_ESCANEADO'\] \{\s+background: var\(--puerta-warn\);\s+color: var\(--puerta-warn-texto\);/,
    );
  });

  it('mientras escanea, el fondo es el marino de la consola', () => {
    expect(s).toMatch(/\.puerta \{[^}]*background: var\(--lateral-fondo\);/);
    expect(s).not.toContain('#18181b');
  });

  it('el acceso a la consola y «Registrar a mano» miden 44 px, como cualquier control táctil', () => {
    expect(s).toContain('<a routerLink="/asistentes" class="salir">← Consola</a>');
    expect(s).toMatch(/\.salir \{[^}]*min-height: 2\.75rem;/);
    expect(s).toMatch(/\.via-manual \{[^}]*min-height: 2\.75rem;/);
  });

  it('el visor conserva sus cuatro esquinas y el barrido', () => {
    expect(s).toContain('<i></i><i></i><i></i><i></i>');
    expect(s).toContain('<span class="barrido"></span>');
    expect(s).toContain('border: 3px solid rgb(255 255 255 / 0.9);');
  });
});
