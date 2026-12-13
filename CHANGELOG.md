# Changelog

## [2.7.2] - 2026-12-13 (versionCode 21)

### Fixed
- El traspaso del planificador al tablón ahora se consume una sola vez: tras aplicarse, las extras se retiran del intent activo y una recreación de la pantalla (cambio de idioma, recreación del sistema, restauración tras cierre del proceso) ya no resucita el banner de filtrado ni reimpone la estación del tramo. Era el efecto "caché rara": el intent pegajoso de la actividad `singleTask` volvía a entregarse en cada `onCreate`. El recreado además limpia el filtro residual del ViewModel, restaurando el invariante "sin banner = sin filtro"

### Technical
- `BoardStopHandoffTest`: dos casos nuevos (handoff en frío y en vivo consumidos una vez, banner GONE tras `recreate()`); suite 282/282

## [2.7.1] - 2026-12-13 (versionCode 20)

### Fixed
- "VER TRENES" del planificador abre ahora el tablón en la estación de subida del tramo. Antes la estación viajaba solo por SharedPreferences (que el tablón lee únicamente al crearse); como la pantalla principal es `singleTask`, si el tablón ya estaba abierto el toque llegaba por `onNewIntent` y aplicaba el filtro de línea/destino pero NO cambiaba de estación: se veían los trenes de la estación abierta anteriormente (típicamente el destino) con el banner del destino, lo que parecía un viaje invertido
- La entrega de estación se formalizó como extras de intent (`EXTRA_BOARD_STOP_ID` / `EXTRA_BOARD_STOP_NAME`), consumidas en `onCreate` (las extras ganan sobre las prefs) y en `onNewIntent`; un intent sin extras de estación nunca mueve la estación (apertura normal intacta)

### Technical
- Nuevo `TripPlannerActivity.boardIntent(context, leg, boardingStopName)`: único constructor del intent del atajo al tablón (línea + headsigns + estación de subida), con la escritura de prefs conservada como default para aperturas posteriores
- Tests: `BoardStopHandoffTest` (4 casos Robolectric: tablón vivo via `onNewIntent`, apertura sin extras, arranque en frío con extras, y contrato del intent del planificador); suite completa 280/280

## [2.7.0] - 2026-12-08 (versionCode 19)

### Added
- Los destinos largos del tablón scrollean horizontalmente (marquee), como los paneles de estación reales, en vez de truncarse con "…". Con los nombres cortos habituales no hay cambio visible: el scroll solo se activa cuando el texto no cabe (por ejemplo, con escalas de fuente grandes de accesibilidad)
- Los textos del selector (PREFERIDES/RECENTS/TOTES) y de los temas (Ambre/Verd/Blau) tienen ahora su versión valenciana; el test de paridad `StringsParityTest` garantiza que todo string exista en ambos idiomas

### Fixed
- El selector de estaciones se abre siempre garantizado en el primer arranque sin estación guardada (antes dependía del orden de despacho de dos colectores y podía consumirse sin abrirse)
- Ubicación: acceso correcto a "fix simulado" en Android 8–10 (`isMock` es API 31 y lanzaba `NoSuchMethodError` al aceptar caché de posición)
- El botón "Ver líneas" del menú de inicio sigue el tema activo (ámbar/verde/azul) igual que los otros tres; antes conservaba el ámbar fijo del estilo
- Al cambiar el idioma en Ajustes y volver atrás, todas las pantallas se recargan en el nuevo idioma; antes solo el tablón lo detectaba y el resto mostraba textos viejos hasta su recreación
- "Ver líneas" ya no puede cerrar la aplicación si la carga del catálogo GTFS falla: muestra un mensaje de error en pantalla (degradación elegante, como el resto de pantallas)

### Technical
- El diálogo selector de estaciones se extrajo de la pantalla principal a una clase propia, con tests de caracterización escritos antes del movimiento (orden de secciones, búsqueda sin acentos, estado vacío, persistencia al elegir estación)
- Tests nuevos de contrato y regresión: mapeo de errores de transporte de MetroApi (con corrección: el fallo de deserialización HTTPS llegaba como `Unknown` en vez de `ParseError`), propagación de `CancellationException`, reloj inyectable en la fuente GTFS local (test determinista de horarios caducados), store de favoritos/recientes, y los tres fixes de arriba

## [2.6.0] - 2026-10-24 (versionCode 18)

### Added
- Nueva pantalla de inicio con cuatro opciones: Tablón, Estación cercana, Planifica tu viaje y Ver líneas
- Estación cercana: ordena las estaciones por distancia en línea recta desde tu ubicación (etiquetada como tal) y abre la ruta a pie en Google Maps al tocar una estación. Sin permiso de ubicación ofrece acceso directo al tablón
- Planifica tu viaje: origen autodetectado por geolocalización (con selección manual), destino por estación o por dirección (geocodificación con confirmación del usuario y filtrado al área de la red, con número de portal opcional para calles largas), y cálculo de la ruta más rápida por la red de metro con Dijkstra sobre los datos GTFS
- Ver líneas: las 10 líneas de la red con sus colores oficiales y, para cada destino, el recorrido completo parada a parada en orden real (las líneas con ramales muestran cada destino por separado)
- Rutas visuales por tramos: badge con el color oficial de cada línea, dirección del tren, estaciones de subida/bajada, transbordos y tiempo total estimado
- Tablón filtrado por viaje: desde cada tramo, "VER TRENES" abre el tablón mostrando solo los trenes de esa línea y dirección (banner "🚇 línea → destino", tocar para quitar el filtro). La comparación ignora acentos y mayúsculas ("Bétera" = "Betera") porque GTFS y la API en tiempo real escriben las estaciones distinto
- El menú de inicio muestra la versión de la app en pequeño bajo el título VALENMETRO

### Changed
- El permiso de ubicación (precisa + aproximada) se solicita solo al usar las funciones que la necesitan; la ubicación nunca sale del dispositivo
- El tablón vuelve a ser la pantalla principal de la app; el menú se abre con el nuevo botón MENÚ
- Pie "APP creada por TheNorthCode" restaurado en el tablón, con su parpadeo sutil (respeta la escala de animación del sistema)
- El botón VOLVER del tablón se sustituye por dos botones: MENÚ y SALIR
- El menú muestra iconos de ajustes e información con leyenda, iguales a los del tablón

### Technical
- `Stop` ahora incluye latitud/longitud de `stops.txt`; `GeoUtils` con distancia haversine pura (JVM)
- `LocationProvider`: ubicación one-shot framework-only (sin dependencia de play-services), presupuesto de timeout partido por intento (red primero, GPS de respaldo) y degradación graceful en todos los fallos
- Motor de rutas `MetroGraph` + `RoutePlanner`: grafo de paradas con aristas por línea (segundos mínimos por segmento, headsigns válidos acumulados), Dijkstra sobre estados (estación, línea) con penalización de trasbordo, y colapso a tramos. `droppedTripCount` expone feeds incompletos
- `TripFilter` en `MainViewModel` con ventana de fetch ampliada (30 trenes) mientras filtra; el filtro aplica tanto a datos en tiempo real como programados
- Tests: motor de rutas (8 sintéticos + 4 con GTFS real), finder/URL builder de estaciones, normalización de nombres, filtro de viaje en el ViewModel, catálogo de líneas con el feed real, y wiring de Home/planner/líneas con Robolectric
- Coordenadas de 12 estaciones corregidas contra OpenStreetMap (Torrent entre ellas, ~160 m desplazada en el feed oficial); la auditoría queda documentada para la próxima regeneración del feed
- Política de privacidad actualizada: uso de ubicación en el dispositivo y consultas a MetroAPI documentados

## [2.5.2] - 2026-09-28 (versionCode 17)

### Fixed
- Rechazo de Google Play (política de afirmaciones engañosas): eliminado de la descripción de la tienda el enlace roto al detalle de dataset del NAP (`nap.transportes.gob.es/Files/Detail/967`, 404); las fuentes listadas pasan a ser la web de Metrovalencia, FGV y la raíz del NAP (`nap.transportes.gob.es`)
- La renuncia de responsabilidad sube al principio del listado de la tienda: no afiliada, no autorizada, no representa a ninguna entidad pública (antes estaba al final)
- Nueva sección de aviso de no-oficialidad con fuentes oficiales en la pantalla "Acerca de" (`InfoActivity`), en español y valenciano
- Listing de Play Store versionado ahora en `docs_propios/listing-play-store.md` como fuente única de verdad

## [2.5.1] - 2026-09-27 (versionCode 16)

### Fixed
- El cambio de idioma no aplicaba en instalaciones desde Google Play: los App Bundles entregan a cada dispositivo solo los idiomas que coinciden con el idioma del sistema (language splits), por lo que el valenciano nunca llegaba a teléfonos configurados en español y el selector caía al idioma por defecto. Ahora todos los idiomas viajan en el módulo base (`bundle.language.enableSplit = false`), igual que en las instalaciones directas de APK

## [2.5.0] - 2026-09-27 (versionCode 15)

### Added
- Pantalla de Ajustes: nueva pantalla con estética LED retro (⚙ en la pantalla principal reemplaza el botón de tema). Incluye selección de tema y toggle para mostrar hora de llegada
- Clasificación de errores: los mensajes ahora distinguen entre "Servicio finalizado por hoy", "Sin datos disponibles", "Estación cerrada", "Error de conexión" y "Horarios desactualizados" (antes todo mostraba "No hay próximos trenes")
- Detección de vencimiento GTFS: si la fecha actual supera el último día en `calendar_dates.txt`, se muestra "Horarios desactualizados" (ErrorReason.STALE_DATA)
- Manejo de errores en carga inicial: si `loadData()` falla, se muestra el error con un botón "Reintentar" (nuevo estado `TrainUiState.Error`)
- Pull-to-refresh: gesto para refrescar manualmente con throttle de 5 segundos (SwipeRefreshLayout)
- Búsqueda de estaciones sin acentos: el selector normaliza acentos usando `java.text.Normalizer`, así "angel" encuentra "Àngel Guimerà"
- Estado vacío en selector: muestra "Sin resultados" cuando el filtro no encuentra estaciones
- Estaciones recientes: las últimas 5 estaciones seleccionadas aparecen al tope del selector con encabezado "RECIENTES"
- Estaciones favoritas: botón ★ por fila para marcar/desmarcar, sección "★ FAVORITAS" al tope del selector
- Localización valenciana: todas las strings de la UI traducidas al valenciano (`values-ca/`)
- Selector de idioma en Ajustes (Español/Valencià): el cambio aplica a TODA la app vía `attachBaseContext` + `LocaleHelper` (patrón `createConfigurationContext`), con recreate automático de las actividades abiertas
- Botón VOLVER en la pantalla de Ajustes (mismo estilo que InfoActivity)

### Fixed
- Crash al rotar a landscape: el `loadingSpinner` ahora existe en `layout-land/activity_main.xml` (faltaba desde el merge de `feature/loading-on-station-change`)
- Estación no seleccionable en el desplegable: el `ImageButton` de la estrella fuerza `focusable=true` en su constructor (ignora el atributo XML), y un descendiente focusable hace que `AbsListView` bloquee `OnItemClick` en TODA la fila. Corregido con `descendantFocusability="blocksDescendants"` en la raíz de la fila + override programático `isFocusable=false`. Verificado en emulador con taps reales
- Instancias duplicadas de `MainActivity` apiladas (relanzamientos desde Android Studio/adb sobre instancia viva creaban una segunda Activity con su propio diálogo debajo): `launchMode="singleTask"`

### Changed
- Hora de llegada: ahora es opcional, controlada por Ajustes (OFF por defecto). Antes se mostraba siempre
- Tipografía uniforme en Ajustes: estilos `LedText.SettingsTitle/SettingsOption/SettingsValue` (misma fuente y tamaño en todas las opciones)
- Countdown optimizado: actualiza solo el texto de los minutos en vez de re-inflar todas las filas cada segundo (mejor rendimiento y preserva el foco de TalkBack)
- Índice stop_times: construido una vez en `loadData()` para lookups O(1) por estación en vez de escanear 6.4MB en cada query

### Accessibility
- Parpadeo del mensaje personal respeta la configuración de animaciones del sistema (`ANIMATOR_DURATION_SCALE`)

### Technical
- Enum `ErrorReason` en `TrainResult.Error` para clasificar errores por tipo (SERVICE_ENDED, NO_DATA, STATION_CLOSED, NETWORK_ERROR, STALE_DATA, UNKNOWN)
- Método `retry()` en `MainViewModel` para reintentar la carga tras un fallo
- Método `refresh()` en `MainViewModel` para refresh manual con throttle
- `SettingsManager` para preferencias de usuario (mismo patrón que `ThemeManager`)
- `LocaleHelper` para el idioma por-app: wrap de contexto con `createConfigurationContext` + detección de cambio para recreate; reemplaza el `resources.updateConfiguration` deprecado
- `SettingsActivity` con estética LED retro coherente con el resto de la app
- Test JVM de paridad de IDs entre layouts (`LayoutParityTest`): detecta automáticamente cuando un feature se agrega a una orientación pero no a la otra
- Tests actualizados para verificar el `errorType` en `LocalGtfsDataSourceTest` y `RemoteMetroApiDataSourceTest`
- Dependencia `androidx.swiperefreshlayout:swiperefreshlayout:1.1.0` agregada
- Funciones helper para recientes y favoritos usando SharedPreferences con JSON

## [2.4.1] - 2026-08-10 (versionCode 14)

### Added
- `docs/TECHNICAL_CONTEXT.md`: memoria técnica acumulativa del proyecto dentro del repositorio

### Fixed
- Avisos de incidencias vacíos (solo números de línea sin explicación): ahora cada aviso muestra su descripción legible (`text` del API) cuando no hay categoría estructurada (`incident_types`)
- Avisos de incidencias repetidos: la misma alerta ya no aparece varias veces (deduplicación por firma compuesta timestamp + líneas afectadas)
- Alertas meteorológicas irrelevantes (tormentas, olas de calor) dejaron de ocupar la pantalla: se filtran salvo alertas AEMET de nivel ROJA. Las incidencias de servicio (retrasos, obras, problemas técnicos, circulación interrumpida) se preservan siempre

### Technical
- `ai_classification.is_incident` del API se usa como señal primaria de filtrado meteorológico (verificado en vivo: ya no es siempre `null`; poblado para alertas vía `/v2/incidencias`, `null` en `/incidencias/parse`)
- Detección bilingüe (castellano + valencià) de niveles AEMET (NARANJA/AMARILLA/VERDE/ROJA/VERMELLA) vía regex
- KDoc de `Incidencia.kt` e `IncidenciasV2Dto.kt` corregido: `ai_classification` ya no es «siempre null»
- Cobertura de tests: 132 → 148 tests unitarios JVM

## [2.4.0] - 2026-08-03 (versionCode 13)

### Added
- Vista de extremo a extremo (edge-to-edge) en Android 15+: el contenido se extiende bajo las barras del sistema gestionando los insets correctamente
- Rotación permitida en la pantalla de información (InfoActivity); la pantalla principal sigue bloqueada en vertical

### Changed
- Material Components actualizado de 1.11.0 a 1.12.0 para eliminar el uso de APIs obsoletas de color de barra de estado/navegación
- Activada la optimización R8 y la reducción de recursos en la build de release (APK de 8,82 MB a 2,88 MB, −67 %)

### Technical
- Regla ProGuard `-dontwarn org.slf4j.impl.StaticLoggerBinder` para desbloquear la minificación con Ktor/slf4j
- Dependencia `androidx.activity:activity-ktx:1.8.2` para `enableEdgeToEdge()`

## [2.3.0] - 2026-07-25 (versionCode 12)

### Added
- Selector de parada con indicador visual: botón con borde y caret (▼) para mostrar claramente que es interactivo

### Changed
- La aplicación se bloquea en modo vertical (portrait) para mejor experiencia de uso
- Actualizado a Android 16 (SDK 36) por requisito de Google Play (deadline 31 ago 2026)
- Toolchain actualizado: AGP 8.9.3, Gradle 8.11.1, Kotlin 2.0.21

## [2.2.0] - 2026-07-14 (versionCode 11)

### Added
- Cuenta regresiva en tiempo real: los minutos mostrados se actualizan cada segundo, interpolando entre refrescos de la API
- 14 tests Robolectric para LocalGtfsDataSource con assets GTFS reales
- 4 tests Espresso para badge de proveniencia y banner de incidencias

### Changed
- User-Agent dinámico: usa `BuildConfig.VERSION_NAME` en lugar de versión hardcodeada
- `AppContainer`: factory overrides `@VisibleForTesting` para testability
- `IncidenciasRepository`: `open class` para subclassing en tests

## [2.1.0] - 2026-07-13 (versionCode 10)

### Added
- Integración con MetroAPI (metroapi.alexbadi.es) para datos en tiempo real
- Llegadas de tren en vivo cuando la parada está abierta y hay predicciones
- Fallback automático a horarios programados (GTFS) cuando no hay conexión o la API falla
- Badge de proveniencia: "EN VIVO" (datos en tiempo real) / "PROGRAMADO" (horario estático)
- Incidencias de servicio con doble capa:
  - Banner global para incidencias del sistema
  - Incidencias filtradas por las líneas de la parada activa
- Cadena de fallback para incidencias: v2 (endpoint completo) → parse (estable) → cache local
- Cache local de incidencias con TTL de 120 segundos
- Refresco automático: previsions cada 75s, incidencias cada 120s
- Feature flag `BuildConfig.ENABLE_METROAPI` para activar/desactivar la integración
- 103 tests unitarios + 14 tests Robolectric + 4 tests Espresso cubriendo: fallback chain, DTOs, cache TTL, clasificación de incidencias, mapeo de paradas, LocalGtfsDataSource con assets GTFS reales, UI (badge de proveniencia y banner de incidencias)
- Mención a MetroAPI en la pantalla de información

### Changed
- `TrainRepository` refactorizado a patrón online-first con fallback GTFS
- `GtfsParser` envuelto por `LocalGtfsDataSource` sin modificar su lógica
- Pantalla de info: actualizada la descripción para reflejar datos en tiempo real
- User-Agent configurado para cumplir con los requisitos de MetroAPI

### Technical
- Networking: Ktor 2.3.13 + kotlinx.serialization 1.6.3
- Arquitectura: `TrainDataSource` interface con `RemoteMetroApiDataSource` + `LocalGtfsDataSource`
- `TrainResult` sealed class: `RealTime` / `Scheduled` / `Error`
- `StopIdMapper`: mapeo estático GTFS → MetroAPI por coordenadas exactas (141 de 143 paradas)
- Nota de versionCodes: los códigos 5–9 corresponden a builds internos de desarrollo durante la integración de MetroAPI (julio 2026) y nunca se publicaron

### Known limitations
- 141 de 143 paradas mapeadas (2 sin contrapartida en MetroAPI: Amistat, Ayora → fallback GTFS silencioso)
- Notificaciones push diferidas a fase 2

## [2.0.1] - 2026-05-23 (versionCode 4)

### Changed
- Release técnica para re-publicación en Google Play: bump de `versionCode` de 2 a 4 (el 3 correspondió a un build interno no publicado). Sin cambios funcionales respecto a 2.0.0

## [2.0.0] - 2026-05-21 (versionCode 2)

### Added
- App renombrada a MetroLive Torrent
- Política de privacidad
- Colores oficiales de líneas de Metrovalencia
- Pantalla de info con scroll y fade indicator
- Datos GTFS actualizados a junio 2026
- Firma de release configurada
- Edge-to-edge fix
- Package renombrado de `com.example.metro_torrent` a `com.gosplan.valenmetro`

## [1.0.0] - 2026-05-18 (versionCode 1)

### Added
- Metro Torrent (nombre original de la app): panel LED retro para consultar los próximos trenes de Metrovalencia
- Datos 100% offline: feed GTFS completo empaquetado en `assets/gtfs/` (261.999 líneas en `stop_times.txt`)
- `GtfsParser` con streaming de `stop_times.txt` línea por línea (memoria acotada)
- `TrainRepository` con cálculo de próximos trenes: filtrado por servicios activos del día (`calendar_dates.txt`), trenes futuros, orden ascendente y límite de resultados
- Selector de estación con Torrent por defecto (sin persistencia: al reiniciar volvía a Torrent)
- Reloj en tiempo real, mensaje personal con animación de parpadeo y botón SALIR

### Technical
- Sin networking: la única fuente de datos es el GTFS estático empaquetado
- versionName original: "1.0"
