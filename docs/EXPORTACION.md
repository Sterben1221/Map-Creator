# Exportación

**No existe un formato universal de mapa de PS1 o PS2.** Cada juego define el suyo. Ningún archivo exportado acá es un mapa listo para un juego existente. Para usarlos, tu motor tiene que leer `mapa.h` o `nivel.json`, o hay que escribir un exportador específico (ver MOTOR_PROPIO.md).

| Exportador | Resultado |
|---|---|
| OBJ + MTL | ZIP con `escena.obj`, `escena.mtl` y texturas PNG o BMP |
| glTF | ZIP con `escena.gltf`, `escena.bin` y texturas |
| GLB | Un archivo |
| Escena JSON (MCSCENE) | ZIP con `escena.json` y texturas |
| Mapa 2D | ZIP con imagen, JSON, CSV por capa, colisiones y tiles |
| Paquete PS1 | ZIP con `mapa.h`, `mc_types.h`, `tim/`, `nivel.json`, `modelos/`, `texturas/`, `informe.txt` |
| Paquete PS2 | Igual, con `gs/*.rgba` en lugar de `tim/` |

OBJ no guarda colisiones ni datos de juego: van en `nivel.json` y, en los paquetes, también en `modelos/colisiones.obj`. BMP no guarda transparencia; esas zonas se escriben en magenta (255, 0, 255).

## MCSCENE, versión 1

JSON con `format: "mcscene"`. Coordenadas en metros, Y arriba, sistema diestro, caras antihorarias y V = 0 arriba.

- `environment`: ambiente, sol, cielo y niebla. Colores `#aarrggbb`.
- `textures`, `materials`: como en `.mcproj`, con ruta de archivo.
- `meshes`: `positions`, `normals`, `uvs`, `colors` y `parts[].slot` con `parts[].indices`. Las UV no incluyen la transformación del material.
- `objects`: malla, posición, rotación, escala, `matrix` por columnas, materiales por ranura, `lods`, `bounds`, `role`, `space` y capa.
- `collisions`: `shape` `BOX`, `CYLINDER` o `MESH`; `kind` `WALKABLE`, `BLOCKED`, `DAMAGE`, `WATER` o `TRIGGER`. `size` son medidas totales; en `MESH` es la escala.
- `markers`: `PLAYER_SPAWN`, `ENEMY_SPAWN`, `ITEM_SPAWN`, `CHECKPOINT`, `OBJECTIVE`, `DOOR`, `LADDER`, `INTERACT`, `COMBAT`, `SAFE`, `ROUTE`, `LIGHT`. `pos` es la base, salvo en `LIGHT`.
- `rooms`, `connections`, `groups`, `layers`, `map2d`.

## Paquete PS1

- `mapa.h` es C sin dependencias. Vértices `short`, 256 unidades por metro por defecto, relativos a la posición del objeto y ya rotados y escalados.
- Ejes de PS1: X derecha, Y hacia abajo, Z hacia adelante. Caras en sentido horario.
- Normales en punto fijo 4.12. Ángulos: 4096 = 360°.
- UV en píxeles relativos a la textura. Si una textura se repite, el motor necesita una ventana de textura (`DR_TWIN`), que exige medidas potencia de 2. Las caras con demasiadas repeticiones se dividen para que las UV entren en 8 bits.
- Color de vértice: 128 es brillo normal en caras texturizadas.
- Los TIM llevan su ubicación en VRAM a partir de x = 640 y sus paletas en las filas 480 a 511. `placed = 0` indica que no entró y quedó en (640, 0): hay que cargarlo por separado o achicar texturas.

## Paquete PS2

- `mapa.h` usa floats: posición de 4 componentes, normal, ST y color, en listas de triángulos por material, con estructuras alineadas a 16 bytes.
- `matrix` es 4×4 por columnas. Los niveles de detalle van en `lods`.
- `gs/*.rgba`: sin cabecera, 4 bytes por píxel R, G, B, A con alfa de 0 a 128. Es la disposición PSMCT32 que usa el GS y que admite gsKit con `GS_PSM_CT32`.
- `mc_collision_tris` trae los triángulos de las colisiones de geometría.
- Los archivos no incluyen código de dibujo ni paquetes DMA/VIF: eso depende del motor.

`informe.txt` resume límites superados, texturas ajustadas y avisos. Los límites de textura (256×256 en PS1, 1024×1024 en PS2) y de memoria de video (1 MB y 4 MB) son del hardware. El presupuesto de triángulos es una guía que se cambia en Escena.
