# Formato .mcproj, versión 1

Un `.mcproj` es un ZIP con:

| Ruta | Contenido |
|---|---|
| `project.json` | Todo menos los datos pesados, en UTF-8 |
| `meshes/<id>.bin` | Una malla por archivo |
| `textures/<id>.png` | Una imagen por textura, RGB o RGBA de 8 bits |

## project.json

`format` vale `"mcproj"` y `version` vale `1`. Al leer, un campo ausente toma su valor por defecto. Una versión mayor a la admitida se rechaza con un mensaje. Al cambiar el formato hay que subir `VERSION` en `ProjectFile.kt` y convertir ahí las versiones anteriores.

| Campo | Contenido |
|---|---|
| `id`, `name`, `platform`, `mapType`, `created`, `modified` | `platform`: `PS1`, `PS2`, `COMBINED`. `mapType`: `MAP_2D`, `MAP_3D`, `BOTH`. Fechas en milisegundos |
| `settings` | Luz, niebla, cielo, efectos de época, cuadrícula y presupuesto de triángulos |
| `layers` | Capas 3D: `id`, `name`, `visible`, `locked` |
| `meshes` | `id`, `name`, `gen` (`PS1` o `PS2`), `file`, `triangles` |
| `textures` | `id`, `name`, `gen`, `bits` (4, 8, 16 o 32), `file`, `width`, `height` |
| `materials` | `texture`, `color`, `repeatU/V`, `offsetU/V`, `rotation`, `shading`, `alpha`, `doubleSided` |
| `objects` | `mesh`, `pos`, `rot`, `scale`, `layer`, `group`, `materials` (ranura → material; `*` = todas), `role`, `space`, `prim`, `lods` |
| `collisions` | `shape`, `kind`, `pos` (centro), `size`, `rotY`, `mesh`, `object`, `value`, `event` |
| `markers` | `type`, `pos`, `rotY`, `size`, `tag`, `value`, `color`, `points`, `loop` |
| `rooms`, `links` | Habitaciones paramétricas y sus conexiones |
| `groups` | id → nombre |
| `map2d` | `w`, `h`, `cell`, `tiles`, `layers[].cells`, `collision`, imagen de fondo |

Los colores son enteros ARGB de 32 bits con signo. Las unidades son metros y grados, con Y hacia arriba, sistema diestro y rotación en orden Y·X·Z.

`cells` va por filas desde arriba a la izquierda; 0 es celda vacía. En `collision`, 0 es nada y 1 a 5 son transitable, bloqueada, daño, agua y activación.

La transformación de UV de un material es: centrar en 0.5, rotar, volver, multiplicar por `repeat` y sumar `offset`. V = 0 es la fila superior.

## meshes/*.bin

Enteros y floats de 32 bits, orden big-endian.

| Dato | Tipo |
|---|---|
| `MSH1` | 4 bytes ASCII |
| cantidad de vértices *n* | int |
| tiene color por vértice (0 o 1) | int |
| cantidad de partes | int |
| posiciones | 3·*n* floats |
| UV | 2·*n* floats |
| normales | 3·*n* floats |
| colores ARGB, si hay | *n* ints |
| por parte: nombre de ranura | 2 bytes de largo + UTF-8 modificado (`DataOutput.writeUTF`) |
| por parte: cantidad de índices e índices | int + ints |

Las caras van en sentido antihorario vistas desde fuera.
