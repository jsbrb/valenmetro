# Feature: Tema en onResume + versión en el menú

## Objetivo
1. Fix: al cambiar el tema en Ajustes, la pantalla de menú (y el resto sin hueco)
   deben reflejarlo al volver, sin pasar por el tablón.
2. Feat: mostrar la versión de la app (v + versionName) en pequeño bajo el título
   VALENMETRO del menú.

## Problema / Por qué
Reporte del usuario: "cuando cambio el tema desde ajustes del menú, no se actualiza
al no ser que vaya a tablón y vuelva al menú". Y quiere la versión visible en el menú.

## Diagnóstico (verificado con evidencia)
- HomeActivity aplica tema SOLO en onCreate (línea 45); no tiene onResume.
  MainActivity (274-289) y SettingsActivity (65-68) SÍ re-aplican en onResume —
  por eso el síntoma es solo al volver al menú. Ir al tablón "arregla" porque
  colapsa Home (singleTask) y se recrea.
- Mismo hueco (solo onCreate) en InfoActivity (48), NearestStationActivity (80)
  y TripPlannerActivity (99). Todas leen ThemeManager.getColors dentro de
  applyTheme → idempotente, seguro re-llamar desde onResume.
- Versión: patrón existente en InfoActivity:74-78 ("v" + BuildConfig.VERSION_NAME,
  seteado en applyTheme, colors.dim).

## Decisiones de diseño (acordadas con el usuario)
- Fix con el patrón ya establecido en el proyecto: onResume → applyTheme(), en las
  4 pantallas con hueco (Home es la reportada; las otras 3 mismo bug latente).
  Sin compare-and-skip (pantallas livianas, applyTheme idempotente).
- Versión como "v" + BuildConfig.VERSION_NAME (sin i18n; mostrará v2.5.2 hasta el
  bump de release a 2.6.0), TextView homeVersion bajo homeTitle, colors.dim.

## Alcance autorizado
- Rama feature/trip-planner (continúa). Modificados: HomeActivity, InfoActivity,
  NearestStationActivity, TripPlannerActivity (onResume), activity_home.xml
  (homeVersion), HomeActivityTest (aserción versión), CHANGELOG.md.
- Sin dependencias nuevas.

## Restricciones
- TDD: convención del proyecto (tests JVM en el mismo commit). Aserción de versión
  en HomeActivityTest.
- i18n: la versión no requiere traducción.
- 2 work-unit commits: fix(home) y feat(home). Conventional Commits, sin AI.
- RDD nativo on: assess al cierre del checkpoint (slice acumulativo d8c6497..HEAD;
  el feed parked domina el riesgo — ver home-board-redesign.md y #4873).
- Observación fuera de alcance (follow-up): el live-update de IDIOMA tiene el mismo
  hueco (MainActivity chequea LocaleHelper.needsUpdate en onResume; las otras 4 no).
  Requiere recreate() — se deja anotado, no se implementa hoy.

## Checklist
- [x] M1: fix(home) onResume→applyTheme (4 pantallas) — ruta: inline — commit: 7544261
- [x] M2: feat(home) homeVersion + test — ruta: inline — commit: c4f867d
- [x] M3: CHANGELOG (bullet Added, incluido en c4f867d) + suite (BUILD SUCCESSFUL,
      13 tasks frescos) + emulador (Pixel_9 con -no-snapshot; dump UI del menú:
      VALENMETRO → v2.5.2 → 3 opciones → Información/Ajustes → footer → SALIR)

## Review (RDD)
- assess al cierre del checkpoint: high/due (high_risk; slice d8c6497..HEAD dominado
  por el feed parked; commits nuevos ~60 líneas UI).
- STATUS preflight: stop/managed_assets_outdated (v4.0.0 publicada) → continuación
  `gentle-ai sync --agent opencode` ejecutada (28 archivos gestionados actualizados)
  → preflight OK.
- Consent v3 GRANTED → START (lineage review-3df4cae68f5514e1) → 4 slots compactos →
  los 4 fallaron con `opencode_review_transport_materialization_unavailable`
  (ocurrencias 11-14 de este instalador). El fallo SOBREVIVE al sync completo de
  assets → apunta al binario/plugin, no a assets viejos. Segunda ocurrencia
  documentada en #4873 (comentario 2).
- Lineage liberado vía abandon (operator_disposition). Sistema limpio
  (action=start, applicability=unrelated).
- Conclusión: candidatos verificados por suite + dispositivo mientras el defecto
  upstream siga abierto; revisar #4873 antes de futuros ciclos de review largos.

## Criterios de aceptación
- Cambiar tema en Ajustes y volver al menú: colores actualizados sin pasar por tablón.
- Igual para Info / Estación cercana / Planificador.
- El menú muestra "v" + versionName bajo el título, en color dim, en es y ca.
- Suite completa verde; LayoutParityTest verde (activity_home no tiene variante
  land — homeVersion solo en layout base).

## Registro de rutas por tarea
| Tarea | Ruta | Evidencia del trigger |
|-------|------|----------------------|
| M1-M3 | inline | ediciones mecánicas ya diagnosticadas (especificación completa en este doc); transporte de delegación con 3 fallos documentados en esta sesión/rama |

## Próximo paso
M1 — onResume en las 4 actividades.
