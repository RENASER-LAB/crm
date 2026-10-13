import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import {
  ContextoMotivo,
  textoAvisoFicha,
  textoNoDisponible,
  tiempoLegible,
} from '../../core/redes/ficha';
import { AvisoFicha, Cifra, Desglose, FichaFacebook } from '../../core/redes/redes-api';
import { miles, porcentaje } from '../../shared/numeros';
import { FilaCifra, filaDeCifra } from './ficha-instagram';
import { VistaPreviaPublicacion } from './vista-previa-publicacion';

const FACEBOOK: ContextoMotivo = { red: 'FACEBOOK', ambito: 'publicacion' };
const SIN_DATO = '—';

/** Una cifra de la ficha de Facebook: «No disponible en Facebook» y los demás motivos de esta red. */
const fila = (
  clave: string,
  etiqueta: string,
  cifra: Cifra | null | undefined,
  unidad: 'numero' | 'tiempo' = 'numero',
) => filaDeCifra(clave, etiqueta, cifra, unidad, FACEBOOK);

/** Por qué un desglose no tiene partes: su motivo, o lo que se dice si Meta dio la lista vacía. */
function notaDeDesglose(d: Desglose | null | undefined, vacio: string): string {
  if (d?.motivo) return textoNoDisponible(d.motivo, { ...FACEBOOK, detalle: d.detalle });
  return d ? vacio : SIN_DATO;
}

// ------------------------------------------------------------------ reacciones

/** Las reacciones de Facebook por su nombre en español (spec, historia 3). */
const REACCIONES: Record<string, string> = {
  like: 'Me gusta',
  love: 'Me encanta',
  care: 'Me importa',
  wow: 'Me asombra',
  haha: 'Me divierte',
  sorry: 'Me entristece',
  anger: 'Me enoja',
};

/** Una reacción nueva que Meta añada sale con su nombre de Meta. */
export function nombreDeReaccion(clave: string): string {
  return REACCIONES[clave.toLowerCase()] ?? clave;
}

export interface ParteTexto {
  clave: string;
  etiqueta: string;
  texto: string;
}

/**
 * Las reacciones: su total (la suma de los tipos), los tipos de mayor a menor, o el motivo. Sin
 * partes y sin motivo, Meta respondió que no hubo reacciones: el total es un 0 de verdad.
 */
export function reaccionesPorTipo(d: Desglose | null | undefined): {
  total: FilaCifra;
  filas: ParteTexto[];
  nota: string | null;
} {
  const partes = d?.partes ?? [];
  let cifra: Cifra | undefined;
  if (partes.length) cifra = { valor: partes.reduce((s, p) => s + p.valor, 0) };
  else if (d?.motivo) cifra = { motivo: d.motivo, detalle: d.detalle };
  else if (d) cifra = { valor: 0 };
  return {
    total: fila('reacciones', 'Reacciones', cifra),
    filas: partes.map((p) => ({
      clave: p.clave,
      etiqueta: nombreDeReaccion(p.clave),
      texto: miles(p.valor),
    })),
    nota: partes.length ? null : notaDeDesglose(d, 'Nadie reaccionó todavía.'),
  };
}

// ------------------------------------------------------------------ público

export interface PartePublico extends ParteTexto {
  /** El ancho de la barra, de 0 a 100; nulo si falta alguna parte (no se rellena con 0). */
  ancho: number | null;
}

const SEGUIDORES_U_OTROS = [
  { clave: 'seguidores', etiqueta: 'De seguidores de la página' },
  { clave: 'otros', etiqueta: 'De otras personas' },
];
const ORGANICO_O_ANUNCIOS = [
  { clave: 'organico', etiqueta: 'Orgánicas' },
  { clave: 'anuncios', etiqueta: 'De anuncios' },
];

/**
 * Un desglose del público en sus dos partes, siempre en el mismo orden, con su porcentaje del total.
 * Una parte que Meta no dio sale «—» y entonces no se calcula ningún porcentaje (research R9).
 */
export function partesDelPublico(
  d: Desglose | null | undefined,
  esperadas: readonly { clave: string; etiqueta: string }[],
): { filas: PartePublico[]; nota: string | null } {
  const partes = d?.partes ?? [];
  if (!partes.length)
    return { filas: [], nota: notaDeDesglose(d, 'Meta no registró visualizaciones.') };
  const valor = new Map(partes.map((p) => [p.clave.toLowerCase(), p.valor]));
  const todas = [
    ...esperadas,
    ...partes
      .filter((p) => !esperadas.some((e) => e.clave === p.clave.toLowerCase()))
      .map((p) => ({ clave: p.clave, etiqueta: p.clave })),
  ];
  const completas = todas.every((e) => valor.has(e.clave.toLowerCase()));
  const total = partes.reduce((s, p) => s + p.valor, 0);
  return {
    filas: todas.map((e) => {
      const v = valor.get(e.clave.toLowerCase());
      if (v == null) return { ...e, texto: SIN_DATO, ancho: null };
      if (!completas || total <= 0) return { ...e, texto: miles(v), ancho: null };
      const parte = Math.round((v / total) * 1000) / 10;
      return { ...e, texto: `${miles(v)} · ${porcentaje(parte)}`, ancho: parte };
    }),
    nota: null,
  };
}

// ------------------------------------------------------------------ tiempo visto por edad y sexo

const SEXOS: { clave: string; etiqueta: string }[] = [
  { clave: 'F', etiqueta: 'Mujeres' },
  { clave: 'M', etiqueta: 'Hombres' },
  { clave: 'U', etiqueta: 'Sin especificar' },
];

/** «25-34» → «25 a 34»; «65+» → «65 o más». */
export function nombreDeEdad(edad: string): string {
  const rango = /^(\d+)-(\d+)$/.exec(edad);
  if (rango) return `${rango[1]} a ${rango[2]}`;
  const desde = /^(\d+)\+$/.exec(edad);
  return desde ? `${desde[1]} o más` : edad;
}

const inicioDeEdad = (edad: string) => {
  const n = parseInt(edad, 10);
  return Number.isNaN(n) ? Number.MAX_SAFE_INTEGER : n;
};

export interface TablaEdadSexo {
  /** Solo los sexos que Meta dio, en el orden Mujeres, Hombres, Sin especificar. */
  columnas: { clave: string; etiqueta: string }[];
  /** Una fila por edad, de menor a mayor; una celda que Meta no dio es «—». */
  filas: { edad: string; etiqueta: string; celdas: string[] }[];
}

/**
 * El tiempo visto por edad y sexo (claves como `F.25-34`) como tabla de texto: una fila por edad y
 * una columna por sexo. Sin partes, el motivo («Meta solo lo da desde 100 personas»).
 */
export function tiempoPorEdadYSexo(d: Desglose | null | undefined): {
  tabla: TablaEdadSexo | null;
  nota: string | null;
} {
  const partes = d?.partes ?? [];
  if (!partes.length)
    return {
      tabla: null,
      nota: notaDeDesglose(d, 'Meta no registró tiempo visto por edad y sexo.'),
    };
  const celdas = new Map<string, number>();
  const edades: string[] = [];
  const sexos = new Set<string>();
  for (const p of partes) {
    const m = /^([FMU])\.(.+)$/i.exec(p.clave);
    const sexo = m ? m[1].toUpperCase() : 'U';
    const edad = m ? m[2] : p.clave;
    sexos.add(sexo);
    if (!edades.includes(edad)) edades.push(edad);
    celdas.set(`${sexo}|${edad}`, (celdas.get(`${sexo}|${edad}`) ?? 0) + p.valor);
  }
  const columnas = SEXOS.filter((s) => sexos.has(s.clave));
  edades.sort((a, b) => inicioDeEdad(a) - inicioDeEdad(b));
  return {
    tabla: {
      columnas,
      filas: edades.map((edad) => ({
        edad,
        etiqueta: nombreDeEdad(edad),
        celdas: columnas.map((c) => tiempoLegible(celdas.get(`${c.clave}|${edad}`))),
      })),
    },
    nota: null,
  };
}

// ------------------------------------------------------------------ tiempo visto por país

let paises: Intl.DisplayNames | null | undefined;

/** «PE» → «Perú». Un código que el navegador no conoce sale tal cual. */
export function nombreDePais(codigo: string): string {
  if (paises === undefined) {
    try {
      paises = new Intl.DisplayNames(['es'], { type: 'region' });
    } catch {
      paises = null;
    }
  }
  try {
    return paises?.of(codigo.toUpperCase()) ?? codigo;
  } catch {
    return codigo;
  }
}

const PAISES_A_LA_VISTA = 10;

/** El tiempo visto por país, los primeros, con la barra relativa al primero. */
export function tiempoPorPais(d: Desglose | null | undefined): {
  filas: PartePublico[];
  nota: string | null;
} {
  const partes = [...(d?.partes ?? [])]
    .sort((a, b) => b.valor - a.valor)
    .slice(0, PAISES_A_LA_VISTA);
  if (!partes.length)
    return { filas: [], nota: notaDeDesglose(d, 'Meta no registró tiempo visto por país.') };
  const mayor = partes[0].valor;
  return {
    filas: partes.map((p) => ({
      clave: p.clave,
      etiqueta: nombreDePais(p.clave),
      texto: tiempoLegible(p.valor),
      ancho: mayor > 0 ? Math.round((p.valor / mayor) * 1000) / 10 : null,
    })),
    nota: null,
  };
}

// ------------------------------------------------------------------ la ficha

let siguiente = 0;

/**
 * La ficha de una publicación de Facebook (specs/008, historia 3; FR-021 a FR-023), como el detalle
 * de Meta Business Suite hasta donde la API lo da: resumen, público, interacciones, la reproducción y
 * el tiempo visto por edad, sexo y país en los videos, y la vista previa. Cada cifra en una lista
 * `<dl>`, con su valor o su motivo; nunca un 0 que Meta no dio.
 *
 * - **Interacciones** es la suma de reacciones, comentarios y compartidos, y la ficha lo dice.
 * - **Clics** son los totales (`post_clicks`); **Clics en el enlace** sale «No disponible por ahora»
 *   hasta confirmar su nombre en Meta (sondeo V3).
 * - **Veces que se guardó** y **Seguidores ganados**: «No disponible en Facebook».
 * - **Por edad, sexo y país** es tiempo visto, no visualizaciones (FR-022): una tabla de texto, sin
 *   gráficas que dependan del color.
 */
@Component({
  selector: 'app-ficha-facebook',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [VistaPreviaPublicacion],
  template: `
    @if (avisos().length) {
      <ul class="avisos-ficha">
        @for (a of avisos(); track a) {
          <li>{{ a }}</li>
        }
      </ul>
    }

    <section [attr.aria-labelledby]="uid + '-resumen'">
      <h3 [id]="uid + '-resumen'">Resumen</h3>
      <dl class="mosaico">
        @for (c of resumen(); track c.clave) {
          <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
            <dt>{{ c.etiqueta }}</dt>
            <dd>
              <span class="valor">{{ c.texto }}</span>
              @if (c.clave === 'interacciones') {
                {{ ' '
                }}<span class="nota-dato">Suma de reacciones, comentarios y compartidos</span>
              }
            </dd>
          </div>
        }
      </dl>
    </section>

    <section [attr.aria-labelledby]="uid + '-publico'">
      <h3 [id]="uid + '-publico'">Público</h3>
      <p class="sub">De dónde vinieron las visualizaciones.</p>
      @for (g of publico(); track g.clave) {
        <h4 [id]="uid + '-' + g.clave">{{ g.titulo }}</h4>
        @if (g.filas.length) {
          <dl class="filas partes" [attr.aria-labelledby]="uid + '-' + g.clave">
            @for (p of g.filas; track p.clave) {
              <div class="dato" [attr.data-parte]="p.clave">
                <dt>{{ p.etiqueta }}</dt>
                <dd>
                  <span class="valor">{{ p.texto }}</span>
                </dd>
                @if (p.ancho != null) {
                  <span class="barra" aria-hidden="true"
                    ><span [style.width.%]="p.ancho"></span
                  ></span>
                }
              </div>
            }
          </dl>
        } @else {
          <p class="nota" [attr.data-desglose]="g.clave">{{ g.nota }}</p>
        }
      }
    </section>

    <section [attr.aria-labelledby]="uid + '-interacciones'">
      <h3 [id]="uid + '-interacciones'">Interacciones</h3>
      <dl class="filas">
        @for (c of interacciones(); track c.clave) {
          <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
            <dt>{{ c.etiqueta }}</dt>
            <dd>
              <span class="valor">{{ c.texto }}</span>
            </dd>
          </div>
        }
      </dl>
      <h4 [id]="uid + '-reacciones'">Reacciones por tipo</h4>
      @if (reacciones().filas.length) {
        <dl class="filas" [attr.aria-labelledby]="uid + '-reacciones'">
          @for (r of reacciones().filas; track r.clave) {
            <div class="dato" [attr.data-reaccion]="r.clave">
              <dt>{{ r.etiqueta }}</dt>
              <dd>
                <span class="valor">{{ r.texto }}</span>
              </dd>
            </div>
          }
        </dl>
      } @else {
        <p class="nota" data-desglose="reacciones">{{ reacciones().nota }}</p>
      }
    </section>

    @if (reproduccion(); as r) {
      <section [attr.aria-labelledby]="uid + '-reproduccion'">
        <h3 [id]="uid + '-reproduccion'">Reproducción</h3>
        <dl class="filas">
          @for (c of r.filas; track c.clave) {
            <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
              <dt>{{ c.etiqueta }}</dt>
              <dd>
                <span class="valor">{{ c.texto }}</span>
              </dd>
            </div>
          }
        </dl>
        <p class="sub tiempo-visto">
          Por edad, sexo y país, Meta da el tiempo que la vieron, no las visualizaciones.
        </p>

        <h4 [id]="uid + '-edad'">Tiempo visto por edad y sexo</h4>
        @if (r.edad.tabla; as t) {
          <div class="tabla-edad">
            <table [attr.aria-labelledby]="uid + '-edad'">
              <thead>
                <tr>
                  <th scope="col">Edad</th>
                  @for (c of t.columnas; track c.clave) {
                    <th scope="col" class="n">{{ c.etiqueta }}</th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (f of t.filas; track f.edad) {
                  <tr>
                    <th scope="row">{{ f.etiqueta }}</th>
                    @for (celda of f.celdas; track $index) {
                      <td class="n">{{ celda }}</td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p class="nota" data-desglose="edad">{{ r.edad.nota }}</p>
        }

        <h4 [id]="uid + '-pais'">Tiempo visto por país</h4>
        @if (r.pais.filas.length) {
          <dl class="filas partes" [attr.aria-labelledby]="uid + '-pais'">
            @for (p of r.pais.filas; track p.clave) {
              <div class="dato" [attr.data-pais]="p.clave">
                <dt>{{ p.etiqueta }}</dt>
                <dd>
                  <span class="valor">{{ p.texto }}</span>
                </dd>
                @if (p.ancho != null) {
                  <span class="barra" aria-hidden="true"
                    ><span [style.width.%]="p.ancho"></span
                  ></span>
                }
              </div>
            }
          </dl>
        } @else {
          <p class="nota" data-desglose="pais">{{ r.pais.nota }}</p>
        }
      </section>
    }

    <app-vista-previa-publicacion
      red="FACEBOOK"
      [medios]="ficha().medios"
      [texto]="ficha().texto"
      [enlace]="ficha().enlace"
    />

    <p class="fuera">
      Meta no da, por publicación de Facebook, la evolución de las cifras en el tiempo ni la
      comparación con las publicaciones típicas de la página; por edad, sexo y país solo da el
      tiempo visto de los videos.
    </p>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--e-5);
    }
    h3 {
      margin: 0 0 var(--e-2);
      font-size: var(--fs-base);
      font-weight: 600;
    }
    h4 {
      margin: var(--e-3) 0 var(--e-1);
      font-size: var(--fs-sm);
      font-weight: 600;
      color: var(--texto-sec);
    }
    h3 + .sub {
      margin-top: calc(-1 * var(--e-1));
    }
    dl {
      margin: 0;
    }
    dt {
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    dd {
      margin: 0;
    }
    .valor {
      font-weight: 650;
      font-variant-numeric: tabular-nums;
      overflow-wrap: anywhere;
    }
    .nd .valor {
      font-weight: 500;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .nota-dato {
      display: block;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .mosaico {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--e-2);
    }
    .mosaico .dato {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: var(--superficie-2);
    }
    .mosaico .valor {
      font-size: var(--fs-lg);
      line-height: 1.2;
    }
    .mosaico .nd .valor {
      font-size: var(--fs-sm);
      line-height: 1.4;
    }
    .filas .dato {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--e-3);
      padding: var(--e-2) 0;
      border-bottom: 1px solid var(--borde);
    }
    .filas .dato:last-child {
      border-bottom: 0;
    }
    .filas dt {
      font-size: var(--fs-base);
      color: var(--texto);
    }
    .filas dd {
      text-align: right;
      max-width: 60%;
    }
    /* Las partes con su barra: el valor va en texto; la barra solo acompaña. */
    .partes .dato {
      flex-wrap: wrap;
      row-gap: var(--e-1);
    }
    .barra {
      flex-basis: 100%;
      height: 0.375rem;
      border-radius: var(--r-full);
      background: var(--superficie-2);
      box-shadow: inset 0 0 0 1px var(--borde);
      overflow: hidden;
    }
    .barra > span {
      display: block;
      height: 100%;
      border-radius: inherit;
      background: var(--acento);
    }
    .sub,
    .nota,
    .fuera {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .tiempo-visto {
      margin-top: var(--e-3);
    }
    .tabla-edad {
      overflow-x: auto;
    }
    .tabla-edad table {
      font-size: var(--fs-sm);
    }
    .tabla-edad th,
    .tabla-edad td {
      padding: var(--e-2);
    }
    /* En el panel, el encabezado no se pega arriba: taparía las cifras al desplazarse. */
    .tabla-edad thead th {
      position: static;
    }
    .tabla-edad tbody th {
      font-size: var(--fs-sm);
      font-weight: 550;
      color: var(--texto);
      background: none;
      white-space: nowrap;
    }
    .tabla-edad .n {
      text-align: right;
      font-variant-numeric: tabular-nums;
    }
    .avisos-ficha {
      margin: 0;
      padding: var(--e-3) var(--e-4);
      list-style: none;
      display: grid;
      gap: var(--e-2);
      border-left: 4px solid var(--info-texto);
      border-radius: var(--r-sm);
      background: var(--info-fondo);
      /* El texto con el color de lectura: 7:1 sobre el velo en los dos temas. */
      color: var(--texto);
      font-size: var(--fs-sm);
    }
  `,
})
export class FichaFacebookVista {
  readonly ficha = input.required<FichaFacebook>();

  protected readonly uid = `ficha-fb-${++siguiente}`;

  /** Los del servidor; si es compartida y no lo trae, se dice igual (FR-023). */
  protected readonly avisos = computed(() => {
    const f = this.ficha();
    const codigos: AvisoFicha[] = [...(f.avisos ?? [])];
    if (f.compartida && !codigos.includes('COMPARTIDA')) codigos.unshift('COMPARTIDA');
    return codigos.map(textoAvisoFicha).filter((t): t is string => !!t);
  });

  protected readonly resumen = computed<FilaCifra[]>(() => {
    const f = this.ficha();
    const r = f.resumen ?? {};
    return [
      fila('visualizaciones', 'Visualizaciones', r.visualizaciones),
      fila('espectadores', 'Espectadores', r.espectadores),
      fila('interacciones', 'Interacciones', r.interacciones),
      fila('clicsTotal', 'Clics', r.clicsTotal),
      fila('clicsEnlace', 'Clics en el enlace', r.clicsEnlace),
      fila('seguidores', 'Seguidores ganados', f.interacciones?.seguidores),
    ];
  });

  protected readonly publico = computed(() => {
    const p = this.ficha().publico ?? {};
    return [
      {
        clave: 'seguidores',
        titulo: 'Seguidores y otras personas',
        ...partesDelPublico(p.seguidoresFrenteAOtros, SEGUIDORES_U_OTROS),
      },
      {
        clave: 'anuncios',
        titulo: 'Orgánicas y de anuncios',
        ...partesDelPublico(p.organicoFrenteAAnuncios, ORGANICO_O_ANUNCIOS),
      },
    ];
  });

  protected readonly reacciones = computed(() =>
    reaccionesPorTipo(this.ficha().interacciones?.reacciones),
  );

  protected readonly interacciones = computed<FilaCifra[]>(() => {
    const i = this.ficha().interacciones ?? {};
    return [
      this.reacciones().total,
      fila('comentarios', 'Comentarios', i.comentarios),
      fila('compartidos', 'Veces que se compartió', i.compartidos),
      fila('guardados', 'Veces que se guardó', i.guardados),
    ];
  });

  /** Solo videos y reels: el servidor la manda nula en los demás. */
  protected readonly reproduccion = computed(() => {
    const r = this.ficha().reproduccion;
    if (!r) return null;
    return {
      filas: [
        fila('tiempoMedio', 'Tiempo medio visto', r.tiempoMedio, 'tiempo'),
        fila('reproducciones3s', 'Reproducciones de 3 segundos o más', r.reproducciones3s),
        fila('tiempoTotal', 'Tiempo total visto', r.tiempoTotal, 'tiempo'),
      ],
      edad: tiempoPorEdadYSexo(r.tiempoPorEdadYSexo),
      pais: tiempoPorPais(r.tiempoPorPais),
    };
  });
}
