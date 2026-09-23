#!/usr/bin/env bash
# Una sola vez: protege y enciende la gestion de eventos en la instancia.
#   INSTANCIA=i-xxxxxxxx ./deploy/activar-gestion-eventos.sh
exec "$(dirname "$0")/ejecutar-en-instancia.sh" "$(dirname "$0")/activar-gestion-eventos.remoto.sh"
