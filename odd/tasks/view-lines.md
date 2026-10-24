# Feature: Ver líneas (recorrido y paradas por línea)

## Objetivo
Cuarta opción en el menú: "VER LÍNEAS". Pantalla con las 10 líneas del feed
(badge de color oficial + destinos), y pantalla de detalle por línea con
selector de DESTINO (que define la dirección) y la cadena de paradas en orden
real de recorrido, del origen al destino elegido.

## Problema / Por qué
El usuario quiere consultar qué paradas atiende cada línea en cada dirección
("según hacia dónde pone ese destino"). El feed ya tiene todo: routes.txt
(líneas + colores oficiales), trips.txt (headsign = parada destino) y
stop_times.txt (orden por trip).

## Decisiones de diseño (acordadas con el usuario)
- Selector de DESTINO (chips) en el detalle — no un toggle ida/vuelta: 6 de las
  10 líneas se ramifican (L1, L2, L3, L4, L6, L9) y el toggle mentiría.
- 10 líneas incluyendo tranvías (L4/L6/L8).
- Líneas con ramal multi-color (L1 amarillo/rosa, L3 azul/rojo, L4 azul/naranja):
  badge doble en la lista.
- Viaje representativo por destino: el de MÁS paradas (cubre el ramal completo).
- Transbordos marcados: pulir después (v1 limpia).
- trip_headsign del feed = nombre de parada destino → mapear al nombre canónico
  del stop y mostrar en mayúsculas como el resto de la app.

## Alcance autorizado
- Rama feature/view-lines (cortada del develop mergeado 6dbc895; aislada para
  pruebas del usuario, separada de develop y de feature/trip-planner).
- Nuevo: GtfsParser.parseStopTimesByTrip, routing/LineCatalog (+tests),
  LinesActivity, LineDetailActivity, item_line.xml, item_line_stop.xml,
  strings es/ca, manifest (2 actividades), 4ª opción del menú.
- Sin dependencias nuevas.

## Restricciones
- TDD: convención del proyecto (tests en el mismo commit; LineCatalog con el
  feed real al estilo MetroGraphRealDataTest — Robolectric sdk 34).
- i18n: strings nuevas en values (es) y values-ca.
- Comandos: gradlew SIEMPRE --no-daemon, salida a temp.
- Commits work-unit: T1 datos, T2 lista+menú, T3 detalle. Conventional Commits.
- RDD: assess tras cada commit (base = develop 6dbc895; el candidato serán solo
  los commits de esta rama). Transporte de reviewers documentado roto (#4873):
  seguir el protocolo de reporte/abandono ya establecido si reaparece.
- Ruta: delegación rota en este entorno (3+ fallos documentados) → inline
  override documentado.

## Checklist
- [x] T1: parseStopTimesByTrip + LineCatalog + tests feed real — commit: 37d7c00
      (5 tests Robolectric verde; descubiertos y resueltos: los servicios
      parciales ensuciaban destinos → filtro de terminales "ningún viaje pasa
      por ella" con definición estricta de interior; Bétera/Castelló extremos de
      L1 verificados contra long_names del feed)
- [x] T2: LinesActivity + item_line + 4ª opción menú + manifest + strings —
      commit: 1ba6caf (verificado en emulador: L1 "Bétera · Castelló · Torrent
      Avinguda", L2 "Llíria · Torrent Avinguda", L3 "Aeroport · Rafelbunyol",
      L5 "Aeroport · Marítim · Machado"; menú scrollable para 4 opciones)
- [x] T3: LineDetailActivity (chips destino + cadena de paradas) — commit:
      9639d0a (verificado: chips AEROPORT/MARÍTIM/MACHADO; tocar MACHADO gira
      la cadena al ramal Aeroport→Roses→Manises→...; terminales con rail medio
      y dot grande)

## Review (RDD)
- assess al cierre (base develop 6dbc895): risk=medium, review_due=false,
  under_budget (14 archivos, 937 líneas) — el slice queda pendiente hasta que un
  commit futuro alcance el presupuesto; sin ceremony ahora.

## Próximo paso
Cierre: assess RDD + decisión de review; push/release según el usuario.

## Criterios de aceptación
- El menú muestra 4 opciones; VER LÍNEAS abre la lista de 10 líneas.
- Cada línea muestra su color oficial (doble badge si ramal multi-color).
- El detalle permite elegir destino y muestra las paradas en orden real,
  con la terminal destacada; ambas direcciones alcanzables vía chips.
- Suite completa verde.

## Registro de rutas por tarea
| Tarea | Ruta | Evidencia del trigger |
|-------|------|----------------------|
| T1-T3 | inline (override) | transporte de sub-agentes con 3+ fallos documentados en este proyecto; ediciones ya especificadas al detalle |

## Próximo paso
T1 — parseStopTimesByTrip + LineCatalog + tests.
