// Exportador falso para las pruebas del agente: copia salida-plantilla/ a ../salida/<id>/ con la URL del
// receptor y la hora de fin de evento.json. Respeta el contrato de argumentos del KIT.
import fs from 'node:fs';
import path from 'node:path';
const args = process.argv.slice(2);
const id = args.find(a => !a.startsWith('--') && !['--base', '--pixel', '--registro-url'].includes(args[args.indexOf(a) - 1]));
const valor = n => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : ''; };
const evento = JSON.parse(fs.readFileSync(path.join('src/eventos', id, 'evento.json'), 'utf8'));
const fin = Math.max(...evento.sesiones.map(s => Date.parse(`${s.fecha}T${s.hora_fin}:00-05:00`)));
const destino = path.resolve('..', 'salida', id);
fs.rmSync(destino, { recursive: true, force: true });
const copiar = (o, d) => {
  fs.mkdirSync(d, { recursive: true });
  for (const e of fs.readdirSync(o, { withFileTypes: true })) {
    const a = path.join(o, e.name), b = path.join(d, e.name);
    if (e.isDirectory()) copiar(a, b);
    else if (/\.(html|js)$/.test(e.name)) fs.writeFileSync(b, fs.readFileSync(a, 'utf8').replaceAll('__REGISTRO_URL__', valor('--registro-url')).replaceAll('__FIN__', String(fin)).replaceAll('__PREFIJO__', evento.seguimiento.prefijo_eventos ?? ''));
    else fs.copyFileSync(a, b);
  }
};
copiar('salida-plantilla', destino);
fs.writeFileSync(path.resolve('..', 'salida', `${id}.zip`), 'zip de prueba');
console.log(`exportado ${id} (pixel ${valor('--pixel') || 'stub'}, base ${valor('--base') || '/'})`);
