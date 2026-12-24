# Diseño: gestión de áreas y polígonos georreferenciados

Estado: **propuesto, pendiente de aprobación antes de implementar.**

## 1. Objetivo

Ampliar Rumbo Austral para crear, visualizar, editar, organizar, importar y exportar áreas
georreferenciadas (potreros), de modo que reemplace también a Fields Area Measure, sin perder
su carácter de app de navegación de propósito general. Caso de uso principal: potreros de
estancias ganaderas en la Patagonia, incluyendo zonas de exclusión (ej. campos minados) que
deben descontarse de la superficie útil.

## 2. Diagnóstico de la arquitectura actual

**Motor cartográfico:** Mapbox Maps SDK Android v11 (`com.mapbox.maps:android-ndk27`,
v11.29.0), en modo clásico `MapView` + plugin de anotaciones (no el wrapper Compose).
[MapScreen.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/map/MapScreen.kt) (1394
líneas) crea un `*AnnotationManager` por capa lógica: puntos, destino, rumbo, recorrido en
vivo, recorridos guardados, medición. **No existe `PolygonAnnotationManager`** — viene en el
mismo plugin que ya se usa, así que agregarlo es extender un patrón existente, no sumar
librería.

**Persistencia:** Room 2.8.1 (KSP), BD única `rumbo-austral.db`, versión 3, con migraciones
manuales en
[AppDatabase.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/data/AppDatabase.kt)
(`MIGRATION_1_2`, `MIGRATION_2_3`) — patrón a seguir para `MIGRATION_3_4`.

**Modelo actual:**
- `Point`: lat/lon + hasta 3 `Label` (`TYPE`/`STATUS`/`ZONE`).
- `Track` + `TrackPoint`: recorrido grabado, tabla hija por fix de GPS.
- `Label`/`LabelKind`: `ZONE` ya funciona como "colección" — hoy solo se asigna a puntos.

**Importación/exportación:**
[PointFileParser.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/PointFileParser.kt)
ya detecta GPX/KML/KMZ (incluida extracción de ZIP), pero descarta explícitamente polígonos y
líneas.
[GpxIo.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/GpxIo.kt) solo exporta GPX
(waypoints + un track).

**Cálculo geodésico:**
[GeoMath.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/geo/GeoMath.kt) tiene Haversine,
rumbo y destino — nada de área/perímetro de polígono ni intersección.

**Navegación:** `AppNavHost` con 4 pestañas (Mapa/Puntos/Recorridos/Mapas offline), DI manual
vía `AppContainer`, MVVM con `StateFlow`.

## 3. Hallazgos de archivos reales (determinantes para el diseño)

Se inspeccionaron `Ankel.kmz`, `Emiliana.kmz`, `STA. FLORENCIA.kmz` y `las vacas.kml`
(estancias reales del usuario, Dropbox/GIS):

| Hallazgo | Impacto en el diseño |
|---|---|
| Un único `Folder` por estancia, mezclando `Point` + `Polygon` + alguna `LineString` suelta | La colección = estancia, compartida entre puntos y áreas → reutilizar `Label`/`ZONE` |
| QGIS envuelve **todo** polígono en `<MultiGeometry><Polygon>...`, incluso uno solo | El parser debe desenvolver `MultiGeometry`, no solo rechazarlo |
| Sin `innerBoundaryIs` (anillos/donut) en ningún archivo | No hace falta soportar huecos internos en la v1 |
| `Style`/`StyleMap` casi sin información real (mismo color para todo, `fill=0`) | El importador no debe asumir que el color del KML es significativo; usar estilo propio por defecto |
| Nombres ya traen la hectárea en texto ("Campo 5 (184 ha)") | Conservar el nombre tal cual; calcular la superficie propia como referencia, no para "corregir" el texto |
| **Santa Florencia tiene "Campo Minado 1/2/3": polígonos sueltos que se superponen a un potrero**, sin relación explícita en el KML | Requiere tipo nuevo de `Area` ("zona de exclusión") + cálculo de superficie útil por intersección geométrica — ver §5 |

## 4. Modelo de datos propuesto

**Decisión de diseño:** entidad `Area` independiente, **no** un modelo geométrico único
Point/LineString/Polygon para toda la app. `Point` y `Track` tienen formas de persistencia
muy distintas entre sí; forzarlas a un esquema común sería refactorizar sin necesidad real
para esta v1.

```
areas
  id              PK
  name            TEXT
  description     TEXT
  kind            TEXT   -- "PADDOCK" | "EXCLUSION"
  zoneLabelId     INTEGER NULL  -- FK a labels(id); reutiliza LabelKind.ZONE como colección (estancia)
  strokeColor     INTEGER
  fillColor       INTEGER
  fillOpacity     REAL
  visible         INTEGER (bool)
  createdAt       INTEGER
  updatedAt       INTEGER

area_vertices
  id              PK
  areaId          FK -> areas(id) ON DELETE CASCADE
  sequence        INTEGER   -- orden del vértice en el anillo exterior
  latitude        REAL
  longitude       REAL
  -- índice único (areaId, sequence): evita vértices duplicados/perdidos por una
  -- inserción parcial o una carrera entre ediciones.
```

Mismo patrón que `Track`/`TrackPoint` (tabla hija con `sequence`), consistente con lo ya
existente. Sin anillos interiores ni `MultiPolygon` nativo en la v1 (no se vieron en los datos
reales inspeccionados): un polígono con varias partes discontinuas se importa como varias
`Area` independientes de la misma colección.

**Convención de cierre del anillo (afecta directamente la primera etapa del plan, §9.1):**
- Se persisten los vértices **sin repetir el primero** (anillo abierto, N vértices distintos).
- El cierre se aplica **implícitamente** al calcular área y perímetro (el último vértice se
  conecta con el primero).
- El vértice de cierre (primero repetido al final) se agrega recién al generar KML u otra
  geometría que lo exija por formato.
- Se exigen **al menos 3 vértices distintos y superficie positiva**: un polígono degenerado
  (vértices repetidos, todos colineales, área ~0) se rechaza, no se guarda.

**Integridad de los vértices:** el índice único `(areaId, sequence)` evita secuencias
repetidas, pero no garantiza que la lista esté completa ni evita una escritura parcial a
mitad de camino. Guardar o reemplazar la geometría completa de un `Area` (todos sus
`AreaVertex`) debe ser una única `@Transaction` (borrar los vértices viejos e insertar los
nuevos de forma atómica), igual que ya exige el punto anterior para el reemplazo de
etiquetas.

`areas.zoneLabelId` usa `FOREIGN KEY ... ON DELETE SET NULL`, igual que las tres columnas de
etiqueta de `Point` — consistente con el resto del esquema.

**Migración `MIGRATION_3_4`:** crea `areas` y `area_vertices`, y además
**agrega `tracks.source`** (ver §7 — las rutas importadas también dependen de esta migración):

```sql
ALTER TABLE tracks ADD COLUMN source TEXT NOT NULL DEFAULT 'RECORDED';
```

Así los recorridos ya grabados quedan como `RECORDED` sin ninguna acción adicional. Sigue
siendo reversible con `DROP TABLE`/recrear la columna si hiciera falta (la versión anterior de
este documento decía "no toca tablas existentes", lo cual ya no es exacto una vez que se suma
`Track.source`).

**Colecciones:** se extiende `LabelKind.ZONE` para poder asignarse también a una `Area` (hoy
solo a `Point`). Una estancia agrupa potreros, puntos y zonas de exclusión bajo la misma Zona.

**Corrección importante (revisión de código):** compartir `ZONE` no es gratis. Hoy
[LabelDao.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/data/LabelDao.kt) (`countPointsUsing`,
`replaceInZone`, `deleteReplacing`) solo conoce la tabla `points`: al borrar o reemplazar una
Zona, ninguna `Area` que la use se recontaría ni se reasignaría a nivel de aplicación (la FK
`SET_NULL` sí actuaría a nivel de base de datos, pero el aviso "esta etiqueta la usan N
puntos" y el flujo de reemplazo de
[LabelsManagerSheet.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/labels/LabelsManagerSheet.kt)
quedarían ciegos a las áreas). Hace falta sumar el equivalente en `AreaDao`
(`countAreasUsing`, `replaceAreaZone`) y extender `deleteReplacing` para que, cuando
`current.kind == ZONE`, reasigne/cuente también sobre `areas`, dentro de la misma
`@Transaction`.

## 5. Zonas de exclusión ("campos minados") y superficie útil

- `Area.kind = EXCLUSION` marca un polígono como zona de exclusión. Mismo modelo que un
  potrero, estilo visual propio por defecto (ej. rayado rojo).
- **Detección automática de solapamiento:** al mostrar un potrero, se calculan en vivo las
  zonas de exclusión cuya geometría se superpone a la suya (predicado `intersects`), sin
  relación guardada en la BD — así, si se edita cualquiera de los dos polígonos, el resultado
  se recalcula solo, sin quedar desincronizado.
- **Superficie útil = superficie total − área de la intersección** (unión de todas las
  exclusiones solapadas, para no restar dos veces si se superponen entre sí).
- **Alcance de la intersección (v1):** solo se consideran exclusiones de la **misma
  colección** (estancia) que el potrero. Evita que, al tener dos versiones de una estancia
  importadas por separado o nombres repetidos entre estancias distintas, una exclusión de un
  lugar interfiera con un potrero de otro.
- **Áreas sin colección** (`zoneLabelId = null` — por ejemplo porque se borró la estancia como
  Zona, lo que deja sus potreros y exclusiones sin colección vía `SET_NULL`, o porque se creó
  un área suelta sin asignarle una): **no participan de ningún descuento automático**, ni como
  potrero (no se le resta nada) ni como exclusión (no descuenta a ningún potrero), ya que "misma
  colección" no se cumple entre dos valores `null`. La UI debe indicarlo de forma visible (ej.
  "Sin colección — no se calculan exclusiones") para que no se lea como "0 ha excluidas" por
  defecto, que sería engañoso.
- El descuento se aplica **aunque la zona de exclusión esté oculta** (su campo `visible` es
  solo de presentación en el mapa, no debe afectar el cálculo).
- Solo se cuentan intersecciones de **superficie estrictamente positiva** por encima de un
  umbral pequeño (para no restar por simples tangencias o imprecisión de punto flotante en
  bordes que solo se tocan).
- Los resultados geométricos intermedios (la unión de exclusiones, la intersección con el
  potrero) pueden ser multipolígonos o tener huecos — eso es normal y no implica cambiar el
  modelo persistente: son objetos `Geometry` de JTS que viven solo en memoria durante el
  cálculo, nunca se guardan como `Area`/`AreaVertex`. Lo único que se persiste o muestra es el
  número final en hectáreas.
- **Dependencia nueva a evaluar:** la intersección geométrica de polígonos (especialmente no
  convexos) no está cubierta por nada de lo ya usado en el proyecto. Propuesta: **JTS
  (`org.locationtech.jts:jts-core`)**, la librería estándar en JVM/Android para operaciones
  booleanas de polígonos (intersección/unión). Se usaría solo para la operación topológica,
  proyectando a un plano local (azimutal equidistante centrado en el polígono); la medición
  final en hectáreas se sigue haciendo con fórmula geodésica propia en `GeoMath.kt`, no con el
  área plana de JTS. Antes de sumarla, verificar si ya hay algo aprovechable en el árbol de
  dependencias de Mapbox.
- **UI:** `"533 ha totales · 480 ha útiles (53 ha excluidas)"` en el potrero; la zona de
  exclusión se lista aparte, no como un potrero más.

## 6. Cálculo geodésico (extensión de `GeoMath.kt`)

- **Perímetro:** suma de `distanceMeters` (ya existente) entre vértices consecutivos.
- **Validación de autointersección:** algoritmo de intersección de segmentos sobre el anillo
  del polígono (código nuevo, acotado).
- Todo con tests unitarios antes de tocar BD o UI.

**Corrección de precisión del área — decidido:** la versión anterior de este documento
proponía "exceso esférico sobre WGS84", pero eso mezcla dos modelos matemáticos distintos
(exceso esférico asume una esfera; WGS84 es un elipsoide). Se decidió **mantener el modelo
esférico**: mismo radio medio ya usado en `distanceMeters` y `destinationPoint`, aplicando
exceso esférico también para el área y el mismo enfoque para perímetro. Consistente con el
resto de `GeoMath.kt`, sin sumar GeographicLib ni ninguna dependencia nueva para esto (la
intersección de polígonos de §5 sigue siendo la única dependencia nueva evaluada, JTS). El
error frente al elipsoide WGS84 a los -53°S es pequeño (bien por debajo del 1% para
superficies de cientos de hectáreas) y aceptable para gestión de potreros; no pensado para
reconciliar con una mensura legal exacta.

## 7. Importación / exportación KML/KMZ

- Nuevo parser de áreas (hermano de `PointFileParser`, reutilizando su detección de ZIP/KML):
  lee `Polygon` directo o envuelto en `MultiGeometry`.
- **Corrección — `innerBoundaryIs` (anillos interiores):** la versión anterior decía
  "ignorarlo". Eso es un error: ignorar el anillo interior y quedarse solo con el exterior
  **agranda artificialmente la superficie** del potrero (el hueco deja de descontarse). Como
  la v1 no soporta anillos interiores en el modelo persistente, un polígono que traiga
  `innerBoundaryIs` debe **rechazarse explícitamente** al importar, con un aviso claro ("Campo
  X no se importó: tiene un hueco interior, no soportado todavía"), igual que hoy se avisa de
  líneas/polígonos al importar puntos. Nunca se importa recortando el hueco en silencio.
- `Folder → colección` (Zona/estancia): si ya existe una colección con ese nombre, **se
  pregunta siempre** si fusionar o crear una nueva.
- **Corrección — reimportación y duplicados:** preguntar "¿fusionar o crear colección nueva?"
  no resuelve qué pasa con cada potrero dentro de esa colección al reimportar un archivo
  actualizado (ej. reimportar Santa Florencia después de redigitalizar un límite). Se agrega
  un paso de **previsualización de conciliación**, antes de confirmar la importación,
  clasificando cada `Placemark` de polígono en:
  - **Nuevo**: no hay ningún `Area` con ese nombre en la colección elegida → se crea.
  - **Idéntico**: existe un `Area` con el mismo nombre, la misma geometría (dentro de una
    tolerancia) **y el mismo `kind`** → se omite por defecto, no se duplica.
  - **Posible actualización**: existe un `Area` con el mismo nombre pero geometría distinta →
    se muestra la diferencia y el usuario confirma si reemplaza el polígono guardado o
    conserva el existente e importa el nuevo aparte.
  La identidad para esta conciliación es `(colección, nombre)`, ya que el KML no trae ningún
  identificador estable propio.
  - **Corrección — `(colección, nombre)` no es una identidad única:** entra en conflicto con
    la decisión de separar un `MultiGeometry` de varias partes en varias `Area`, que
    naturalmente comparten el mismo nombre. La conciliación debe admitir **varios candidatos
    por nombre** (todas las `Area` de esa colección con ese nombre, no solo la primera), y
    decidir cuál es "idéntica", "actualización" o si corresponde crear una adicional
    comparando geometría contra cada candidato, no contra uno solo.
  - **Corrección — comparar geometría requiere normalizar antes de comparar**, porque dos
    anillos que describen el mismo polígono pueden diferir en: el sentido de recorrido
    (horario/antihorario), el vértice por el que empiezan (rotación cíclica), y si el primer
    vértice viene repetido al final para cerrar el anillo. Antes de comparar dos geometrías
    para la conciliación: quitar el vértice de cierre si está repetido, normalizar a un
    mismo sentido, y rotar ambas a partir de un vértice canónico (p. ej. el de menor
    `(latitud, longitud)`) antes de verificar si son la misma dentro de una tolerancia.
  - **Corrección — "geometría idéntica" no es lo mismo que "entidad idéntica":** si el
    polígono importado tiene la misma geometría que uno ya guardado pero **distinto `kind`**
    (p. ej. un área que era `PADDOCK` ahora llega como `EXCLUSION`, o viceversa), no puede
    tratarse como "Idéntico" y omitirse — ese cambio afecta directamente la superficie útil de
    los potreros que la rodean. Ese caso cae dentro de "Posible actualización", mostrando
    explícitamente que lo que cambió es la clasificación, no la forma.
- **Clasificación de zonas de exclusión al importar:** el documento anterior no decía cómo un
  polígono se identifica como `EXCLUSION` al importar (p. ej. los "Campo Minado 1/2/3" de
  Santa Florencia). Se agrega un paso de clasificación en la previsualización: el importador
  sugiere `EXCLUSION` para los nombres que calcen con un patrón simple (contienen "minado",
  "exclu", "veda", etc.), pero el usuario revisa y puede cambiar la clasificación de
  cualquier polígono antes de confirmar — nunca se asume en silencio.
- `LineString` sueltos: **se pregunta al usuario qué importar** (polígonos / puntos / líneas).
- **Corrección — líneas importadas no son un `Track`:** reutilizar el modelo de recorridos tal
  cual rompe su lógica actual. `TracksRepository.close()` calcula distancia y velocidad
  promedio a partir de `timestampMillis` reales y de `isTrackGap` (cortes por tiempo entre
  fixes de GPS) — una línea de un KML no tiene marcas de tiempo, así que "velocidad promedio"
  no tiene sentido para ella y forzarla al modelo de grabación es engañoso. Para la v1: una
  línea importada se guarda como `Track` con un campo nuevo `source` (`RECORDED` |
  `IMPORTED`); para `IMPORTED` la distancia se calcula con la suma simple de `distanceMeters`
  entre vértices consecutivos (sin lógica de huecos, que no aplica), y `avgSpeedKmh`/duración
  no se calculan ni se muestran en la UI para ese caso. Reutiliza la tabla y la pantalla de
  recorridos, pero distingue explícitamente el origen.
  - **Cuatro dependencias adicionales de `source`, confirmadas en el código, que hay que
    resolver explícitamente, no quedan implícitas por agregar la columna:**
    1. [TrackDao.kt:17](../app/src/main/java/cl/bovinoapp/rumboaustral/data/TrackDao.kt#L17)
       (`getUnfinished`, `SELECT ... WHERE endedAt IS NULL`) alimenta
       `AppContainer.interruptedRecovery` para cerrar "recorridos interrumpidos" al arrancar
       la app. Una ruta `IMPORTED` debe crearse siempre con `endedAt` ya fijado (no `null`), y
       además la consulta debe filtrar explícitamente `AND source = 'RECORDED'`, como defensa
       adicional: que una ruta importada nunca sea tratada como "grabación cortada" y
       recalculada con las estadísticas de cierre pensadas para GPS real.
    2. [AppDatabase.kt:89](../app/src/main/java/cl/bovinoapp/rumboaustral/data/AppDatabase.kt#L89)
       (`MIGRATION_2_3`) define `track_points.timestampMillis INTEGER NOT NULL`: una línea
       importada no tiene marcas de tiempo reales, pero la columna lo exige. Convención: se
       guarda un `timestampMillis` sintético (el instante de la importación, igual para todos
       los vértices de esa ruta), nunca `null` ni inventado por vértice — y el `source` del
       `Track` es lo que le avisa al resto del código que ese valor no es real.
    3. [GpxIo.kt:103-105](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/GpxIo.kt#L103-L105)
       (`exportTrack`) escribe `<time>` para cada `trkpt` sin condición. Exportar una ruta
       `IMPORTED` así metería en el GPX una hora de "grabación" fabricada, que otra app
       interpretaría como real. Para `source == IMPORTED`, `exportTrack` debe omitir el
       elemento `<time>` (el estándar GPX lo permite opcional).
    4. [MapScreen.kt:290-317](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/map/MapScreen.kt#L290-L317)
       (`computeTrackPointStats`) calcula, al tocar un punto de un recorrido mostrado en el
       mapa, tiempo transcurrido/restante y velocidad local a partir de `timestampMillis`.
       Con los timestamps sintéticos de una ruta `IMPORTED` (todos iguales), esos campos no
       saldrían vacíos sino en **0** (`elapsedMs`/`remainingMs` en 0, "0 min"), que es peor que
       no mostrar nada porque se lee como un dato real. Para `source == IMPORTED`, la UI debe
       mostrar solo lo que sigue siendo válido (distancia recorrida y distancia restante,
       ambas calculadas por geometría, no por tiempo) y ocultar tiempo transcurrido, tiempo
       restante y velocidad local.
- Reporte explícito de lo no importado (mismo patrón que ya usa `PointFileParser` con
  polígonos al importar puntos) — nunca se descarta en silencio.
- Exportación: nuevo KML/KMZ para áreas (GPX no tiene polígonos estándar). Export de puntos
  sigue como hoy; **el de tracks cambia para las rutas importadas** (ver la dependencia 3 de
  `Track.source` más arriba: `exportTrack` omite `<time>` cuando `source == IMPORTED`, en vez
  de exportar la hora sintética como si fuera real).
- **Conservar `kind` (`PADDOCK`/`EXCLUSION`) en el ciclo exportar→reimportar:** si solo se
  reconstruyera por el nombre al reimportar, una exclusión llamada "Sector Norte" (que no
  calza con ningún patrón de los sugeridos) volvería a pedir clasificación manual cada vez.
  Se guarda explícitamente en un `<ExtendedData>` propio, siguiendo el mismo criterio que ya
  usa `GpxIo` con su namespace `rumbo:label` para las etiquetas de punto (extensión propia,
  ignorable por otras apps):
  ```xml
  <ExtendedData>
    <Data name="rumboaustral_kind">
      <value>EXCLUSION</value>
    </Data>
  </ExtendedData>
  ```
  Al importar, si este dato está presente se usa directamente (sin pasar por la sugerencia por
  nombre); si no está (archivo de otro origen, como Fields Area Measure o QGIS), se cae al
  comportamiento ya descripto: sugerencia por nombre + confirmación del usuario. Si
  `rumboaustral_kind` está presente pero con un valor que no es `PADDOCK` ni `EXCLUSION` (un
  archivo de una versión futura de la app, o editado a mano), se trata como si no estuviera:
  se advierte y se pide la clasificación igual que para un archivo sin este dato, nunca se
  asume un valor por defecto en silencio.

## 8. UI y flujo

- Capa `PolygonAnnotationManager` en `MapScreen`, con click-to-select (el plugin ya soporta
  `OnPolygonAnnotationClickListener`, igual que puntos).
- La lógica de polígonos va en un archivo propio (`PolygonLayer.kt`), en vez de sumarla a
  `MapScreen.kt`, que ya tiene 1394 líneas. El resto de las capas existentes (puntos, destino,
  rumbo, recorridos, medición) **se quedan donde están, sin reordenar**: `PolygonLayer.kt` se
  conecta con ellas igual que hoy se conectan entre sí (referencias a los mismos
  `MapStateStore`/`ViewModel`), sin una limpieza general de `MapScreen.kt` que no haga falta
  para esta funcionalidad.
- Modo de edición superpuesto al mapa existente (mismo patrón que la medición de distancia
  hoy), sin pantalla nueva.
- Pantalla "Áreas" análoga a `PointsListScreen`/`TracksListScreen`: listar, organizar por
  colección, importar/exportar, ver superficie útil de cada potrero.

## 9. Plan incremental

1. `GeoMath`: área/perímetro geodésico (anillo abierto, cierre implícito, mínimo 3 vértices
   y superficie positiva) + validación de autointersección — con tests.
2. Modelo de datos: `Area`/`AreaVertex` (escritura de geometría como `@Transaction`), DAO,
   repositorio, `MIGRATION_3_4` (incluye `areas`, `area_vertices` y `tracks.source`) — con
   tests de persistencia. Incluye extender `LabelDao`/`deleteReplacing` para cubrir áreas
   (§4).
3. Intersección/superficie útil (JTS o alternativa), con el alcance "misma colección" y la
   exclusión de áreas sin colección — con tests sobre los casos reales de Santa Florencia.
4. Visualización de solo-lectura en el mapa, junto a puntos/tracks.
5. Creación/edición de polígonos sobre el mapa.
6. Pantalla de gestión de áreas (lista, colecciones, estilo, nombre).
7. Importación KML/KMZ: polígonos + zonas de exclusión + diálogo de líneas/colección
   repetida + previsualización de conciliación (nuevo/idéntico/actualización, con varios
   candidatos por nombre y comparación de geometría normalizada) + clasificación de
   exclusiones + las cuatro dependencias de `Track.source` (§7).
8. Exportación KML/KMZ.
9. Pulido: visibilidad individual/por colección, encuadre de cámara.

## 9bis. Rendimiento del cálculo de superficie útil

Calcular la intersección potrero↔exclusiones no debe repetirse en cada recomposición del mapa
ni al abrir la lista de áreas:

- **Prefiltro por rectángulo envolvente** (bounding box) antes de invocar JTS: solo se
  evalúan pares potrero/exclusión cuyos rectángulos se solapan, evitando el costo de la
  operación geométrica completa para la mayoría de los pares.
- **Fuera del hilo principal**: igual que `MapViewModel.markers` ya hace hoy con
  `flowOn(Dispatchers.Default)` para recalcular marcadores, el cálculo de superficie útil se
  resuelve en un `StateFlow` derivado con el mismo patrón, no en el hilo de UI.
- **Invalidación por reactividad, con una caché manual acotada a la firma de geometría —
  corregido tras implementar:** la idea original era apoyarse solo en `Flow` de Room (como ya
  hace `MapViewModel`) y evitar una caché propia. En la práctica, eso recalculaba las
  intersecciones JTS de **todas** las áreas en cada emisión, incluida una que solo cambia
  `visible`, nombre o estilo (sin tocar ninguna superficie). Se agregó
  [AreaMetricsCache.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/areas/AreaMetricsCache.kt):
  una caché mantenida por `AreasViewModel.items` (un único colector secuencial, no pensada para
  llamadas concurrentes) que compara una firma por área — `(id, kind, zoneLabelId,
  geometryUpdatedAt)`, ordenada por `id` para que reordenar la lista no cuente como cambio — y
  solo si la firma cambió vuelve a invocar `computeUsefulAreas`; si no, sirve el resultado
  anterior. Sigue disparándose por la reactividad de Room (un cambio real de geometría sí
  reemite y sí invalida la caché); lo que cambió es que ya no se acepta recalcular todo en cada
  emisión solo para evitar escribir esa lógica de invalidación. Probado en
  `AreaMetricsCacheTest.kt`.

## 10. Riesgos técnicos

1. Intersección de polígonos no convexos es el componente de mayor riesgo de la v1 —
   mitigado usando JTS en vez de código propio.
2. `MapScreen.kt` ya es grande; sumar una capa más sin extraer código degrada mantenibilidad
   si no se separa desde el inicio.
3. Reimportar un KML actualizado de una estancia ya existente puede generar duplicados o
   pisar ediciones locales si la conciliación nuevo/idéntico/actualización (§7) no se
   implementa con cuidado — es la pieza de UX más delicada de la importación.
4. Validar que JTS realmente agregue valor y tamaño de APK aceptable (es una librería pura
   Java, sin dependencias nativas, debería ser liviana) antes de confirmarla.
5. Extender la eliminación/reemplazo de etiquetas (§4) a `areas` toca código ya en producción
   (`LabelDao`, `LabelsManagerSheet`) que hoy solo conoce puntos — requiere cuidado para no
   romper el flujo actual de etiquetas mientras se generaliza.

## 11. Estrategia de pruebas

- Unitarios: área/perímetro geodésico (casos conocidos, incluidos los de Santa Florencia con
  sus hectáreas ya anotadas como referencia), validación de autointersección, intersección
  potrero/exclusión.
- Unitarios: parser KML (los 4 archivos reales como fixtures: Ankel, Emiliana, Las Vacas,
  Santa Florencia), incluyendo el rechazo explícito de `innerBoundaryIs` y la clasificación
  sugerida de exclusiones.
- Unitarios: conciliación de reimportación (nuevo/idéntico/actualización) con fixtures de un
  mismo archivo "antes" y "después".
- Unitario de ida y vuelta: exportar un `Area` (geometría, nombre, colección y `kind`) a
  KML/KMZ y reimportarlo, verificando que las cuatro cosas se conserven exactas, incluida la
  clasificación `PADDOCK`/`EXCLUSION` vía `rumboaustral_kind`.
- Instrumentados/Room: migración 3→4, persistencia de `Area`/`AreaVertex`, y el reemplazo/
  borrado de una etiqueta `ZONE` usada simultáneamente por puntos y áreas.
- Manual en dispositivo: ciclo completo importar→ver→editar→exportar→reabrir en
  QGIS/Google Earth, sin conexión.

## 12. Decisiones ya tomadas con el usuario

- Colecciones de áreas = mismo mecanismo `Label`/`ZONE` que ya agrupa puntos, organizadas por
  estancia.
- MultiGeometry con una sola parte no implica soporte de multi-polígono real; solo se
  desenvuelve. Si trae más de una parte, se crean `Area` separadas en la misma colección.
  No se ha reportado un caso real de potrero discontinuo.
- Zonas de exclusión: alcance completo (cálculo automático de superficie útil), con detección
  automática de solapamiento por geometría, no asociación manual.
- Importación de `LineString`: se pregunta al usuario qué entidades importar del archivo
  (polígonos/puntos/líneas); las líneas elegidas se guardan como una ruta.
- Colección repetida al importar (mismo nombre de `Folder` que una Zona existente): se
  pregunta siempre si fusionar o crear una nueva.

## 13. Incorporado de la revisión de este documento

Tras una revisión técnica del documento y del código real, se corrigieron/sumaron:

- `innerBoundaryIs` se rechaza explícitamente al importar (no se ignora): ignorarlo agrandaba
  la superficie calculada (§7).
- Las líneas importadas no reutilizan `Track` sin más: se agrega `Track.source`
  (`RECORDED`/`IMPORTED`) porque el cálculo de velocidad/distancia de
  `TracksRepository.close()` depende de timestamps reales que una línea KML no tiene (§7).
- Compartir `ZONE` entre puntos y áreas requiere extender `LabelDao`/`deleteReplacing` (hoy
  solo opera sobre `points`), no solo el esquema (§4).
- Alcance de las exclusiones acotado a la misma colección, aplicado aunque la exclusión esté
  oculta, y solo con intersección de superficie positiva (§5).
- Previsualización de conciliación (nuevo/idéntico/posible actualización) para reimportar sin
  duplicar, y clasificación explícita (sugerida, nunca automática en silencio) de zonas de
  exclusión al importar (§7).
- Rendimiento del cálculo de superficie útil: prefiltro por bounding box, fuera del hilo
  principal, invalidación por reactividad de Room en vez de una caché manual (§9bis).
- Índice único `(areaId, sequence)` y `zoneLabelId` con `ON DELETE SET NULL` en el esquema
  (§4).
- Precisión geodésica del área: se mantiene el modelo esférico, consistente con el resto de
  `GeoMath.kt` (§6).

Tras una segunda revisión, se corrigieron/sumaron además:

- `MIGRATION_3_4` también agrega `tracks.source` — ya no es cierto que "no toque tablas
  existentes" (§4).
- `Track.source` tiene cuatro dependencias concretas a resolver en el código existente:
  `TrackDao.getUnfinished()` debe excluir `IMPORTED` (y las rutas importadas deben crearse con
  `endedAt` ya fijado), `track_points.timestampMillis` sigue siendo `NOT NULL` y necesita un
  valor sintético documentado para rutas importadas, `GpxIo.exportTrack` debe omitir
  `<time>` al exportar una ruta `IMPORTED` en vez de fabricar una hora falsa, y
  `MapScreen.computeTrackPointStats` debe ocultar tiempo/velocidad para ese caso (la cuarta se
  sumó en la tercera ronda de revisión, más abajo) (§7).
- Un `Area` sin colección (`zoneLabelId = null`) no participa de ningún descuento automático
  de exclusión, con indicación visible en la UI (§5).
- La identidad `(colección, nombre)` para la conciliación de reimportación admite varios
  candidatos por nombre (por los `Area` separadas de un `MultiGeometry`), y la comparación de
  geometría normaliza sentido de recorrido, vértice inicial y cierre del anillo antes de
  decidir si dos polígonos son "el mismo" (§7).
- Guardar o reemplazar la geometría completa de un `Area` es una única `@Transaction` (§4).
- Convención de cierre de anillo: vértices persistidos sin repetir el primero, cierre
  implícito para área/perímetro, vértice de cierre agregado solo al exportar, mínimo 3
  vértices distintos y superficie positiva — afecta directamente la primera etapa del plan
  (§4, §9).

Tercera ronda de revisión, incorporada:

- Cuarta dependencia de `Track.source`:
  [MapScreen.kt:290-317](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/map/MapScreen.kt#L290-L317)
  (`computeTrackPointStats`) mostraría tiempo transcurrido/restante en 0 (no vacío) para una
  ruta `IMPORTED`; para esa, la UI solo muestra distancia recorrida/restante y oculta
  tiempo/velocidad (§7).
- `Area.kind` (`PADDOCK`/`EXCLUSION`) se conserva en el ciclo exportar→reimportar vía
  `<ExtendedData><Data name="rumboaustral_kind">`, en vez de depender de que el nombre vuelva
  a calzar con el patrón de sugerencia (§7).
- La conciliación de reimportación distingue "geometría idéntica" de "entidad idéntica": un
  cambio de `kind` con la misma forma es "posible actualización", nunca "idéntico", porque
  cambia la superficie útil de los potreros alrededor (§7).

Cuarta ronda, ajustes menores de documentación:

- Corregido el conteo de dependencias de `Track.source`: son cuatro, no tres (§7, este §13).
- Aclarado que exportar un `Track` también cambia para rutas `IMPORTED` (omiten `<time>`),
  junto al resto de la exportación KML/GPX (§7).
- Definido qué pasa si `rumboaustral_kind` trae un valor que no es `PADDOCK` ni `EXCLUSION`:
  se trata como si no estuviera — se advierte y se pide clasificar, nunca se asume un valor
  por defecto (§7).
- Sumada una prueba de ida y vuelta (exportar→reimportar) que verifique geometría, nombre,
  colección y clasificación (§11).

## 14. Pendiente antes de implementar

Este documento queda sujeto a aprobación. No se debe empezar a modificar código de producción
hasta confirmarlo. El primer paso acordado, una vez aprobado, es el punto 9.1 (`GeoMath` +
tests), que no toca nada más del proyecto.

## 15. Estado del plan incremental (§9)

- [x] 1. `GeoMath`: área/perímetro geodésico + validación de autointersección.
- [x] 2. Modelo de datos `Area`/`AreaVertex`, DAO, repositorio, `MIGRATION_3_4`/`_5` (ver
  [AreaDao.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/data/AreaDao.kt)).
- [x] 3. Intersección/superficie útil con JTS (ver
  [UsefulArea.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/data/UsefulArea.kt)).
- [x] 4. Visualización de solo-lectura en el mapa (`PolygonLayer.kt`).
- [x] 5. Creación/edición de polígonos sobre el mapa (`AreaSaveDialog.kt`).
- [x] 6. Pantalla de gestión de áreas
  ([AreasListScreen.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/ui/areas/AreasListScreen.kt)).
- [x] 7. Importación KML/KMZ con reconciliación
  ([AreaFileParser.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/AreaFileParser.kt),
  [AreaImportPlanner.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/AreaImportPlanner.kt)).
- [x] 8. **Exportación KML/KMZ** — nuevo
  [AreaKmlExport.kt](../app/src/main/java/cl/bovinoapp/rumboaustral/gpx/AreaKmlExport.kt): un
  `Placemark` por `Area` (anillo cerrado solo en el XML, `ExtendedData rumboaustral_kind`,
  `Folder` por colección), `exportKml`/`exportKmz` (KMZ con `doc.kml`, el nombre que
  `KmlArchive.extractKml` prioriza al reimportar). Conectado en `AreasViewModel.exportAreas` y
  el botón "Exportar KMZ" de `AreasListScreen`. El XML se arma a mano (no con `XmlSerializer`,
  como sí hace `GpxIo`) para que el exportador sea puro JVM y probable sin Robolectric —
  `AreaKmlExportTest` cubre el cierre de anillo y el ciclo exportar→reimportar (geometría,
  nombre, colección, `kind` y descripción, ver §11).
  **Correcciones de dos rondas de revisión de código posteriores:**
  - El `Folder` se agrupa por `area.zoneLabelId`, no por el nombre de la colección: dos Zonas
    distintas con el mismo nombre (el §7 admite esa ambigüedad al importar) se habrían fundido
    en un único `Folder` al exportar, perdiendo la distinción.
  - **Esa fusión seguía ocurriendo recién al reimportar**, porque `AreasViewModel` resolvía las
    colecciones por nombre de `Folder` sin distinguir dos homónimos del mismo archivo. Se agregó
    `<Folder><ExtendedData><Data name="rumboaustral_zone_id">` (nuevo
    `RawAreaEntry.exportedZoneId`, que viaja también a través de `AreaImportPlanner.plan`): un
    identificador que solo sirve para distinguir, DENTRO de un mismo archivo, dos `Folder`
    homónimos como colecciones distintas — nunca para buscar una Zona existente por ese id (que
    es del dispositivo de origen). `AreasViewModel` ahora resuelve cada `Folder` por la clave
    compuesta (nombre, `exportedZoneId`): al crear una Zona nueva, cada uno recibe su propio
    marcador, en vez de compartir uno solo por nombre.
  - `<description>` ahora también hace el viaje de ida y vuelta: `AreaFileParser` la lee (nuevo
    campo `RawAreaEntry.description`) y `AreasViewModel.confirmAreaImport` la usa al crear el
    área; antes se exportaba pero se perdía en silencio al reimportar.
  - `AreasViewModel.exportAreas` avisa explícitamente si la cantidad de áreas supera
    `AreaFileParser.MAX_ENTRIES`, o si el KML sin comprimir supera `KmlArchive.MAX_FILE_BYTES`
    (20 MB — el límite real al reimportar, no el del KMZ ya comprimido): ese respaldo no se
    podría reimportar completo de una vez, y es mejor decirlo al exportar que dejar que se
    descubra recién al restaurarlo.
  - **La fusión de colecciones homónimas seguía ocurriendo al reimportar el propio respaldo**,
    aunque el exportador ya generara dos `Folder` separados: `AreasViewModel` resolvía la
    ambigüedad por nombre de `Folder`, así que dos Zonas que ya se llamaban igual terminaban con
    una única decisión de fusión compartida (y la primera coincidencia preseleccionada por
    defecto aplicada a ambas). Se movió `FolderKey` a `AreaImportState.kt` y `CollectionResolution`
    ahora carga la clave completa (nombre + `exportedZoneId`), no solo el nombre: cada `Folder`
    homónimo del archivo genera su propia pregunta de fusión en `AreaCollectionsDialog`
    (numerada "colección 1 de 2" cuando hace falta), y puede fusionarse con una Zona distinta de
    la que elige el otro. Cubierto por
    `AreaImportIntegrationTest.reimportarDosZonasHomonimasPermiteFusionarCadaUnaConLaSuya`
    (instrumentado, no se pudo ejecutar en el dispositivo en esta sesión por la clasificación de
    modo automático, pero compila y ejercita el mismo parseo ya cubierto por tests JVM).
  - **Cuarta ronda:** aunque la decisión ya sea independiente por `FolderKey`, el default de
    `CollectionResolution.chosenLabelId` (primera coincidencia) seguía proponiendo fusionar
    AMBOS `Folder` homónimos con la misma Zona: aceptar la fase 1 sin revisar nada los fundía
    igual. `AreasViewModel.loadAreaImport` ahora solo preselecciona el primer `Folder` de cada
    nombre para fusionar; cualquier otro homónimo arranca en "crear una colección nueva" (nunca
    en silencio). Además, `ParsedAreaFile.sampleAreaNames` (nuevo, en `AreaImportState.kt`)
    muestra en `AreaCollectionsDialog` algunos nombres de potrero de cada `Folder` ("Incluye:
    Campo A, Campo B…"), para que el usuario pueda reconocer a cuál corresponde cada fila
    homónima más allá del número de posición. Cubierto por `AreaImportStateTest` (JVM) y por una
    aserción nueva en el test instrumentado anterior.
  - **Detalle de la cuarta ronda:** ese default (solo el primer `Folder` de cada nombre
    preseleccionado) comparaba nombres exactos, pero la búsqueda de `matches` ya normaliza
    mayúsculas/espacios (`trim()` + `ignoreCase`). "Estancia Sur" y "ESTANCIA SUR" se habrían
    tratado como nombres distintos y ambas filas (que comparten los mismos candidatos) habrían
    quedado preseleccionadas para fusionar. Se corrigió normalizando con el mismo criterio
    (`trim().lowercase()`) antes de registrar qué nombre ya tiene su default.
- [x] 9. **Pulido: visibilidad individual/por colección, encuadre de cámara** — la visibilidad
  individual (`Area.visible`, `AreaDao.toggleVisible`) ya existía de punta a punta; se agregó lo
  que faltaba:
  - `AreaDao.setVisible`/`setVisibleForZone` (fijan el valor en vez de invertirlo, como exige
    "mostrar/ocultar toda la colección" partiendo de un estado mixto) y los métodos equivalentes
    en `AreasRepository`.
  - `AreasViewModel.setGroupVisible` (alterna toda la colección; con visibilidad mixta, el
    resultado es "toda visible", nunca "toda oculta"), `ensureVisible`/`ensureGroupVisible` (dejan
    visible sin tocar `updatedAt` si ya lo estaban, usados por "ver en el mapa").
  - Encabezado de cada colección en `AreasListScreen` (botón de visibilidad + botón "ver en el
    mapa" nuevo, `Icons.Filled.ZoomInMap`), y el mismo botón "ver en el mapa" por área individual.
  - `MapStateStore.AreaFitTarget` (`Single`/`Collection`, porque la colección "Sin colección" ya
    usa `zoneLabelId = null` para identificarse, así que un `Long?` suelto no alcanza para
    distinguir "un área" de "una colección") + `fitArea`/`fitAreaCollection`/`consumeAreaFit`,
    mismo patrón que `trackToFit`/`showTrack` ya usan los recorridos.
  - `MapScreen`: nuevo `LaunchedEffect(areaToFit, map, areasOrNull)` que junta los vértices del
    área o de todas las áreas de la colección pedida y encuadra con `cameraForCoordinates`/`flyTo`
    (mismos parámetros que ya usa el encuadre de un recorrido).
  - **Corrección de revisión de código:** la primera versión coleccionaba `observeAll()` con
    `collectAsState(initial = emptyList())`, indistinguible de "ya cargó y no hay áreas". Si el
    mapa estaba disponible antes de la primera emisión real de Room, el efecto no encontraba
    ningún área, encuadraba nada y consumía igual la solicitud (`consumeAreaFit`) — perdiendo el
    encuadre pedido justo al abrir el mapa. Se cambió a `collectAsState(initial = null)`
    (`areasOrNull`): el efecto espera a la primera emisión real antes de resolver el destino y
    recién ahí consume la solicitud.
  - `AreasListScreen`/`AppNavHost`: nuevo parámetro `onShowAreaOnMap`, cableado igual que
    `onShowTrackOnMap` ya cablea `TracksListScreen`.

## 16. §9bis revisado contra el código (corrección de documentación)

El documento decía "evita mantener una caché propia con su propia lógica de invalidación", pero
`AreasViewModel.items` sí mantiene una (`AreaMetricsCache.kt`): apoyarse solo en la reactividad de
Room recalculaba las intersecciones JTS de todas las áreas en cada emisión, incluida una que solo
cambia `visible`, nombre o estilo. §9bis quedó corregido para describir la caché realmente
agregada (firma por área `(id, kind, zoneLabelId, geometryUpdatedAt)`, invalidada cuando esa firma
cambia, cubierta por `AreaMetricsCacheTest.kt`) en vez de decir que no hace falta ninguna. El
prefiltro por bounding box (dentro de `overlapAreaSqMeters` en `GeoMath.kt`, no en `UsefulArea.kt`)
y el cálculo fuera del hilo principal (`AreasViewModel.items` con `flowOn(Dispatchers.Default)`),
los otros dos puntos de §9bis, sí coinciden con lo documentado.
