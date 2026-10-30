# Lista de calidad de la spec: varios números de WhatsApp en un solo bot

**Propósito:** comprobar que la spec está completa antes de planificar.
**Creada:** 30/10/2026
**Spec:** [spec.md](../spec.md)

## Contenido

- [x] Se centra en el valor para el equipo y en el caso de Kelin Merma
- [x] Se entiende sin saber programar; los nombres técnicos solo aparecen como referencia verificada
- [x] Están todas las secciones de la plantilla

## Requisitos

- [ ] No quedan dudas abiertas. Hay 3 decisiones pendientes para Ricardo: el camino en Meta, el estado actual del
  número y si el evento de Kelin aparece también en el número de Renaser.
- [x] Cada requisito se puede probar (AC-01 a AC-12)
- [x] Los criterios se pueden medir
- [x] Incluye casos de evento de pago (Kelin) y gratuito (Renaser)
- [x] Están los casos límite: otro código, plantilla que falta, firma ajena, cambio de número y postulantes
- [x] El alcance está acotado: fuera quedan el registro integrado, la migración del número, los envíos masivos y los
  postulantes
- [x] Están las dependencias: conexión en Meta, plantillas en la cuenta de Kelin y la guía de la marca

## Notas

- La investigación y las fuentes están en [research.md](../research.md).
- La prueba previa es `deploy/revisar-numeros-meta.sh`, de solo lectura.
