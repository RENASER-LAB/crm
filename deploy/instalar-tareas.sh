#!/usr/bin/env bash
# Deja programadas en la instancia las tareas de operación (alertas cada 5 min, respaldos). Lo llama el despliegue
# automático (desplegar.remoto.sh, acción `archivos`); es idempotente y se puede repetir sin miedo.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
# Amazon Linux 2023 no trae cron: se instala (cronie) y se enciende; sin sudo se avisa y no se rompe el despliegue.
if ! command -v crontab >/dev/null 2>&1; then
  sudo -n dnf install -y -q cronie >/dev/null 2>&1 && sudo -n systemctl enable --now crond >/dev/null 2>&1 || true
fi
command -v crontab >/dev/null 2>&1 || { echo "AVISO: no hay crontab ni se pudo instalar cronie; las tareas no quedaron programadas"; exit 0; }
MARCA="# renaser-operacion"
actual="$(crontab -l 2>/dev/null || true)"
sin_marca="$(printf '%s\n' "$actual" | grep -v "$MARCA" || true)"
mkdir -p "$DIR/.estado"
nuevas="*/5 * * * * $DIR/alertas.sh >> $DIR/.estado/alertas.log 2>&1 $MARCA
7 * * * * $DIR/respaldo-bot.sh >> $DIR/.estado/respaldo-bot.log 2>&1 $MARCA"
resumen="alertas (5 min), respaldo-bot (hora)"
# El respaldo del CRM, solo si nadie lo programó ya (no se duplica el que tenga el dueño).
if ! printf '%s\n' "$sin_marca" | grep -q 'respaldo.sh'; then
  nuevas="$nuevas
0 * * * * $DIR/respaldo.sh >> $DIR/.estado/respaldo.log 2>&1 $MARCA"
  resumen="$resumen, respaldo del CRM (hora)"
fi
{ printf '%s\n' "$sin_marca" | sed '/^$/d'; printf '%s\n' "$nuevas"; } | crontab -
echo "tareas programadas: $resumen"
