# Changelog

## [2.1.0] - 2026-07-13

### Added
- Integración con MetroAPI (metroapi.alexbadi.es) para datos en tiempo real
- Llegadas de tren en vivo cuando la parada está abierta y hay predicciones
- Fallback automático a horarios programados (GTFS) cuando no hay conexión o la API falla
- Badge de proveniencia: "EN VIVO" (datos en tiempo real) / "PROGRAMADO" (horario estático)
- Incidencias de servicio con doble capa:
  - Banner global para incidencias del sistema
  - Incidencias filtradas por las líneas de la parada activa
- Cadena de fallback para incidencias: v2 (con IA) → parse (estable) → cache local
- Cache local de incidencias con TTL de 120 segundos
- Refresco automático: previsions cada 75s, incidencias cada 120s
- Feature flag `BuildConfig.ENABLE_METROAPI` para activar/desactivar la integración
- 103 tests unitarios cubriendo: fallback chain, DTOs, cache TTL, clasificación de incidencias, mapeo de paradas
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
- `StopIdMapper`: mapeo estático GTFS → MetroAPI (39 paradas verificadas)

### Known limitations
- 39 de ~143 paradas mapeadas (el resto usa GTFS fallback silenciosamente)
- Tests instrumentados (Espresso) y Robolectric pendientes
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
