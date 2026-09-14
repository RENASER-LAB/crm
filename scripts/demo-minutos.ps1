# demo-minutos - CP3. El ciclo completo en menos de diez minutos.
#
#   registro -> confirmacion -> recordatorios -> ubicacion -> QR -> encuesta
#
# Los offsets NO estan aqui: salen de vault/eventos/demo.md, igual que en produccion. Lo unico
# que fabrica el harness es un evento cuyo inicio esta a pocos minutos.
#
# Requiere la aplicacion levantada con el perfil `demo`:
#   ./mvnw spring-boot:run -Dspring-boot.run.profiles=demo

param(
    [string]$Base = "http://localhost:8080",
    [string]$Nombre = "Maria",
    [string]$Telefono = "+51987654321",
    [int]$Minutos = 6,
    [int]$Duracion = 2
)

$ErrorActionPreference = "Stop"

Write-Host "== 1. Registro (equivale al POST /api/intake de P2)"
$cuerpo = @{
    nombre             = $Nombre
    telefono           = $Telefono
    minutosHastaInicio = $Minutos
    duracionMin        = $Duracion
} | ConvertTo-Json

$respuesta = Invoke-RestMethod -Method Post -Uri "$Base/dev/demo/registro" `
    -ContentType "application/json" -Body $cuerpo
$asistente = $respuesta.asistenteId
Write-Host "   asistenteId = $asistente"
Write-Host "   -> en el log debe aparecer [FAKE WA] con confirmacion_registro"

Write-Host ""
Write-Host "== 2. Confirmacion (lo que hara P2 al recibir AsistenteConfirmo)"
Invoke-RestMethod -Method Post -Uri "$Base/dev/demo/$asistente/confirmar" | Out-Null
Write-Host "   -> programa recordatorios, ubicacion, QR y encuesta con los offsets del vault"

Write-Host ""
Write-Host "== 3. Agenda de esa persona"
@(Invoke-RestMethod -Uri "$Base/dev/demo/$asistente/agenda") |
    ForEach-Object { "   {0,-22} offset={1,4}  {2}  {3} {4}" -f $_.plantilla, $_.offsetMin, $_.sendAt, $_.estado, $(if ($_.tarde) { "TARDE" } else { "" }) }

Write-Host @"
== Ahora mira el log de la aplicacion.
   El worker despierta cada 3 s en el perfil demo y va sacando cada envio segun vence:

     [FAKE WA] -> +51******321 | confirmacion_registro | [...]
     [FAKE WA] -> +51******321 | recordatorio_evento   | [...]
     [FAKE WA] -> +51******321 | ubicacion_evento      | [...]
     [FAKE WA] -> +51******321 | qr_acceso             | [...]
     [FAKE WA] -> +51******321 | encuesta_post_evento  | [...]

== Para probar la cancelacion (el "No podre"):
   Invoke-RestMethod -Method Post -Uri "$Base/dev/demo/$asistente/estado/CANCELADO"
   Invoke-RestMethod -Uri "$Base/dev/demo/$asistente/agenda" | Format-List
   -> los PENDIENTE pasan a CANCELADO; lo ya enviado no se toca.
"@
