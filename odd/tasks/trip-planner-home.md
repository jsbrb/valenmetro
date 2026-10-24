# Feature: Home de 3 opciones + Planificador de viaje

## Objetivo
Añadir a valenmetro una pantalla de inicio con tres opciones: (1) Localiza tu estación
más cercana (geolocalización + enlace a Google Maps), (2) Tablón de anuncios (app actual),
y (3) Planifica tu viaje (ruteo por la red de Metrovalencia con filtro direccional visual
en el tablón).

## Problema / Por qué
La app hoy solo responde "¿cuándo pasa mi tren en la estación X?". El usuario quiere
además: "¿dónde está la estación más cercana?" y "¿cómo llego a Y?". El planificador
reutiliza la infraestructura GTFS existente (stops.txt ya incluye stop_lat/stop_lon;
144 paradas, una fila por estación física) y la API en tiempo real (PrevisionDto expone
line + destino por tren) para mostrar solo los trenes que sirven al viaje del usuario.

## Decisiones de diseño (acordadas con el usuario)
- Home con 3 opciones (mejor que 2: la opción "estación cercana" construye la
  infraestructura de geolocalización que reutiliza el planificador).
- Origen del viaje: estación más cercana al usuario (geolocalizada) con override manual
  (fallback si se niega el permiso).
- Destino: estación directa O dirección (Geocoder → estaciones más cercanas a esa
  dirección → el usuario elige).
- Filtro direccional: tablón filtrado por (línea, destino normalizado sin acentos).
- Motor de rutas: Dijkstra sobre GTFS estático; trasbordo = cambiar de línea en el mismo
  stop_id (penalización configurable ~4 min); tiempo real solo para el filtro del tablón.

## Alcance autorizado
- Rama `feature/trip-planner` desde develop sincronizado (fdd1b91). Merge a develop al relevar.
- Nuevos: HomeActivity, NearestStationActivity, TripPlannerActivity, location/, routing/, GeoUtils.
- Modificados: Stop, GtfsParser (parseo lat/lon), MainViewModel (TripFilter), MainActivity
  (extras de filtro), AndroidManifest (launcher + ACCESS_COARSE_LOCATION), strings es/ca,
  CHANGELOG.md, privacy-policy.html (mención del permiso de ubicación).
- Sin dependencias nuevas: LocationManager y Geocoder del framework.

## Restricciones
- TDD: sin configuración estricta en el proyecto; convención existente = tests JVM
  (JUnit4 + Truth + Robolectric) en el mismo commit que el comportamiento. Comando:
  `gradlew :app:testDebugUnitTest`.
- i18n: todo string nuevo en values (es) y values-ca.
- Commits: work-unit por fase, Conventional Commits, tests+docs con el código.
- RDD nativo: on. Tras cada work-unit commit: `gentle-ai review assess` y seguir su veredicto.

## Checklist
- [x] T0-step0: sincronizar develop con main (ff 81ccdc1→fdd1b91) + push + crear rama
- [x] T0: Stop con lat/lon + GtfsParser.parseStops + data/GeoUtils (haversine) + tests
- [x] T1: HomeActivity (launcher, 3 cards) + manifest + strings es/ca
- [x] T2: location/LocationProvider (permiso COARSE + one-shot) + NearestStationActivity
      (lista ordenada por distancia + deep link Maps) + fallback manual + tests de lógica pura
- [x] T3: routing/MetroGraph + routing/RoutePlanner (Dijkstra → TripLegs) + tests
      (fixtures sintéticos + validación Torrent→Aeroport con GTFS real: contiguidad,
      ≤2 trasbordos, tiempo plausible; Patraix sin trasbordo)
- [x] T4: TripPlannerActivity (origen auto/manual, destino estación/dirección,
      tramos visuales con colores de línea, CTA a tablón filtrado)
- [x] T5: TripFilter en MainViewModel (RealTime + Scheduled) + banner "Viaje a X"
      + normalización de acentos + tests
- [x] T6: CHANGELOG.md (entrada "Sin publicar"; privacy-policy ya actualizada; bump queda para el release)

## Criterios de aceptación
- Home muestra 3 opciones y las tres abren su pantalla.
- Estación cercana: lista por distancia en línea recta (etiquetada como tal) y el tap
  abre Maps con origen=usuario, destino=estación. Sin permiso → selector manual.
- Planificador: destino estación o dirección; ruta en tramos con línea, dirección,
  trasbordos y tiempo estimado; cada tramo abre el tablón filtrado a esa dirección.
- Tablón filtrado: solo trenes de la línea y dirección del tramo; banner con botón
  quitar filtro; sin filtro = comportamiento actual intacto.
- Todos los tests existentes siguen en verde tras cada fase.

## Riesgos conocidos
- Headsign GTFS vs destino API pueden diferir en acentos/formato → normalización
  (minúsculas + strip diacritics) validada en T5 con respuestas reales.
- Geocoder no disponible en dispositivos sin GMS → fallback a selector de estación.
- Distancias en línea recta ≠ distancia caminando → etiqueta explícita en UI.

## Hallazgos de review R3 (lineage review-076ad8bbe555b22b, aprobada) — follow-ups
Corregidos en su momento (fix(nearest)):
- Timeout compartido que mataba el fallback de red → presupuesto partido por intento, red primero.
- Excepción sin capturar en locate() → try/catch con rethrow de CancellationException.
- Ranking vacío sin estado → renderUnavailable().
- Tests que mutaban el locale de la JVM sin restaurarlo.

Pendientes (no bloqueantes, decididos como trabajo posterior):
- COARSE-only en Android 12+ se difumina a escala ~km (R3-coarse-redaction):
  RESUELTO — el usuario decidió pedir FINE + COARSE (commit feat de permisos);
  acepta también COARSE sola si el usuario elige "aproximada".
- bestLastKnown sin cota de antigüedad (R3-stale-last-known).
- Callbacks de ubicación no desregistrados en cancelación (R3-cancel-leaves-callbacks).
- formatDistance usa Locale.getDefault() en vez del idioma de la app (R3-distance-locale-mismatch).
- Paths de degradación de NearestStationActivity sin tests Robolectric (R3-degradation-paths-untested).

## Hallazgos de review R3 del motor de rutas (lineage review-a3b860184fa4b0aa, aprobada)
Corregidos tras el burn:
- Trips descartados silenciosamente en fromGtfs → droppedTripCount expuesto + aserción drop=0 con feed real.
- primaryHeadsign sin regla de desempate → count primero, luego lexicográfico mayor (pineado en test).
- KDoc de determinismo sobrevendido → redactado honesto (estable por runtime, no regla explícita).
- Tests de datos reales con ids mágicos → resolución por nombre de estación.
- Caché estática inerte en Robolectric → eliminada (build por test, coste documentado).

Pendiente (aceptado): unicidad de short_name como identidad de línea documentada como supuesto
(R3-linename-identity-merge); si el feed de FGV cambiara, droppedTripCount/tests lo delatarían.

## Descubrimiento post-merge develop (2026-09-29)
- El GTFS bundleado (calendar_dates.txt) cubre SOLO 111 fechas entre 2026-06-17 y
  2026-12-31; hay huecos (p.ej. 2026-09-28..10-01 completos ausentes). En días sin
  calendario, LocalGtfsDataSource devuelve SERVICE_ENDED ("Servicio finalizado por hoy")
  aunque sea hora punta — en producción lo enmascara MetroAPI (online-first), pero el
  fallback offline miente esos días.
- Tests afectados corregidos para esperar la razón real del calendario de hoy
  (expectedWhenNoTrains()).
- FOLLOW-UP de producto/datos pendiente: distinguir "sin datos de calendario para hoy"
  de "servicio finalizado" y/o regenerar el feed GTFS con calendario completo.

## Corrección UX: confirmación de dirección en el planner (2026-10-03, dcb95ac)
- Reporte del usuario: el destino por dirección resolvía el PRIMER match del
  Geocoder (maxResults=1) sin mostrarlo — "Avenida del Puerto" podía caer en
  Oviedo y el planner sugería "estaciones más cercanas" a Oviedo sin avisar.
- Fix: geocode x5 → filtro por distancia a la red
  (NearestStationFinder.isWithinNetworkArea, ≤30 km, data-driven sobre stops.txt —
  Catarroja pasa, Madrid no) → diálogo de confirmación con dirección completa +
  localidad (¿A dónde quieres ir?) → solo tras el tap se abre el selector de
  estaciones, ahora con distancias reales (antes vacío).
- Verificado en emulador: diálogo visible con "Av. del Port, València, Valencia,
  España" / "València, Comunidad Valenciana". Suite verde (3 tests nuevos del
  filtro: dentro / fuera / umbral).
- Nota verificada: Catarroja NO tiene estación en el feed GTFS (la rama sur de L1
  termina en Castelló de la Ribera) — el ejemplo del usuario era exacto.
- Refinamiento posterior (76a5625, feedback del usuario): filas del diálogo ahora
  VERTICALES (calle arriba, localidad debajo — la horizontal aplastaba la calle) y
  prompt opcional de número de portal para matches sin dígitos (una avenida larga
  geocodifica al centro de la calle; con número se geocodifica el punto exacto).
  Verificado en emulador: prompt visible, "210" afinó el punto (Ayora a 392 m vs
  401 m del centro de calle). SALTAR conserva el punto de calle; matches con
  número ya incluido no preguntan.

## Corrección de coordenadas de estaciones (auditoría OSM, 2026-10-24, 27ec778)
- Reporte del usuario: de pie EN Torrent, "estación cercana" la situaba a 147 m.
- Auditoría de las 144 paradas contra OpenStreetMap (Overpass, match por nombre
  normalizado exacto): 12 estaciones con desvío >75 m corregidas en stops.txt
  (Torrent 161 m, València Sud 153, Campanar 144, Túria 105, Safranar 78,
  Mislata Almassil 148, Ayora 150, Font del Barranc 179, La Vallesa 302,
  Espioca 531, Castelló 432, Col·legi El Vedat 1319). 52 paradas sin match OSM
  quedan con coords oficiales; desvíos ≤75 m no se tocan (andén vs entrada).
- Falsos matches EXCLUIDOS a propósito: Sagunt (el nodo OSM es el pueblo a 22 km;
  la parada GTFS es la del tranvía L4 nombrada por la Carrer de Sagunt —
  verificado por trip entre Pont de Fusta y Marxalenes), Vicente Zaragozó/
  Mislata/Cabanyal (matches "contains" que emparejan estaciones distintas).
- StopsTest actualizado: anclaba las coords viejas (erróneas) de Torrent.
- Verificado: geo fix del emulador en la coord OSM real de Torrent → "Torrent
  0 m" en Estación cercana (antes 147 m). Suite 238 tests verde.
- IMPORTANTE para la regeneración del feed (expira 2026-12-27): el productor
  oficial vuelve a traer coordenadas desplazadas — re-aplicar esta corrección
  (los valores OSM quedan en la memoria del proyecto y en el commit 27ec778).

## Registro de rutas por tarea
| Tarea | Ruta | Evidencia del trigger |
|-------|------|----------------------|
| T0-step0 | inline | git state: bash directo |
| T0 | inline (override) | writer delegado cancelado por transporte 2x; trabajo ya aplicado, verificado y commiteado inline |
| T1..T6 | inline (override) | transporte de sub-agentes inestable en esta sesión; lectura acotada + verificación completa inline |

## Próximo paso
T0 — fundación GTFS (writer delegado).
