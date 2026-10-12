/**
 * El PNG del flyer, idéntico a la vista previa (specs/003, FR-025, SC-004, T034). Sigue a
 * `serializarConFuentes` de UHGO (`RenaserUHGO/src/app/(app)/campanas/[campanaId]/flyer/panel.tsx`)
 * con dos cambios que pide la tarea:
 *
 * 1. Antes de nada espera a que el navegador tenga las letras (Instrument Serif normal y cursiva,
 *    Geist Variable y la Playfair Display negrita del dorado), con un tope de 5 s. Si no las tiene, **no descarga** y lo dice: un PNG con la
 *    letra del sistema cambia el ancho del titular y ya no es el de la vista previa.
 * 2. Incrusta **todas** las reglas `@font-face` de cada familia que pide el SVG (Fontsource reparte
 *    cada una en varios subconjuntos: latin, latin-ext…), leídas de `document.styleSheets` porque la
 *    build pone hash a los archivos. Si falta la de alguna, no descarga. UHGO solo incrustaba la
 *    primera de cada lista y, si no la encontraba, seguía: por eso su PNG salía con la letra del
 *    sistema.
 *
 * Una imagen que no sea `data:` se lee y se incrusta, como en UHGO: la pieza descargada no depende
 * de nada externo. Lo normal es que la foto o el fondo ya lleguen como `data:` (`blobADataUri`).
 *
 * El acceso al navegador va en un `Entorno` inyectable, para poder probarlo sin uno.
 */

/** No se descarga porque falta una letra: se avisa con este mensaje. */
export class SinLetras extends Error {
  constructor(mensaje: string) {
    super(mensaje);
    this.name = 'SinLetras';
  }
}

/** Una regla `@font-face` de las hojas de la página, ya leída. */
export interface ReglaFuente {
  familia: string;
  cssText: string;
  /** El primer `url(...)` de su `src`, tal como está escrito. */
  url: string;
  /** Contra qué se resuelve la URL: la hoja de estilos o la página. */
  base: string;
}

export interface Entorno {
  /** `true` si el navegador tiene cargadas todas estas fuentes antes del tope. */
  esperarFuentes(fuentes: string[], topeMs: number): Promise<boolean>;
  reglas(): ReglaFuente[];
  leer(url: string): Promise<Blob>;
  /** Dibuja el SVG en un lienzo del tamaño exacto y lo exporta como PNG. */
  rasterizar(svg: string, ancho: number, alto: number): Promise<Blob>;
}

/** Las que carga la consola (T001, T058) y piden los diseños de la plantilla (T015, T059). */
export const FUENTES = [
  "400 16px 'Instrument Serif'",
  "italic 400 16px 'Instrument Serif'",
  "400 16px 'Geist Variable'",
  "700 16px 'Playfair Display'",
];
export const TOPE_FUENTES_MS = 5000;

export async function exportarPng(
  svg: string,
  entorno: Entorno = entornoNavegador(),
): Promise<Blob> {
  if (!(await entorno.esperarFuentes(FUENTES, TOPE_FUENTES_MS))) {
    throw new SinLetras(
      'La tipografía del flyer no terminó de cargar: no se descarga para que el PNG no salga con otra letra. Vuelve a intentarlo.',
    );
  }
  const completo = await svgAutonomo(svg, entorno);
  const raiz = parsear(svg);
  const ancho = Number(raiz.getAttribute('width')) || 1080;
  const alto = Number(raiz.getAttribute('height')) || 1350;
  return entorno.rasterizar(completo, ancho, alto);
}

/** El SVG con sus letras y sus imágenes dentro: se puede abrir o rasterizar sin la consola. */
export async function svgAutonomo(svg: string, entorno: Entorno): Promise<string> {
  const raiz = parsear(svg);
  const familias = new Set<string>();
  raiz.querySelectorAll('[font-family]').forEach((el) => {
    const primera = el.getAttribute('font-family')?.split(',')[0]?.replace(/['"]/g, '').trim();
    if (primera) {
      familias.add(primera);
    }
  });

  const todas = entorno.reglas();
  const reglas: string[] = [];
  for (const familia of familias) {
    const suyas = todas.filter((r) => r.familia === familia);
    if (!suyas.length) {
      throw new SinLetras(
        `No se encontró la letra «${familia}» en la consola: no se descarga para que el PNG no salga con otra.`,
      );
    }
    for (const regla of suyas) {
      let datos: string;
      try {
        datos = await blobADataUri(
          await entorno.leer(new URL(regla.url, regla.base).href),
          'font/woff2',
        );
      } catch {
        throw new SinLetras(
          `No se pudo leer la letra «${familia}»: no se descarga para que el PNG no salga con otra.`,
        );
      }
      reglas.push(regla.cssText.replace(regla.url, datos));
    }
  }
  if (reglas.length) {
    const estilo = raiz.ownerDocument.createElementNS('http://www.w3.org/2000/svg', 'style');
    estilo.textContent = reglas.join('\n');
    raiz.insertBefore(estilo, raiz.firstChild);
  }

  for (const img of Array.from(raiz.querySelectorAll('image'))) {
    const href = img.getAttribute('href') ?? '';
    if (href && !href.startsWith('data:')) {
      img.setAttribute('href', await blobADataUri(await entorno.leer(href)));
    }
  }
  return new XMLSerializer().serializeToString(raiz);
}

/** Un `Blob` como `data:`. Con `tipo`, se usa ese en vez del que traiga el blob. */
export function blobADataUri(blob: Blob, tipo?: string): Promise<string> {
  return new Promise((listo, falla) => {
    const lector = new FileReader();
    lector.onload = () => {
      const texto = String(lector.result);
      listo(tipo ? texto.replace(/^data:[^;,]*/, `data:${tipo}`) : texto);
    };
    lector.onerror = () => falla(lector.error);
    lector.readAsDataURL(blob);
  });
}

function parsear(svg: string): Element {
  return new DOMParser().parseFromString(svg, 'image/svg+xml').documentElement;
}

/** El navegador de verdad. */
export function entornoNavegador(): Entorno {
  return {
    async esperarFuentes(fuentes, topeMs) {
      const cargar = Promise.all(fuentes.map((f) => document.fonts.load(f))).then((r) =>
        r.every((caras) => caras.length > 0),
      );
      const tope = new Promise<boolean>((listo) => setTimeout(() => listo(false), topeMs));
      return Promise.race([cargar.catch(() => false), tope]);
    },
    reglas() {
      const reglas: ReglaFuente[] = [];
      for (const hoja of Array.from(document.styleSheets)) {
        let lista: CSSRuleList;
        try {
          lista = hoja.cssRules;
        } catch {
          continue; // una hoja de otro origen no se puede leer
        }
        for (const regla of Array.from(lista)) {
          if (!(regla instanceof CSSFontFaceRule)) {
            continue;
          }
          const url = /url\(["']?([^"')]+)["']?\)/.exec(regla.style.getPropertyValue('src'))?.[1];
          if (url) {
            reglas.push({
              familia: regla.style.getPropertyValue('font-family').replace(/['"]/g, '').trim(),
              cssText: regla.cssText,
              url,
              base: hoja.href ?? location.href,
            });
          }
        }
      }
      return reglas;
    },
    async leer(url) {
      const r = await fetch(url);
      if (!r.ok) {
        throw new Error(`${r.status} al leer ${url}`);
      }
      return r.blob();
    },
    async rasterizar(svg, ancho, alto) {
      const img = new Image();
      await new Promise((listo, falla) => {
        img.onload = listo;
        img.onerror = () => falla(new Error('El navegador no pudo dibujar el flyer'));
        // Sin base64: con una foto de 7 MB dentro, convertirlo byte a byte desbordaría la pila.
        img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
      });
      const lienzo = document.createElement('canvas');
      lienzo.width = ancho;
      lienzo.height = alto;
      const ctx = lienzo.getContext('2d');
      if (!ctx) {
        throw new Error('El navegador no pudo crear el lienzo del PNG');
      }
      ctx.drawImage(img, 0, 0, ancho, alto);
      return new Promise((listo, falla) =>
        lienzo.toBlob(
          (b) => (b ? listo(b) : falla(new Error('El navegador no pudo exportar el PNG'))),
          'image/png',
        ),
      );
    },
  };
}
