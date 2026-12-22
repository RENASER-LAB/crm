#!/usr/bin/env bash
# SSM antepone estas funciones a los dos scripts remotos. Ambos definen env_get y esperar_sano.

inicio_trabajador() {
  # Los trabajadores no tienen HTTP. Al reiniciarse un contenedor conserva su id y cambia StartedAt.
  local id
  id=$(docker compose ps -q "$1") || return 1
  [ -n "$id" ] || return 1
  docker inspect --format '{{if and .State.Running (not .State.Restarting)}}{{.State.StartedAt}}{{end}}' "$id"
}

arrancar_bot() {
  # También al pasar a apagado se reconcilia el contenedor anterior. En ese modo Compose lo deja salir con 0.
  docker compose up -d conversation-api conversation-worker conversation-agente "$@" || return 1
  esperar_sano conversation-api || { echo "!! conversation-api no quedó sana"; return 1; }
  # La IA prepara la respuesta y el trabajador general la envía. Se comprueban en la misma ventana.
  local servicio
  local -a trabajadores=(conversation-worker)
  local -A inicio=()
  case "$(env_get CONVERSATION_AGENTE_MODO)" in
    ""|apagado) ;;
    *) trabajadores+=(conversation-agente) ;;
  esac
  for servicio in "${trabajadores[@]}"; do
    inicio[$servicio]=$(inicio_trabajador "$servicio") || inicio[$servicio]=""
    if [ -z "${inicio[$servicio]}" ]; then
      echo "!! $servicio no arrancó"
      return 1
    fi
  done
  sleep 10
  for servicio in "${trabajadores[@]}"; do
    if [ "$(inicio_trabajador "$servicio")" != "${inicio[$servicio]}" ]; then
      echo "!! $servicio se detuvo o se reinició durante la comprobación"
      return 1
    fi
    echo "-- $servicio en marcha sin reinicios"
  done
}

actualizar_bot() {
  local anterior=$1
  if arrancar_bot; then return 0; fi
  docker compose logs --tail 40 conversation-api conversation-agente || true
  if [ -n "$anterior" ]; then
    echo "-- volviendo a la imagen anterior del bot"
    if docker tag "$anterior" renaser-conversation:local && arrancar_bot; then
      echo "-- imagen anterior del bot restaurada y comprobada"
    else
      echo "!! tampoco se pudo restaurar el bot anterior. Se necesita intervención manual."
    fi
  else
    echo "!! no hay una imagen anterior del bot para restaurar"
  fi
  return 1
}
