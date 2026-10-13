// Carga y valida los datos del evento que se está compilando. Si algo no valida, el build se
// detiene con un mensaje en español que dice qué archivo y qué campo arreglar.
import { Ajustes, Cuestionario, Evento, Marca, ajustesVacios, cuestionarioCorto, validarContraMarca } from '@rn/contratos';
import eventoCrudo from '@evento/evento.json';
import marcaCruda from '@marca/marca.json';

type Problema = { path: (string | number)[]; message: string; code?: string; received?: string; expected?: string; options?: string[]; minimum?: number; type?: string; validation?: string };
type Esquema<T> = { safeParse(d: unknown): { success: true; data: T } | { success: false; error: { issues: Problema[] } } };

/** Los mensajes propios de los esquemas ya están en español; los genéricos de zod se traducen aquí. */
function enEspanol(i: Problema): string {
  if (i.code === 'invalid_type') return i.received === 'undefined' ? 'falta este dato' : `tipo incorrecto: se esperaba ${i.expected}, llegó ${i.received}`;
  if (i.code === 'invalid_enum_value') return `valor no permitido; usa uno de: ${(i.options ?? []).join(', ')}`;
  if (i.code === 'too_small' && i.type === 'array') return `necesita al menos ${i.minimum} elemento(s)`;
  if (i.code === 'too_small' && i.type === 'string') return 'no puede estar vacío';
  if (i.code === 'invalid_string' && i.validation === 'url') return 'no es un link válido (tiene que empezar con https://)';
  if (i.code === 'unrecognized_keys') return `hay campos que no se conocen: ${i.message}`;
  return i.message;
}

function validar<T>(esquema: Esquema<T>, datos: unknown, archivo: string): T {
  const r = esquema.safeParse(datos);
  if (r.success) return r.data;
  const lista = r.error.issues.map(i => `  - ${i.path.join('.') || '(raíz)'}: ${enEspanol(i)}`).join('\n');
  throw new Error(`\n${archivo} no es válido:\n${lista}\n`);
}

const cuestionarios = import.meta.glob('@evento/registro/cuestionario.json', { eager: true, import: 'default' });
const ajustesCrudos = import.meta.glob('@evento/ajustes.json', { eager: true, import: 'default' });

let ajustes: Ajustes | null = null;
/** Ajustes manuales del editor visual (ajustes.json del evento); vacíos si no hay. */
export function cargarAjustes(): Ajustes {
  if (ajustes) return ajustes;
  const crudo = Object.values(ajustesCrudos)[0];
  ajustes = crudo === undefined ? ajustesVacios() : validar(Ajustes as unknown as Esquema<Ajustes>, crudo, `src/eventos/${__RN_EVENTO__}/ajustes.json`);
  return ajustes;
}

let cache: { evento: Evento; marca: Marca; cuestionario: Cuestionario } | null = null;

export function cargar() {
  if (cache) return cache;
  const id = __RN_EVENTO__;
  const evento = validar(Evento as unknown as Esquema<Evento>, eventoCrudo, `src/eventos/${id}/evento.json`);
  if (evento.evento !== id) throw new Error(`\nsrc/eventos/${id}/evento.json dice "evento": "${evento.evento}", pero la carpeta se llama "${id}". Tienen que coincidir.\n`);
  const marca = validar(Marca as unknown as Esquema<Marca>, marcaCruda, 'marca/marca.json');
  const errores = validarContraMarca(evento, marca);
  if (errores.length) throw new Error(`\nsrc/eventos/${id}/evento.json no cuadra con marca/marca.json:\n${errores.map(e => `  - ${e}`).join('\n')}\n`);
  let cuestionario: Cuestionario;
  if (evento.registro.modo === 'cuestionario') {
    const crudo = Object.values(cuestionarios)[0];
    if (!crudo) throw new Error(`\nEl evento "${id}" usa cuestionario, pero falta src/eventos/${id}/registro/cuestionario.json\n`);
    cuestionario = validar(Cuestionario as unknown as Esquema<Cuestionario>, crudo, `src/eventos/${id}/registro/cuestionario.json`);
  } else {
    cuestionario = cuestionarioCorto(evento.sesiones.length > 1);
  }
  cache = { evento, marca, cuestionario };
  return cache;
}
