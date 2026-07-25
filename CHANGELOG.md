# Changelog

## [2.3.0] - 2026-07-25

### Added
- Selector de parada con indicador visual: botón con borde y caret (▼) para mostrar claramente que es interactivo

### Changed
- La aplicación se bloquea en modo vertical (portrait) para mejor experiencia de uso
- Actualizado a Android 16 (SDK 36) por requisito de Google Play (deadline 31 ago 2026)
- Toolchain actualizado: AGP 8.9.3, Gradle 8.11.1, Kotlin 2.0.21

## [2.2.0] - 2026-07-14

### Added
- Cuenta regresiva en tiempo real: los minutos mostrados se actualizan cada segundo, interpolando entre refrescos de la API
- 14 tests Robolectric para LocalGtfsDataSource con assets GTFS reales
- 4 tests Espresso para badge de proveniencia y banner de incidencias

### Changed
- User-Agent dinámico: usa `BuildConfig.VERSION_NAME` en lugar de versión hardcodeada
- `AppContainer`: factory overrides `@VisibleForTesting` para testability
- `IncidenciasRepository`: `open class` para subclassing en tests

## [2.1.0] - 2026-07-13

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

### Known limitations
- 141 de 143 paradas mapeadas (2 sin contrapartida en MetroAPI: Amistat, Ayora → fallback GTFS silencioso)
- Notificaciones push diferidas a fase 2

## [2.0.0] - 2026-06

### Added
- App renombrada a MetroLive Torrent
- Política de privacidad
- Colores oficiales de líneas de Metrovalencia
- Pantalla de info con scroll y fade indicator
- Datos GTFS actualizados a junio 2026
- Firma de release configurada
- Edge-to-edge fix
