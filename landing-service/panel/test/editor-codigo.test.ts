import { describe, expect, it } from 'vitest';
import { aplicarCambios, htmlAPlantilla, MENSAJES, nuevoNombre, patron, pistasConFormato } from '../src/editor/codigo.ts';

const portada = `---
import Imagen from '../../../kit/Imagen.astro';
import BotonRegistro from '../../../kit/BotonRegistro.astro';
const golpes = [
  { titulo: 'Cambias de estrategia', detalle: "De curso, de socio" },
  { titulo: 'Trabajas más horas', detalle: \`Y te exiges más\` },
];
---
<section data-seccion="portada">
  <h1 class="titulo">
    Crea tu
    reino
  </h1>
  <p class="bajada">Tu negocio &amp; tu vida responden a la misma persona.</p>
  <Imagen src="kelin-ia-estudio-1.png" alt="Retrato de Kelin" />
  <BotonRegistro class="rn-boton">Reservar mi lugar</BotonRegistro>
  <img src="x.png" alt="Reservar mi lugar" />
  <style>.titulo { content: 'Crea tu reino' }</style>
  <ol>{golpes.map(g => <li><span>{g.titulo}</span><span>{g.detalle}</span></li>)}</ol>
</section>`;
const reserva = `<section data-seccion="reserva">
  <h2>Reservar mi lugar</h2>
  <Encabezado titulo="Lo que vas a construir" />
  <BotonRegistro>Reservar mi lugar</BotonRegistro>
</section>`;
const textos = `export const frases = ['Ningún reino crece más que quien lo dirige.'];\n`;

const archivos = () => new Map([
  ['secciones/Portada.astro', portada],
  ['secciones/Reserva.astro', reserva],
  ['textos.ts', textos],
]);
const medios = new Set(['kelin-ia-estudio-1.png', 'kelin-ia-estudio-4.png', 'marca/fotos/kelin/2-1-.png']);
const texto = (antes: string, despues: string, extra = {}) => aplicarCambios(archivos(), [{ antes, despues, ...extra }], [], medios);

describe('cambiar textos en el código del evento', () => {
  it('en la plantilla, aunque el código tenga saltos de línea y entidades', async () => {
    let r = await texto('Crea tu reino', 'Construye tu reino');
    expect(r.errores).toEqual([]);
    const p = r.archivos.get('secciones/Portada.astro')!;
    expect(p).toContain('<h1 class="titulo">\n    Construye tu reino\n  </h1>');
    // El CSS de <style> no es texto de la página: no se toca.
    expect(p).toContain("content: 'Crea tu reino'");
    r = await texto('Tu negocio & tu vida responden a la misma persona.', 'Tu negocio y tu vida {son} <uno>.');
    expect(r.archivos.get('secciones/Portada.astro')).toContain('<p class="bajada">Tu negocio y tu vida &#123;son&#125; &lt;uno&gt;.</p>');
  });

  it('en un string del frontmatter, con su comilla escapada', async () => {
    let r = await texto('Cambias de estrategia', "Cambias de 'plan'");
    expect(r.archivos.get('secciones/Portada.astro')).toContain("titulo: 'Cambias de \\'plan\\''");
    r = await texto('De curso, de socio', 'De "curso"');
    expect(r.archivos.get('secciones/Portada.astro')).toContain('detalle: "De \\"curso\\""');
    r = await texto('Y te exiges más', 'Te exiges ${más}');
    expect(r.archivos.get('secciones/Portada.astro')).toContain('detalle: `Te exiges \\${más}`');
    r = await texto('Ningún reino crece más que quien lo dirige.', 'Ningún reino crece más que tú.');
    expect(r.archivos.get('textos.ts')).toBe("export const frases = ['Ningún reino crece más que tú.'];\n");
  });

  it('en el atributo de un componente; si trae su comilla, pasa a expresión', async () => {
    let r = await texto('Lo que vas a construir', 'Lo que vas a crear');
    expect(r.archivos.get('secciones/Reserva.astro')).toContain('<Encabezado titulo="Lo que vas a crear" />');
    r = await texto('Lo que vas a construir', 'Lo que "tú" vas a crear');
    expect(r.archivos.get('secciones/Reserva.astro')).toContain('<Encabezado titulo={"Lo que \\"tú\\" vas a crear"} />');
  });

  it('si aparece varias veces pregunta; con todas: true cambia todas (pero no el alt de una etiqueta HTML)', async () => {
    let r = await texto('Reservar mi lugar', 'Quiero mi lugar');
    expect(r.ambiguos).toEqual([{ indice: 0, tipo: 'texto', ocurrencias: 3 }]);
    expect(r.archivos.size).toBe(0);
    r = await texto('Reservar mi lugar', 'Quiero mi lugar', { todas: true });
    expect(r.archivos.get('secciones/Reserva.astro')).toBe(reserva.replaceAll('Reservar mi lugar', 'Quiero mi lugar'));
    expect(r.archivos.get('secciones/Portada.astro')).toContain('<BotonRegistro class="rn-boton">Quiero mi lugar</BotonRegistro>');
    expect(r.archivos.get('secciones/Portada.astro')).toContain('alt="Reservar mi lugar"');
  });

  it('la pista del elemento elige la ocurrencia de su archivo o de su elemento', async () => {
    // El <h2> de Reserva.astro (línea 2, columna 3): su archivo lo tiene dos veces, pero solo una dentro del elemento.
    const r = await texto('Reservar mi lugar', 'Separa tu lugar', { pista: 'secciones/Reserva.astro:2:3' });
    expect(r.ambiguos).toEqual([]);
    expect(r.archivos.get('secciones/Reserva.astro')).toContain('<h2>Separa tu lugar</h2>\n  <Encabezado titulo="Lo que vas a construir" />\n  <BotonRegistro>Reservar mi lugar</BotonRegistro>');
    // Una pista del kit (fuera del evento) no ayuda.
    expect((await texto('Reservar mi lugar', 'X', { pista: '../../kit/BotonRegistro.astro:3:1' })).ambiguos).toHaveLength(1);
  });

  it('explica cuando no se puede: no está, vacío, demasiado largo', async () => {
    expect((await texto('Sábado 14 de noviembre', 'Domingo')).errores).toEqual([{ indice: 0, tipo: 'texto', mensaje: MENSAJES.noEsta }]);
    expect((await texto('Crea tu reino', '   ')).errores[0].mensaje).toBe(MENSAJES.vacio);
    expect((await texto('Crea tu reino', 'x'.repeat(2001))).errores[0].mensaje).toBe(MENSAJES.largo);
    // Todo o nada: con un error, no se escribe ninguno de los otros cambios.
    const r = await aplicarCambios(archivos(), [{ antes: 'Crea tu reino', despues: 'Otro' }, { antes: 'No existe', despues: 'X' }], [], medios);
    expect(r.archivos.size).toBe(0);
    expect(r.errores).toEqual([{ indice: 1, tipo: 'texto', mensaje: MENSAJES.noEsta }]);
  });

  it('dos ediciones seguidas del mismo texto valen como una; saltos de línea se vuelven espacios', async () => {
    const r = await aplicarCambios(archivos(), [{ antes: 'Crea tu reino', despues: 'Uno' }, { antes: 'Uno', despues: 'Dos\nlíneas' }], [], medios);
    expect(r.errores).toEqual([]);
    expect(r.archivos.get('secciones/Portada.astro')).toContain('Dos líneas');
  });

  it('el patrón ignora espacios y entidades', () => {
    const re = new RegExp(patron("Tu negocio & l'amour"));
    expect(re.test("Tu   negocio\n &amp; l\\'amour")).toBe(true);
    expect(re.test('Tu negocio &nbsp;&amp; l&#39;amour')).toBe(true);
  });
});

describe('cambiar fotos', () => {
  it('cambia el src del <Imagen> por una del evento o de la marca', async () => {
    let r = await aplicarCambios(archivos(), [], [{ antes: 'kelin-ia-estudio-1.png', despues: 'kelin-ia-estudio-4.png' }], medios);
    expect(r.archivos.get('secciones/Portada.astro')).toContain('<Imagen src="kelin-ia-estudio-4.png" alt="Retrato de Kelin" />');
    r = await aplicarCambios(archivos(), [], [{ antes: 'kelin-ia-estudio-1.png', despues: 'marca/fotos/kelin/2-1-.png' }], medios);
    expect(r.archivos.get('secciones/Portada.astro')).toContain('<Imagen src="marca/fotos/kelin/2-1-.png"');
  });

  it('no acepta fotos que no existen ni fotos que no están en el código', async () => {
    let r = await aplicarCambios(archivos(), [], [{ antes: 'kelin-ia-estudio-1.png', despues: 'otra.png' }], medios);
    expect(r.errores).toEqual([{ indice: 0, tipo: 'foto', mensaje: MENSAJES.fotoNoExiste('otra.png') }]);
    r = await aplicarCambios(archivos(), [], [{ antes: '../../etc/passwd', despues: 'kelin-ia-estudio-4.png' }], medios);
    expect(r.errores[0].mensaje).toBe(MENSAJES.fotoNoEsta);
    r = await aplicarCambios(archivos(), [], [{ antes: 'x.png', despues: 'kelin-ia-estudio-4.png' }], medios);
    expect(r.errores[0].mensaje).toBe(MENSAJES.fotoNoEsta);
  });
});

describe('el nombre del evento', () => {
  const NOMBRE = 'Sistema de Alto Rendimiento';
  const archivos = () => new Map([['landing/Landing.astro', '---\nconst { evento } = contexto(Astro);\n---\n<h1>{evento.campana}</h1>']]);

  it('reconoce el nombre entero o un pedazo de palabras completas', () => {
    expect(nuevoNombre(NOMBRE, NOMBRE, 'Sistema de Alto Impacto')).toBe('Sistema de Alto Impacto');
    expect(nuevoNombre('Crea tu reino', 'reino', 'imperio')).toBe('Crea tu imperio');
    expect(nuevoNombre('Crea tu reino', ' Crea  tu ', 'Construye tu')).toBe('Construye tu reino');
    expect(nuevoNombre('Crea tu reino', 'rein', 'x')).toBeNull();
    expect(nuevoNombre('Crea tu reino', 'Otra cosa', 'x')).toBeNull();
  });

  it('pide confirmación sin tocar nada; confirmado, devuelve el nombre nuevo', async () => {
    const cambio = { antes: NOMBRE, despues: 'Sistema de Alto Impacto' };
    const r1 = await aplicarCambios(archivos(), [cambio], [], new Set(), NOMBRE);
    expect(r1.porConfirmar).toEqual([{ indice: 0, campo: 'campana', antes: NOMBRE, despues: 'Sistema de Alto Impacto' }]);
    expect(r1.errores).toEqual([]);
    expect(r1.archivos.size).toBe(0);
    expect(r1.campana).toBeUndefined();
    const r2 = await aplicarCambios(archivos(), [{ ...cambio, dato: 'campana' }], [], new Set(), NOMBRE);
    expect(r2).toMatchObject({ errores: [], ambiguos: [], porConfirmar: [], campana: 'Sistema de Alto Impacto' });
    const r3 = await aplicarCambios(archivos(), [{ antes: 'Otra cosa', despues: 'x' }], [], new Set(), NOMBRE);
    expect(r3.errores).toEqual([{ indice: 0, tipo: 'texto', mensaje: MENSAJES.noEsta }]);
  });

  it('dos pedazos del nombre se cambian uno detrás del otro', async () => {
    const r = await aplicarCambios(archivos(), [{ antes: 'Crea tu', despues: 'Construye tu', dato: 'campana' }, { antes: 'reino', despues: 'imperio', dato: 'campana' }], [], new Set(), 'Crea tu reino');
    expect(r.campana).toBe('Construye tu imperio');
  });
});

describe('negrita y saltos de línea', () => {
  const SECCION = `---
const xs = ['De una lista'];
---
<section data-seccion="problema">
  <h2 class="t">Construyes hacia afuera. <strong>El cimiento</strong> está adentro.</h2>
  <p>Hola {nombre}</p>
  <h3>{xs[0]}</h3>
  <p class="c">Él dijo &amp; más<br />adiós</p>
  <Boton>Reservar</Boton>
  <p><span>Suelto</span></p>
</section>`;
  const archivos = () => new Map([['secciones/Problema.astro', SECCION]]);
  const H2 = 'secciones/Problema.astro:5:3', C = 'secciones/Problema.astro:8:3';

  it('solo ofrece formato en elementos escritos directo en la plantilla', async () => {
    expect(await pistasConFormato(archivos())).toEqual([H2, C, 'secciones/Problema.astro:10:6'].sort());
  });

  it('convierte el HTML del editor a código de plantilla, y rechaza lo demás', () => {
    expect(htmlAPlantilla('Hola<br/>mundo')).toEqual({ fuente: 'Hola<br />mundo', texto: 'Hola mundo' });
    expect(htmlAPlantilla('a <b>b</b> <i>c</i>')).toEqual({ fuente: 'a <strong>b</strong> <em>c</em>', texto: 'a b c' });
    expect(htmlAPlantilla('<strong></strong>x &amp; {y} &lt;z&gt;')).toEqual({ fuente: 'x &amp; &#123;y&#125; &lt;z&gt;', texto: 'x & {y} <z>' });
    for (const malo of ['<a href="x">x</a>', '<strong>sin cerrar', '<span>x</span>', '<strong class="a">x</strong>', '</em>x', 'a > b', '<br>x</br>'])
      expect(htmlAPlantilla(malo), malo).toBeNull();
  });

  it('reemplaza el contenido del elemento, con tildes y entidades', async () => {
    const r = await aplicarCambios(archivos(), [
      { antes: 'Construyes hacia afuera. El cimiento está adentro.', despues: 'Tu reino empieza por ti y {nada} <x>', pista: H2, html: 'Tu reino <b>empieza</b> por ti<br>y &amp; {nada} &lt;x&gt;' },
      { antes: 'Él dijo & más adiós', despues: 'Él dijo más', pista: C, html: 'Él <strong>dijo</strong> más' },
    ], [], new Set());
    expect(r.errores).toEqual([]);
    const nuevo = r.archivos.get('secciones/Problema.astro')!;
    expect(nuevo).toContain('<h2 class="t">Tu reino <strong>empieza</strong> por ti<br />y &amp; &#123;nada&#125; &lt;x&gt;</h2>');
    expect(nuevo).toContain('<p class="c">Él <strong>dijo</strong> más</p>');
    expect(nuevo).toContain('<p>Hola {nombre}</p>');
  });

  it('rechaza formato donde no se puede y lo que no es negrita, cursiva o salto', async () => {
    const r = await aplicarCambios(archivos(), [
      { antes: 'De una lista', despues: 'x', pista: 'secciones/Problema.astro:7:3', html: '<strong>x</strong>' },
      { antes: 'Hola', despues: 'x', pista: 'secciones/Problema.astro:6:3', html: 'x<br>y' },
      { antes: 'Construyes hacia afuera. El cimiento está adentro.', despues: 'x', pista: H2, html: '<a href="https://x.y">x</a>' },
      { antes: 'Otro texto que ya no está', despues: 'x', pista: C, html: 'x' },
      { antes: 'Suelto', despues: '', pista: 'secciones/Problema.astro:10:6', html: '<strong> </strong>' },
    ], [], new Set());
    expect(r.errores.map(e => [e.indice, e.mensaje])).toEqual([
      [0, MENSAJES.sinFormato], [1, MENSAJES.sinFormato], [2, MENSAJES.formatoNoPermitido], [3, MENSAJES.cambioElCodigo], [4, MENSAJES.vacio],
    ]);
    expect(r.archivos.size).toBe(0);
  });

  it('el texto sin formato sigue igual al lado de uno con formato', async () => {
    const r = await aplicarCambios(archivos(), [
      { antes: 'Él dijo & más adiós', despues: 'x', pista: C, html: 'Él dijo<br>adiós' },
      { antes: 'Reservar', despues: 'Quiero mi lugar' },
    ], [], new Set());
    expect(r.errores).toEqual([]);
    const nuevo = r.archivos.get('secciones/Problema.astro')!;
    expect(nuevo).toContain('<p class="c">Él dijo<br />adiós</p>');
    expect(nuevo).toContain('<Boton>Quiero mi lugar</Boton>');
  });
});
