# Technical Context

Este documento conserva el contexto técnico relevante del proyecto:
problemas detectados, causas, soluciones aplicadas, decisiones técnicas
y cualquier información necesaria para comprender modificaciones
realizadas anteriormente.

Su objetivo es que este contexto permanezca dentro del repositorio y
pueda recuperarse independientemente del ordenador desde el que se
trabaje o de cualquier sistema de memoria externo.

No sustituye a `CHANGELOG.md` (historial de versiones) ni a la
documentación interna del maintainer (no versionada). Registra
el **porqué** y el razonamiento técnico de las modificaciones que se
consideren dignas de conservar.

---

## 2026-08-10 — Avisos de incidencias vacíos y duplicados en todas las paradas

### Feature / Área afectada

Sistema de incidencias (avisos de servicio de MetroValencia) — capa de
datos `app/src/main/java/com/gosplan/valenmetro/data/incidencias/` y
renderizado en `MainActivity.kt`.

### Problema

Al seleccionar cualquier parada (observado en Torrent, L1/L2/L7), la
app mostraba muchos avisos de incidencias **vacíos** (solo números de
línea, sin explicación: «AVISO L1 L2 L7») y **repetidos** (la misma
incidencia aparecía varias veces). El defecto era genérico, no específico
de Torrent.

### Comportamiento esperado

Cada aviso debe mostrar una descripción legible y no debe duplicarse.

### Causa

Dos defectos independientes, confirmados contra el código:

- **Defecto A (vacíos):** `createIncidenciaTextView` construía el texto
  del aviso únicamente con `affectedLines` + `incidentTypes`, y
  **descartaba `Incidencia.text`** (la descripción completa que sí trae
  el API). Cuando `incidentTypes` venía vacío (~38% de los casos), el
  aviso quedaba sin explicación. El dato viajaba por todas las capas y
  la vista lo tiraba al final.
- **Defecto B (repetidos):** `IncidenciasRepository.classify()` no tenía
  ni deduplicación ni filtrado de ruido; cada entrada del array
  `by_incidents` del API se renderizaba por separado.

### Solución

- Función pura `isContentNoise(incidencia)`: descarta incidencias sin
  contenido legible (`text` en blanco **Y** `incidentTypes` vacío).
- Función pura `deduplicateIncidencias(list)`: fusiona duplicados por
  **firma compuesta** (`startTimestamp` + líneas normalizadas cuando hay
  timestamp; `texto normalizado` + líneas cuando no), preservando el
  orden de aparición con `distinctBy`.
- Pipeline `filterNot(::isContentNoise).let(::deduplicateIncidencias)`
  insertado en `IncidenciasRepository.classify()` antes del bucle de
  clasificación.
- `buildIncidenciaDisplayText(prefix, incidencia)`: muestra
  `incidentTypes` si lo hay; si no, cae a `Incidencia.text` como
  respaldo.

### Archivos afectados

- `app/src/main/java/com/gosplan/valenmetro/data/incidencias/IncidenciasQuality.kt` (nuevo)
- `app/src/main/java/com/gosplan/valenmetro/data/incidencias/IncidenciaDisplayText.kt` (nuevo)
- `app/src/main/java/com/gosplan/valenmetro/data/incidencias/IncidenciasRepository.kt` (modificado)
- `app/src/main/java/com/gosplan/valenmetro/MainActivity.kt` (modificado)
- `app/src/test/java/com/gosplan/valenmetro/data/incidencias/IncidenciasQualityTest.kt` (nuevo)
- `app/src/test/java/com/gosplan/valenmetro/data/incidencias/IncidenciaDisplayTextTest.kt` (nuevo)
- `app/src/test/java/com/gosplan/valenmetro/data/incidencias/IncidenciasRepositoryTest.kt` (modificado)

### Verificación

- 132/132 tests JVM (`./gradlew :app:testDebugUnitTest`, JDK 21).
- 16 escenarios del spec cubiertos.
- Boundary contract intacto: DTOs, mappers, `IncidenciasCache`,
  `classifyIncidencia.kt` y la capa de API sin cambios.
- Mergeado a `develop` (merge commit `daa28aa`).

### Decisiones técnicas

- **Firma compuesta de dedup** (no solo texto): el endpoint de fallback
  `/incidencias/parse` no trae `startTimestamp`, así que se recae a
  `texto + líneas` para esa vía.
- **Filter antes de dedup**: filtrar ruido es barato (O(n)) y evita
  computar firmas de basura.
- **`classifyIncidencia` sin tocar**: la calidad de contenido es
  ortogonal a la clasificación por parada (SRP).
- **Extracción de `buildIncidenciaDisplayText`** como función pura:
  permite testear la lógica de presentación en JVM sin dispositivo.

### Notas para futuras sesiones

- El diagnóstico del Defecto A existía desde 2026-07-25 (observación de
  memoria) pero **nunca se había aplicado al código**; se identificó en
  otra máquina y se perdió al cambiar de equipo.
- Con datos reales del API (muestreo 2026-08-10), `text` **nunca** viene
  vacío (0/8), así que `isContentNoise` filtra 0 casos hoy; queda como
  red defensiva ante un hipotético cambio futuro del API.
- `ai_classification` se trata como no fiable en este cambio (ver entrada
  siguiente: esa suposición quedó desactualizada).

---

## 2026-08-10 — Filtro de alertas meteorológicas (climatológicas) en incidencias

### Feature / Área afectada

Sistema de incidencias — filtrado de alertas meteorológicas AEMET en la
capa de datos `app/src/main/java/com/gosplan/valenmetro/data/incidencias/`.

### Problema

Avisos meteorológicos ( tormentas, olas de calor ) entraban en el stream
de incidencias y se mostraban como **banner global** que ocupaba toda la
pantalla, ocultando los trenes. Muestra real (id 10955288):
`text = "Alerta Tormentas nivel NARANJA en Litoral Sur Valencia"`,
afectando a las 10 líneas → GLOBAL_BANNER. No son relevantes para un
usuario de metro.

### Comportamiento esperado

No mostrar alertas climatológicas, **salvo nivel ROJA** (una alerta roja
AEMET sí es genuinamente disruptiva y debe mostrarse). Las de servicio
(Retrasos, Obras, Problemas Técnicos, circulación interrumpida) deben
mostrarse siempre.

### Causa

No existía ningún filtro temático. La investigación reveló tres cosas:

1. **Existía un arreglo previo perdido.** La rama
   `fix/incidencia-text-not-displayed` (otra máquina) ya había
   implementado un filtro con reglas N1-N4, pero nunca llegó a este repo
   y el bug volvió.
 2. **El doc interno de análisis de la API (no versionado) estaba
    desactualizado**: afirmaba que `ai_classification` era siempre `null`,
   pero una verificación en vivo demostró que **ya está poblado para las
   alertas meteorológicas** (2 de 7 incidencias: las dos NARANJA).
3. **`ai_classification` no es 100% consistente**: la weather AMARILLO y
   todas las de Twitter vienen `null`, así que el fallback a texto sigue
   siendo necesario.

Muestra real con `ai_classification` poblado (id 10955288):
`{ "is_incident": false, "type": "weather_alert", "severity": 4,
"severity_text": "Moderate", "keywords": ["lluvia","tormentas","naranja"] }`.

### Solución

Predicado puro `isWeatherNoise` añadido al pipeline existente:

```
isWeatherNoise(i) = !isServiceIncident(i) && isWeatherAlert(i) && !isRedLevel(i)

isServiceIncident(i) = incidentTypes.isNotEmpty() || stopped || delayed
isWeatherAlert(i):
  PRIMARY:   aiClassification?.isIncident == false   → true   (autoridad del API, vía V2)
  FALLBACK:  WEATHER_TEXT_PATTERNS.any { match en text }     (parse / null / no clasificadas)
isRedLevel(i) = RED_LEVEL_PATTERNS.any { match en text }     ("nivel ROJA" / "nivell VERMELLA")
```

Pipeline final en `IncidenciasRepository.classify()`:
`raw.filterNot(::isContentNoise).filterNot(::isWeatherNoise).let(::deduplicateIncidencias)`.

El cortocircuito de Kotlin (`&&`) garantiza el orden de evaluación:
primero el rescue de servicio (O(1)), luego la detección weather, luego
la excepción RED.

### Archivos afectados

- `app/src/main/java/com/gosplan/valenmetro/data/incidencias/IncidenciasQuality.kt` (modificado: +`isWeatherNoise`, +`isServiceIncident`, +`isWeatherAlert`, +`isRedLevel`, +patrones bilingües)
- `app/src/main/java/com/gosplan/valenmetro/data/incidencias/IncidenciasRepository.kt` (modificado: pipeline + KDoc)
- `app/src/main/java/com/gosplan/valenmetro/model/Incidencia.kt` (KDoc corregido — doc-only)
- `app/src/main/java/com/gosplan/valenmetro/network/dto/IncidenciasV2Dto.kt` (KDoc corregido — doc-only)
- `app/src/test/java/com/gosplan/valenmetro/data/incidencias/IncidenciasQualityTest.kt` (modificado)
- `app/src/test/java/com/gosplan/valenmetro/data/incidencias/IncidenciasRepositoryTest.kt` (modificado)

### Verificación

- 148/148 tests JVM (`./gradlew :app:testDebugUnitTest --rerun-tasks`, JDK 21).
- 19 escenarios del spec cubiertos (5 requisitos).
- verify PASS, 0 CRITICAL, 0 WARNING.
- Boundary contract intacto: DTOs, mappers, cache, `classifyIncidencia.kt` (lógica) y API sin cambios; los cambios en `Incidencia.kt`/`IncidenciasV2Dto.kt` son solo KDoc.
- **Estado de entrega:** el cambio está en la rama
  `feature/incidencia-weather-filter` (commits `23a7db5`, `3fd17ad`,
  `99ab25b`). **NO se ha mergeado a `develop`** — pendiente de
  autorización explícita del maintainer.

### Decisiones técnicas

- **Rescue de servicio prioritario** (short-circuit primero): las
  incidencias de metro (Retrasos, Obras, Problemas Técnicos, o con
  `stopped`/`delayed`) son **intocables**; se muestran siempre, aunque
  el API misclasificara una como `is_incident=false` o el texto tuviera
  palabras ambiguas. Dropear un aviso real de metro es peor que
  sobre-filtrar.
- **Diseño híbrido** (no solo texto): `ai_classification.isIncident` es
  la señal más fiable cuando está poblado (V2), pero como no es 100%
  consistente (parse y algunos items vienen null), se mantiene el
  fallback a regex de texto bilingüe (castellano + valencià).
- **RED por texto, no por severity**: no se observó ninguna muestra ROJA
  para confirmar el mapeo `severity → nivel AEMET`; la detección de ROJA
  queda por texto ("nivel ROJA"/"nivell VERMELLA") hasta que se vea una
  muestra real.
- **Strictness asimétrico**: `isWeatherAlert` es estricto (requiere
  frases de alerta / nivel AEMET, no sustantivos sueltos) para no
  dropear por error; `isRedLevel` es loose (guards `\bROJ[AO]\b`) para
  rescatar y mantener. Ambos sesgos apuntan a «no soltar una alerta
  real».
- **No se amplió el modelo**: `aiClassification.isIncident` ya existía en
  `Incidencia.kt`; no hizo falta tocar DTOs ni mappers para la lógica.
  El campo `ai_classification.type` ("weather_alert") sería aún más
  explícito pero requeriría ampliar el modelo — se descartó por ahora.

### Notas para futuras sesiones

- **`ai_classification` YA NO es siempre null**: 2/7 incidencias lo
  traen poblado (las meteorológicas NARANJA). El doc
  interno de análisis de la API (no versionado) está **desactualizado** en
  este punto (fila del campo + hallazgo #4) y debería corregirse. La
  próxima vez que aparezca un claim de «campo X siempre null», verificar
  en vivo antes de creerlo.
- **Prior-art perdido** en la rama `fix/incidencia-text-not-displayed`
  (otra máquina): reglas N1-N4 + `IncidentAuditLogger` +
  `sourceEndpoint` en el modelo. No recuperable por git en este repo;
  reimplementado de forma más simple (sin audit logger, sin
  `sourceEndpoint`, usando `isIncident` ya existente).
- Este filtro **solo** cubre meteorológicas vía `ai_classification` +
  texto. Un filtro más amplio de «avisos ajenos al metro por temática
  general» requeriría criterios manuales (palabras clave) y es frágil;
  queda fuera de alcance por decisión.
- **SUGGESTION pendiente** (no bloqueante): el patrón `\bVERMELL\b` no
  cubre la forma femenina standalone "VERMELLA" (sí la cubre el patrón
  compuesto `nivell ... VERMELLA`); y el KDoc de `classifyIncidencia.kt`
  sigue diciendo «ai_classification ALWAYS null» — stale, fuera del
  alcance de este cambio.
- Recordatorio de política: **no se hace merge a `develop` (ni a
  `main`) sin permiso explícito del maintainer, cada vez**.

---

## 2026-12-13 — "VER TRENES" abría el tablón en la estación equivocada cuando el tablón ya estaba vivo

### Feature / Área afectada

Traspaso planificador → tablón (contrato T5):
`TripPlannerActivity.openBoardForLeg` y `MainActivity`
(`onCreate` / `onNewIntent`).

### Problema

Flujo del usuario: origen + destino en el planificador, toque en "VER
TRENES" de un tramo → el tablón mostraba los trenes de la estación que
estuviera abierta antes (típicamente el **destino**, que era lo último
mirado) con el banner del headsign del destino, dando la sensación de un
viaje invertido. Solo funcionaba bien cuando el tablón se creaba desde
cero.

### Causa

El traspaso de estación se implementó escribiendo
`SettingsManager.PREF_STOP_ID` en `openBoardForLeg`, y `MainActivity`
solo lee esas prefs en `onCreate`. Pero la actividad es
`launchMode="singleTask"` (raíz de la task): si ya estaba viva, el toque
llegaba por `onNewIntent`, que solo llamaba a `setupTripFilter` — el
filtro de línea/destino se aplicaba, pero nunca se hacía
`selectStop(fromStopId)` ni se actualizaba el encabezado. El KDoc de la
clase ya prometía "boarding stop" dentro de las extras y el comentario
interno lo admitía como deuda ("T5 formalizes via extras"): la
formalización por extras se hizo solo para línea y headsigns.

### Solución

- Contrato de extras ampliado: `EXTRA_BOARD_STOP_ID` +
  `EXTRA_BOARD_STOP_NAME` (constantes en `MainActivity`, consumidora).
- `TripPlannerActivity.boardIntent(context, leg, boardingStopName)`
  (`internal`, `@VisibleForTesting`) como único constructor del intent;
  `openBoardForLeg` lo usa y mantiene la escritura de prefs (la estación
  de subida queda como default para futuras aperturas normales, pero la
  autoridad de CADA apertura son las extras).
- `MainActivity.applyStopHandoff(intent)` en `onCreate` (extras ganan
  sobre prefs) y en `onNewIntent`; misma receta que la selección manual
  del diálogo: `stopCountdown()` + `viewModel.selectStop(id)`.
- Sin extras de estación (apertura normal desde Home) la estación no se
  mueve: se preserva el contrato previo "apertura simple = mostrar todo".

### Archivos afectados

- `app/src/main/java/com/gosplan/valenmetro/MainActivity.kt`
- `app/src/main/java/com/gosplan/valenmetro/TripPlannerActivity.kt`
- `app/src/test/java/com/gosplan/valenmetro/BoardStopHandoffTest.kt` (nuevo)

### Verificación

- TDD con RED observado: los 3 tests de comportamiento fallaban con el
  síntoma exacto (`expected: TORRENT but was: ALBORAYA PALMARET`) antes
  de implementar el consumidor.
- Suite JVM completa tras el fix: **280/280**
  (`.\gradlew.bat :app:testDebugUnitTest`), incluyendo
  `StationSelectorCharacterizationTest`, que sigue anclando el contrato
  de prefs intacto.

### Decisiones técnicas

- **Extras = autoridad, prefs = default**: las prefs siguen sirviendo al
  arranque en frío y a las aperturas normales; no se eliminó esa
  escritura para no cambiar el comportamiento de "última estación".
- **Mismo camino en frío y en caliente**: `onCreate` también prioriza
  las extras para que haya una sola semántica del handoff.
- **No se tocó `RoutePlanner`**: las `TripLeg` estaban bien orientadas
  (reconstrucción `addFirst` origen→destino); el bug era puramente de
  handoff.

---

## 2026-12-13 — El handoff del planificador se reproducía en cada recreate (banner "zombie" y estación reimpuesta)

### Feature / Área afectada

`MainActivity` (`onCreate`/`onNewIntent`), contrato de extras del
planificador (fix anterior del mismo día).

### Problema

Reporte del usuario: tras usar "VER TRENES" (o tras cambiar ajustes), el
banner de filtrado del viaje reaparecía "como si hubiera seleccionado el
planificador" aunque se hubiera descartado; parecía una caché extraña.

### Causa

Las extras del handoff viven en el **intent de la actividad**, que es
pegajoso: `MainActivity` es `singleTask` y su `intent` sobrevive a
`recreate()` (cambio de idioma en Ajustes → `LocaleHelper.needsUpdate` →
`recreate()`; también restauración del proceso desde recents). El fix de
2.7.1 hizo que `onCreate` consumiera esas extras en CADA recreación:
`setupTripFilter` resucitaba el banner y —peor aún— el handoff de
estación re-imponía la estación del tramo aunque el usuario hubiera
cambiado de estación a mano. (En 2.7.0 ya existía el replay del banner;
2.7.1 amplificó el defecto a la estación.)

### Solución

Contrato **consume-once** en `MainActivity`:
- `onCreate`: con `savedInstanceState == null` (entrada nueva) aplica
  estación y filtro y luego `consumeHandoffExtras()` retira las 4 claves
  del intent activo; con `savedInstanceState != null` (recreate/restore)
  NO re-aplica nada y llama a `viewModel.clearTripFilter()` para sostener
  el invariante "sin banner = no filtro" (el ViewModel sobrevive al
  recreate y podía quedar filtrando en silencio).
- `onNewIntent`: aplicar → consumir (mismo retiro de extras).
- La estación sobrevive al recreate por la vía correcta: `openBoardForLeg`
  persiste la estación de subida en prefs, y la rama de restore usa prefs.

### Archivos afectados

- `app/src/main/java/com/gosplan/valenmetro/MainActivity.kt`
- `app/src/test/java/com/gosplan/valenmetro/BoardStopHandoffTest.kt` (+2 casos)

### Verificación

- RED observado: los 2 casos nuevos fallaban contra 2.7.1 (extras
  remanentes en el intent vivo y banner VISIBLE tras `recreate()`).
- Suite JVM completa tras el fix: **282/282**
  (`.\gradlew.bat :app:testDebugUnitTest`).

### Decisiones técnicas

- **Retirar las extras además de ignorarlas en restore**: `removeExtra`
  cubre recreaciones dentro del proceso vivo; la guarda de
  `savedInstanceState` cubre restauración post-muerte del proceso (donde
  el sistema reentrega el intent original, ya que las mutaciones de
  `removeExtra` no persisten fuera del proceso).
- **No se movió el filtro al bundle de estado**: el handoff es por
  definición efímero (una navegación), no estado de usuario; las prefs ya
  cumplen el rol de persistencia de estación.

---
