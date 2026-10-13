/**
 * Diseño simulado (--simular): no llama al modelo. Copia el evento de ejemplo si existe (menos sus datos;
 * sus fotos de relleno sí, porque su landing las usa) o escribe una landing mínima que usa el kit, para
 * probar el recorrido completo sin gastar.
 */
import fs from 'node:fs';
import path from 'node:path';
import type { Preparado } from './brief.ts';
import { rutas } from './rutas.ts';
import { tokensVacios } from './costo.ts';
import type { ResultadoDiseno } from './disenar.ts';

const NO_COPIAR = new Set(['evento.json', 'cuestionario.json']);

function copiarSinDatos(origen: string, destino: string) {
  fs.mkdirSync(destino, { recursive: true });
  for (const e of fs.readdirSync(origen, { withFileTypes: true })) {
    if (NO_COPIAR.has(e.name)) continue;
    const o = path.join(origen, e.name), d = path.join(destino, e.name);
    if (e.isDirectory()) copiarSinDatos(o, d); else fs.copyFileSync(o, d);
  }
}

const TEMA = `:root {
  --rn-fondo: #070b16; --rn-superficie: #101830; --rn-borde: #22305a; --rn-texto: #eef3ff; --rn-texto-suave: #a5b3d1;
  --rn-acento: #4fb3ff; --rn-acento-texto: #03132b;
  --rn-fuente-titulos: system-ui, sans-serif; --rn-fuente-texto: system-ui, sans-serif;
  --rn-radio: 16px; --rn-radio-boton: 999px; --rn-sombra-boton: 0 8px 24px -8px var(--rn-acento);
}
`;

const landing = (enLinea: boolean) => `---
import Base from '../../../kit/Base.astro';
import Dato from '../../../kit/Dato.astro';
import BotonRegistro from '../../../kit/BotonRegistro.astro';
import Registro from '../../../kit/registro/Registro.astro';
const { evento } = Astro.locals.rn;
---
<Base>
  <main>
    <section data-seccion="portada">
      <p><Dato campo="ciudad" /> · <Dato campo="fecha" formato="largo" /> · <Dato campo="hora_inicio" /></p>
      <h1>{evento.campana}</h1>
      <p><Dato campo="lugar" /></p>
      <BotonRegistro>Reservar mi lugar</BotonRegistro>
    </section>
    <section data-seccion="registro">
      ${enLinea ? '<Registro />' : '<BotonRegistro>Solicitar mi acceso</BotonRegistro>'}
    </section>
  </main>
</Base>
`;

export function simularDiseno(p: Preparado): ResultadoDiseno {
  const r = rutas(p.brief.evento);
  const ejemplo = path.join(r.eventos, 'ejemplo');
  const conEjemplo = fs.existsSync(path.join(ejemplo, 'landing/Landing.astro')) && p.brief.evento !== 'ejemplo';
  if (conEjemplo) {
    copiarSinDatos(ejemplo, r.evento);
    for (const v of p.brief.variantes.slice(1)) {
      if (!fs.existsSync(path.join(r.evento, v, 'Landing.astro'))) copiarSinDatos(path.join(ejemplo, 'landing'), path.join(r.evento, v));
    }
  } else {
    fs.mkdirSync(path.join(r.evento, 'landing'), { recursive: true });
    fs.writeFileSync(path.join(r.evento, 'tema.css'), TEMA);
    fs.writeFileSync(path.join(r.evento, 'landing/Landing.astro'), landing(p.evento.registro.modo === 'corto'));
    for (const v of p.brief.variantes.slice(1)) {
      fs.mkdirSync(path.join(r.evento, v), { recursive: true });
      fs.writeFileSync(path.join(r.evento, v, 'Landing.astro'), landing(true));
    }
  }
  return {
    ok: true, mensaje: 'Diseño simulado (sin modelo).', turnos: 0, revisiones: 0, tokens: tokensVacios(), costo_usd: 0, costo_sdk_usd: 0,
    skillCargada: false, denegaciones: [], resumen: conEjemplo ? 'Copia del evento de ejemplo.' : 'Landing mínima con el kit.',
  };
}
