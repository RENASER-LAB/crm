// Lectura mínima de argumentos: <posicional> [--clave valor] [--bandera].
export function leerArgumentos(argv = process.argv.slice(2)) {
  const posicionales: string[] = [];
  const opciones: Record<string, string | true> = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith('--')) {
      const [k, v] = a.slice(2).split('=');
      if (v !== undefined) opciones[k] = v;
      else if (argv[i + 1] !== undefined && !argv[i + 1].startsWith('--')) opciones[k] = argv[++i];
      else opciones[k] = true;
    } else posicionales.push(a);
  }
  return { posicionales, opciones };
}

export function normalizarBase(b: string | true | undefined): string {
  let base = typeof b === 'string' && b ? b : '/';
  if (!base.startsWith('/')) base = '/' + base;
  if (!base.endsWith('/')) base += '/';
  return base;
}

export const salir = (mensaje: string): never => { console.error(`\n✗ ${mensaje}\n`); process.exit(1); };

/** Quita del HTML las marcas del editor visual (data-rn-src, data-rn-medio). Astro siempre las escribe entre comillas dobles. */
export const quitarMarcas = (html: string) => html.replace(/\sdata-rn-(?:src|medio)="[^"]*"/g, '');
